package com.modora.jxs.agent;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.util.TypedValue;

import com.modora.jxs.util.Workspace;

import org.jf.baksmali.Adaptors.ClassDefinition;
import org.jf.baksmali.BaksmaliOptions;
import org.jf.baksmali.formatter.BaksmaliWriter;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedClassDef;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Read-only APK inspection: manifest, resources, layouts, dex classes and smali. */
final class ApkTools {
    private ApkTools() {}

    // ------------------------------------------------------------------ helpers

    static File apk(File ws, String path) throws IOException {
        if (path == null || path.isEmpty()) throw new IOException("Missing path attribute");
        File f = path.startsWith("/") ? new File(path) : new File(ws, path);
        if (!f.isFile()) throw new IOException("APK not found: " + f.getAbsolutePath());
        return f;
    }

    static byte[] readEntry(File apk, String name) throws IOException {
        try (ZipFile z = new ZipFile(apk)) {
            ZipEntry e = z.getEntry(name);
            if (e == null) throw new IOException("Entry not found in APK: " + name);
            try (InputStream in = z.getInputStream(e)) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                return bos.toByteArray();
            }
        }
    }

    static Resources res(Context ctx, File apk) {
        try {
            PackageManager pm = ctx.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            if (pi == null || pi.applicationInfo == null) return null;
            ApplicationInfo ai = pi.applicationInfo;
            ai.sourceDir = apk.getAbsolutePath();
            ai.publicSourceDir = apk.getAbsolutePath();
            return pm.getResourcesForApplication(ai);
        } catch (Exception e) {
            return null;
        }
    }

    static Axml.Resolver resolver(final Resources apkRes) {
        return id -> {
            try {
                boolean fw = (id >>> 24) == 0x01;
                Resources r = fw ? Resources.getSystem() : apkRes;
                if (r == null) return null;
                return "@" + (fw ? "android:" : "") + r.getResourceTypeName(id) + "/" + r.getResourceEntryName(id);
            } catch (Exception e) {
                return null;
            }
        };
    }

    private static String cap(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "\n... (truncated, " + s.length() + " chars total)";
    }

    // ------------------------------------------------------------------ info / list

    static String info(Context ctx, File apk) {
        StringBuilder sb = new StringBuilder();
        PackageManager pm = ctx.getPackageManager();
        int flags = PackageManager.GET_PERMISSIONS | PackageManager.GET_ACTIVITIES | PackageManager.GET_SERVICES
                | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS;
        PackageInfo pi = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        sb.append("File: ").append(apk.getName()).append("  (").append(Workspace.human(apk.length())).append(")\n");
        if (pi == null) return sb.append("Could not parse the package (corrupt, split or encrypted APK?)").toString();
        ApplicationInfo ai = pi.applicationInfo;
        if (ai != null) {
            ai.sourceDir = apk.getAbsolutePath();
            ai.publicSourceDir = apk.getAbsolutePath();
            try { sb.append("App label: ").append(ai.loadLabel(pm)).append('\n'); } catch (Exception ignored) {}
        }
        sb.append("Package: ").append(pi.packageName).append('\n');
        sb.append("Version: ").append(pi.versionName).append(" (code ").append(pi.versionCode).append(")\n");
        if (ai != null) {
            sb.append("minSdk: ").append(ai.minSdkVersion).append("  targetSdk: ").append(ai.targetSdkVersion).append('\n');
            if (ai.className != null) sb.append("Application class: ").append(ai.className).append('\n');
        }
        int dex = 0;
        TreeMap<String, Integer> abis = new TreeMap<>();
        int total = 0;
        try (ZipFile z = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                total++;
                if (n.matches("classes\\d*\\.dex")) dex++;
                if (n.startsWith("lib/")) {
                    String[] p = n.split("/");
                    if (p.length > 2) abis.put(p[1], abis.containsKey(p[1]) ? abis.get(p[1]) + 1 : 1);
                }
            }
        } catch (IOException e) {
            sb.append("(zip error: ").append(e.getMessage()).append(")\n");
        }
        sb.append("Files: ").append(total).append("  dex files: ").append(dex);
        if (!abis.isEmpty()) sb.append("  native ABIs: ").append(abis);
        sb.append('\n');
        if (pi.requestedPermissions != null) {
            sb.append("\nPermissions (").append(pi.requestedPermissions.length).append("):\n");
            for (String p : pi.requestedPermissions) sb.append("  ").append(p).append('\n');
        }
        if (pi.activities != null) {
            sb.append("\nActivities (").append(pi.activities.length).append("):\n");
            for (ActivityInfo a : pi.activities) sb.append("  ").append(a.name).append(a.exported ? "  [exported]" : "").append('\n');
        }
        if (pi.services != null) {
            sb.append("\nServices (").append(pi.services.length).append("):\n");
            for (ServiceInfo a : pi.services) sb.append("  ").append(a.name).append('\n');
        }
        if (pi.receivers != null) {
            sb.append("\nReceivers (").append(pi.receivers.length).append("):\n");
            for (ActivityInfo a : pi.receivers) sb.append("  ").append(a.name).append('\n');
        }
        if (pi.providers != null) {
            sb.append("\nProviders (").append(pi.providers.length).append("):\n");
            for (ProviderInfo a : pi.providers) sb.append("  ").append(a.name).append('\n');
        }
        return cap(sb.toString(), 12000);
    }

    static String list(File apk, String prefix) throws IOException {
        StringBuilder sb = new StringBuilder();
        TreeMap<String, Integer> dirs = new TreeMap<>();
        int shown = 0, matched = 0;
        try (ZipFile z = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                if (!prefix.isEmpty() && !n.startsWith(prefix)) continue;
                matched++;
                int slash = n.indexOf('/', prefix.length());
                String top = slash < 0 ? n : n.substring(0, slash + 1);
                dirs.put(top, dirs.containsKey(top) ? dirs.get(top) + 1 : 1);
                if (shown < 250) {
                    sb.append(String.format("%9d  %s%n", e.getSize(), n));
                    shown++;
                }
            }
        }
        StringBuilder head = new StringBuilder("Matched " + matched + " entries. Top-level groups:\n");
        for (java.util.Map.Entry<String, Integer> d : dirs.entrySet()) {
            if (d.getValue() > 1 || d.getKey().endsWith("/")) head.append("  ").append(d.getKey()).append("  (").append(d.getValue()).append(")\n");
        }
        return cap(head + "\n" + sb + (matched > shown ? "... use prefix=\"...\" to narrow\n" : ""), 14000);
    }

    // ------------------------------------------------------------------ xml / resources

    static String manifest(Context ctx, File apk) throws IOException {
        return readXml(ctx, apk, "AndroidManifest.xml");
    }

    static String readXml(Context ctx, File apk, String entry) throws IOException {
        byte[] data = readEntry(apk, entry);
        if (!Axml.isBinary(data)) return cap(new String(data, StandardCharsets.UTF_8), 14000);
        return cap(Axml.decode(data, resolver(res(ctx, apk))), 16000);
    }

    static String resources(Context ctx, File apk, String type) {
        Resources r = res(ctx, apk);
        if (r == null) return "Could not load resources from this APK (no resources.arsc, split APK, or unsupported).";
        boolean all = type == null || type.isEmpty() || type.equals("all");
        StringBuilder sb = new StringBuilder();
        int lines = 0;
        for (int t = 1; t <= 63 && lines < 450; t++) {
            int first = 0x7f000000 | (t << 16);
            String tn;
            try { tn = r.getResourceTypeName(first); } catch (Exception e) { continue; }
            if (tn == null) continue;
            if (all) {
                int count = 0, miss = 0;
                for (int e = 0; e < 20000 && miss < 300; e++) {
                    try { r.getResourceEntryName(first | e); count++; miss = 0; } catch (Exception ex) { miss++; }
                }
                sb.append(tn).append(": ").append(count).append(" entries\n");
                continue;
            }
            if (!tn.equals(type)) continue;
            int miss = 0;
            for (int e = 0; e < 20000 && miss < 300 && lines < 450; e++) {
                int id = first | e;
                try {
                    String name = r.getResourceEntryName(id);
                    miss = 0;
                    sb.append(name).append(" = ").append(valueOf(r, id, tn)).append('\n');
                    lines++;
                } catch (Exception ex) {
                    miss++;
                }
            }
        }
        if (sb.length() == 0) return "No resources of type \"" + type + "\" found. Use type=all to see available types.";
        return cap(sb.toString(), 14000);
    }

    private static String valueOf(Resources r, int id, String type) {
        try {
            switch (type) {
                case "string": return "\"" + r.getString(id).replace("\n", "\\n") + "\"";
                case "color": return String.format("#%08X", r.getColor(id, null));
                case "dimen": return r.getDimension(id) / r.getDisplayMetrics().density + "dp";
                case "bool": return String.valueOf(r.getBoolean(id));
                case "integer": return String.valueOf(r.getInteger(id));
                default: {
                    TypedValue tv = new TypedValue();
                    r.getValue(id, tv, true);
                    return tv.string != null ? tv.string.toString() : "0x" + Integer.toHexString(tv.data);
                }
            }
        } catch (Exception e) {
            return "(" + e.getClass().getSimpleName() + ")";
        }
    }

    // ------------------------------------------------------------------ dex

    private static File cachedApk;
    private static long cachedStamp;
    private static List<Object[]> cachedDex;

    private static synchronized List<Object[]> dexes(File apk) throws IOException {
        if (cachedDex != null && apk.equals(cachedApk) && apk.lastModified() == cachedStamp) return cachedDex;
        List<Object[]> out = new ArrayList<>();
        Opcodes ops;
        try { ops = Opcodes.forApi(29); } catch (Exception e) { ops = Opcodes.getDefault(); }
        try (ZipFile z = new ZipFile(apk)) {
            List<String> names = new ArrayList<>();
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (n.matches("classes\\d*\\.dex")) names.add(n);
            }
            Collections.sort(names);
            for (String n : names) {
                ZipEntry e = z.getEntry(n);
                try (InputStream in = z.getInputStream(e)) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream((int) Math.max(1024, e.getSize()));
                    byte[] buf = new byte[65536];
                    int k;
                    while ((k = in.read(buf)) > 0) bos.write(buf, 0, k);
                    out.add(new Object[]{n, new DexBackedDexFile(ops, bos.toByteArray())});
                }
            }
        }
        cachedApk = apk;
        cachedStamp = apk.lastModified();
        cachedDex = out;
        return out;
    }

    static String classes(File apk, String filter) throws IOException {
        List<Object[]> dexes = dexes(apk);
        if (dexes.isEmpty()) return "No classes*.dex found in this APK.";
        String f = filter == null ? "" : filter.toLowerCase().replace('/', '.');
        StringBuilder sb = new StringBuilder();
        int matched = 0, total = 0, shown = 0;
        for (Object[] d : dexes) {
            for (DexBackedClassDef c : ((DexBackedDexFile) d[1]).getClasses()) {
                total++;
                String name = pretty(c.getType());
                if (!f.isEmpty() && !name.toLowerCase().contains(f)) continue;
                matched++;
                if (shown < 500) {
                    sb.append(dexes.size() > 1 ? d[0] + "  " : "").append(name).append('\n');
                    shown++;
                }
            }
        }
        return cap("Classes: " + total + " total, " + matched + " match\n" + sb
                + (matched > shown ? "... narrow the filter\n" : ""), 15000);
    }

    private static String pretty(String type) {
        String t = type;
        if (t.startsWith("L") && t.endsWith(";")) t = t.substring(1, t.length() - 1);
        return t.replace('/', '.');
    }

    static String smali(File apk, String cls, int start, int end) throws IOException {
        if (cls == null || cls.isEmpty()) throw new IOException("Missing class attribute");
        String t = cls.trim();
        if (!t.startsWith("L")) t = "L" + t.replace('.', '/') + ";";
        else if (t.contains(".")) t = t.replace('.', '/');
        if (!t.endsWith(";")) t = t + ";";
        for (Object[] d : dexes(apk)) {
            for (DexBackedClassDef c : ((DexBackedDexFile) d[1]).getClasses()) {
                if (!c.getType().equals(t)) continue;
                StringWriter sw = new StringWriter();
                BaksmaliWriter bw = new BaksmaliWriter(sw);
                new ClassDefinition(new BaksmaliOptions(), c).writeTo(bw);
                bw.flush();
                String[] lines = sw.toString().split("\n", -1);
                int s = Math.max(1, start), e = Math.min(lines.length, end > 0 ? end : s + 599);
                StringBuilder sb = new StringBuilder("# " + d[0] + " : " + t + "  (lines " + s + "-" + e + " of " + lines.length + ")\n");
                for (int i = s - 1; i < e; i++) sb.append(lines[i]).append('\n');
                if (e < lines.length) sb.append("# ... more: call again with start=").append(e + 1).append('\n');
                return cap(sb.toString(), 30000);
            }
        }
        throw new IOException("Class not found: " + t + " (use apk_classes with a filter to find the name)");
    }

    static String search(File apk, String query) throws IOException {
        if (query == null || query.isEmpty()) throw new IOException("Missing query attribute");
        Pattern p;
        try { p = Pattern.compile(query, Pattern.CASE_INSENSITIVE); } catch (Exception e) { p = Pattern.compile(Pattern.quote(query), Pattern.CASE_INSENSITIVE); }
        StringBuilder sb = new StringBuilder();
        int hits = 0;
        for (Object[] d : dexes(apk)) {
            for (String s : ((DexBackedDexFile) d[1]).getStringSection()) {
                if (s == null) continue;
                if (p.matcher(s).find()) {
                    hits++;
                    if (hits <= 150) sb.append(d[0]).append(":  ").append(s.length() > 180 ? s.substring(0, 180) + "..." : s.replace("\n", "\\n")).append('\n');
                }
            }
        }
        return cap("Matches in dex strings, class and method names: " + hits + "\n" + sb, 14000);
    }

    // ------------------------------------------------------------------ extract

    static String extract(Context ctx, File apk, String entry, File destDir, boolean decode) throws IOException {
        Resources r = decode ? res(ctx, apk) : null;
        Axml.Resolver rv = decode ? resolver(r) : null;
        int files = 0;
        long bytes = 0;
        try (ZipFile z = new ZipFile(apk)) {
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements() && files < 400 && bytes < 80L * 1024 * 1024) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                boolean match = entry.endsWith("/") ? n.startsWith(entry) : n.equals(entry);
                if (!match || e.isDirectory()) continue;
                File out = new File(destDir, n);
                File parent = out.getParentFile();
                if (parent != null) //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                if (!out.getCanonicalPath().startsWith(destDir.getCanonicalPath())) continue; // zip-slip guard
                try (InputStream in = z.getInputStream(e)) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int k;
                    while ((k = in.read(buf)) > 0) bos.write(buf, 0, k);
                    byte[] data = bos.toByteArray();
                    if (decode && n.endsWith(".xml") && Axml.isBinary(data)) {
                        try { data = Axml.decode(data, rv).getBytes(StandardCharsets.UTF_8); } catch (Exception ignored) {}
                    }
                    try (FileOutputStream fo = new FileOutputStream(out)) { fo.write(data); }
                    bytes += data.length;
                    files++;
                }
            }
        }
        if (files == 0) throw new IOException("No entry matched: " + entry + " (directories must end with /)");
        return "Extracted " + files + " file(s), " + Workspace.human(bytes) + " into " + destDir.getAbsolutePath();
    }
}
