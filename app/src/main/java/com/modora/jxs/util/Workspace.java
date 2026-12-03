package com.modora.jxs.util;

import android.os.Environment;

import com.modora.jxs.ModoraApp;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Where the agent works. With All-files access this is a normal folder: /sdcard/Modora. */
public final class Workspace {
    private Workspace() {}

    public static File root() {
        File ext = new File(Environment.getExternalStorageDirectory(), "Modora");
        //noinspection ResultOfMethodCallIgnored
        ext.mkdirs();
        if (ext.isDirectory() && ext.canWrite()) return ext;
        File in = new File(ModoraApp.instance.getFilesDir(), "Modora");
        //noinspection ResultOfMethodCallIgnored
        in.mkdirs();
        return in;
    }

    public static File artifacts() {
        File f = new File(root(), "artifacts");
        //noinspection ResultOfMethodCallIgnored
        f.mkdirs();
        return f;
    }

    public static File dir(String slug) {
        File f = new File(new File(root(), "workspaces"), slug);
        //noinspection ResultOfMethodCallIgnored
        f.mkdirs();
        return f;
    }

    public static String slug(String s) {
        String t = s == null ? "" : s.toLowerCase().replaceAll("[^a-z0-9\\u0980-\\u09FF]+", "-");
        t = t.replaceAll("^-+|-+$", "");
        if (t.length() > 40) t = t.substring(0, 40);
        return t.isEmpty() ? "chat" : t;
    }

    /** Resolves a path inside the workspace and refuses anything that escapes it. */
    public static File resolve(File ws, String rel) throws IOException {
        if (rel == null || rel.trim().isEmpty() || rel.trim().equals(".")) return ws;
        File f = rel.startsWith("/") ? new File(rel) : new File(ws, rel);
        String w = ws.getCanonicalPath(), p = f.getCanonicalPath();
        if (!(p.equals(w) || p.startsWith(w + File.separator)))
            throw new IOException("Path is outside the workspace: " + rel);
        return f;
    }

    public static String rel(File ws, File f) {
        try {
            String w = ws.getCanonicalPath(), p = f.getCanonicalPath();
            if (p.startsWith(w + File.separator)) return p.substring(w.length() + 1);
        } catch (IOException ignored) {}
        return f.getPath();
    }

    private static final Set<String> TEXT = new HashSet<>(Arrays.asList(
            "txt", "md", "java", "kt", "kts", "xml", "json", "gradle", "html", "htm", "css", "js", "mjs", "ts",
            "tsx", "jsx", "py", "smali", "yml", "yaml", "properties", "csv", "sh", "c", "cpp", "h", "hpp", "sql",
            "svg", "toml", "ini", "cfg", "conf", "pro", "bat", "gitignore", "log", "rs", "go", "swift", "dart",
            "php", "rb", "vue", "lua", "map", "webmanifest"));

    public static boolean isTextName(String name) {
        String n = name.toLowerCase();
        int i = n.lastIndexOf('.');
        String ext = i >= 0 ? n.substring(i + 1) : n;
        return TEXT.contains(ext);
    }

    public static String ext(String name) {
        int i = name.lastIndexOf('.');
        return i >= 0 ? name.substring(i + 1).toLowerCase() : "";
    }

    public static String tree(File dir, int maxDepth, int maxEntries) {
        StringBuilder sb = new StringBuilder();
        int[] count = {0};
        walk(dir, "", 0, maxDepth, maxEntries, count, sb);
        if (count[0] >= maxEntries) sb.append("... (truncated)\n");
        return sb.length() == 0 ? "(empty)\n" : sb.toString();
    }

    private static void walk(File d, String indent, int depth, int maxDepth, int max, int[] count, StringBuilder sb) {
        File[] list = d.listFiles();
        if (list == null) return;
        Arrays.sort(list, (a, b) -> {
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            return a.getName().compareToIgnoreCase(b.getName());
        });
        for (File f : list) {
            if (count[0] >= max) return;
            count[0]++;
            if (f.isDirectory()) {
                sb.append(indent).append(f.getName()).append("/\n");
                if (depth + 1 < maxDepth) walk(f, indent + "  ", depth + 1, maxDepth, max, count, sb);
            } else {
                sb.append(indent).append(f.getName()).append("  (").append(human(f.length())).append(")\n");
            }
        }
    }

    public static String human(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format("%.1f KB", b / 1024.0);
        return String.format("%.1f MB", b / 1048576.0);
    }

    public static void deleteRecursive(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRecursive(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
