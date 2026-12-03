package com.modora.jxs.agent;

import android.content.Context;
import android.graphics.BitmapFactory;

import com.google.gson.JsonObject;
import com.modora.jxs.ModoraApp;
import com.modora.jxs.ai.AttachUtil;
import com.modora.jxs.util.ExtraDb;
import com.modora.jxs.util.Installer;
import com.modora.jxs.util.Prefs;
import com.modora.jxs.util.Workspace;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Executes the tool calls the model writes. Everything runs on a background thread. */
public final class ToolRunner {
    private ToolRunner() {}

    public interface Confirm { boolean ask(String title, String detail); }

    public static final class Env {
        public Context ctx;
        public File ws;
        public long sessionId;
        public volatile boolean cancelled;
        public Confirm confirm; // null = auto-approve
    }

    public static final class Result {
        public String name;
        public boolean ok = true;
        public String text = "";
        public List<AttachUtil.Att> atts = new ArrayList<>();
    }

    public static Result run(Env env, ToolCall c) {
        Result r = new Result();
        r.name = c.name;
        try {
            r.text = exec(env, c, r);
        } catch (Exception e) {
            r.ok = false;
            r.text = "Error: " + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
        if (r.text.length() > 16000) r.text = r.text.substring(0, 16000) + "\n... (output truncated)";
        return r;
    }

    private static boolean ok(Env env, String title, String detail) {
        return env.confirm == null || env.confirm.ask(title, detail);
    }

    private static String need(ToolCall c, String key) throws IOException {
        String v = c.attrs.get(key);
        if (v == null || v.isEmpty()) throw new IOException("Missing attribute \"" + key + "\" for " + c.name);
        return v;
    }

    private static String exec(Env env, ToolCall c, Result res) throws Exception {
        switch (c.name) {
            // ------------------------------------------------------------ files
            case "list_files": {
                File d = Workspace.resolve(env.ws, c.attr("path", "."));
                if (!d.exists()) throw new IOException("Not found: " + c.attr("path", "."));
                return "Workspace: " + env.ws.getAbsolutePath() + "\n" + Workspace.tree(d, c.attrInt("depth", 3), 400);
            }
            case "read_file": {
                File f = Workspace.resolve(env.ws, need(c, "path"));
                if (!f.isFile()) throw new IOException("File not found: " + c.attrs.get("path"));
                if (!Workspace.isTextName(f.getName()) && looksBinary(f))
                    return "Binary file: " + f.getName() + " (" + Workspace.human(f.length()) + ")";
                int start = Math.max(1, c.attrInt("start", 1));
                int end = c.attrInt("end", start + 399);
                StringBuilder sb = new StringBuilder();
                int n = 0;
                try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        n++;
                        if (n >= start && n <= end) sb.append(n).append("| ").append(line).append('\n');
                    }
                }
                return sb + "(lines " + start + "-" + Math.min(end, n) + " of " + n + ")";
            }
            case "write_file": {
                String rel = need(c, "path");
                File f = Workspace.resolve(env.ws, rel);
                if (!ok(env, "Write file", rel)) return denied();
                File p = f.getParentFile();
                if (p != null) //noinspection ResultOfMethodCallIgnored
                    p.mkdirs();
                boolean existed = f.exists();
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(c.body.getBytes(StandardCharsets.UTF_8)); }
                int lines = c.body.isEmpty() ? 0 : c.body.split("\n", -1).length;
                return (existed ? "Overwrote " : "Created ") + rel + " (" + lines + " lines, " + Workspace.human(f.length()) + ")";
            }
            case "edit_file": {
                String rel = need(c, "path");
                File f = Workspace.resolve(env.ws, rel);
                if (!f.isFile()) throw new IOException("File not found: " + rel);
                String oldS, newS;
                Matcher mo = Pattern.compile("(?s)<old>(.*?)</old>").matcher(c.body);
                Matcher mn = Pattern.compile("(?s)<new>(.*?)</new>").matcher(c.body);
                if (mo.find()) {
                    oldS = trimOne(mo.group(1));
                    newS = mn.find() ? trimOne(mn.group(1)) : "";
                } else {
                    oldS = c.attr("old", null);
                    newS = c.attr("new", "");
                    if (oldS == null) throw new IOException("edit_file needs <old>...</old><new>...</new> in the body");
                }
                if (!ok(env, "Edit file", rel)) return denied();
                String text = readText(f);
                int count = countOf(text, oldS);
                if (count == 0) throw new IOException("The <old> text was not found in " + rel + ". Read the file again and copy the text exactly.");
                boolean all = c.attrBool("all", false);
                if (count > 1 && !all) throw new IOException("The <old> text matches " + count + " places in " + rel + ". Add more context or use all=\"true\".");
                String result = all ? text.replace(oldS, newS) : text.replaceFirst(Pattern.quote(oldS), Matcher.quoteReplacement(newS));
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(result.getBytes(StandardCharsets.UTF_8)); }
                return "Edited " + rel + " (" + (all ? count : 1) + " replacement" + (all && count > 1 ? "s" : "") + ")";
            }
            case "delete_path": {
                String rel = need(c, "path");
                File f = Workspace.resolve(env.ws, rel);
                if (f.equals(env.ws)) throw new IOException("Refusing to delete the whole workspace");
                if (!f.exists()) throw new IOException("Not found: " + rel);
                if (!ok(env, "Delete", rel)) return denied();
                Workspace.deleteRecursive(f);
                return "Deleted " + rel;
            }
            case "move_path": {
                File a = Workspace.resolve(env.ws, need(c, "from"));
                File b = Workspace.resolve(env.ws, need(c, "to"));
                if (!a.exists()) throw new IOException("Not found: " + c.attrs.get("from"));
                if (!ok(env, "Move", c.attrs.get("from") + " -> " + c.attrs.get("to"))) return denied();
                File p = b.getParentFile();
                if (p != null) //noinspection ResultOfMethodCallIgnored
                    p.mkdirs();
                if (!a.renameTo(b)) throw new IOException("Move failed");
                return "Moved " + c.attrs.get("from") + " -> " + c.attrs.get("to");
            }
            case "search_files": {
                String q = need(c, "query");
                Pattern p;
                try { p = Pattern.compile(q, Pattern.CASE_INSENSITIVE); } catch (Exception e) { p = Pattern.compile(Pattern.quote(q), Pattern.CASE_INSENSITIVE); }
                File root = Workspace.resolve(env.ws, c.attr("path", "."));
                StringBuilder sb = new StringBuilder();
                int[] hits = {0};
                searchDir(env.ws, root, p, sb, hits);
                return hits[0] == 0 ? "No matches." : hits[0] + " match(es):\n" + sb;
            }

            // ------------------------------------------------------------ web
            case "web_fetch":
                return WebTools.fetch(need(c, "url"), c.attr("mode", "text"));
            case "web_clone": {
                if (!ok(env, "Clone website", need(c, "url"))) return denied();
                return WebTools.clone(env, c.attrs.get("url"), c.attr("dir", "clone"), c.attrBool("render", false),
                        c.attrBool("keepjs", false), c.attrInt("maxfiles", 120));
            }
            case "preview_web": {
                File f = Workspace.resolve(env.ws, c.attr("path", "index.html"));
                if (f.isDirectory()) f = new File(f, "index.html");
                if (!f.isFile()) throw new IOException("Not found: " + c.attr("path", "index.html"));
                String name = f.getParentFile() != null && !f.getParentFile().equals(env.ws) ? f.getParentFile().getName() : f.getName();
                ExtraDb.get().addArtifact(env.sessionId, name + " (web preview)", f.getAbsolutePath(), "web", f.length());
                return "Registered a web preview artifact for " + Workspace.rel(env.ws, f) + ". The user can open it from Artifacts in the side menu.";
            }

            // ------------------------------------------------------------ apk
            case "apk_info": return ApkTools.info(env.ctx, ApkTools.apk(env.ws, need(c, "path")));
            case "apk_list": return ApkTools.list(ApkTools.apk(env.ws, need(c, "path")), c.attr("prefix", ""));
            case "apk_manifest": return ApkTools.manifest(env.ctx, ApkTools.apk(env.ws, need(c, "path")));
            case "apk_read_xml": return ApkTools.readXml(env.ctx, ApkTools.apk(env.ws, need(c, "path")), need(c, "entry"));
            case "apk_resources": return ApkTools.resources(env.ctx, ApkTools.apk(env.ws, need(c, "path")), c.attr("type", "all"));
            case "apk_classes": return ApkTools.classes(ApkTools.apk(env.ws, need(c, "path")), c.attr("filter", ""));
            case "apk_smali": return ApkTools.smali(ApkTools.apk(env.ws, need(c, "path")), need(c, "class"), c.attrInt("start", 1), c.attrInt("end", 0));
            case "apk_search": return ApkTools.search(ApkTools.apk(env.ws, need(c, "path")), need(c, "query"));
            case "apk_extract": {
                File apk = ApkTools.apk(env.ws, need(c, "path"));
                File dest = Workspace.resolve(env.ws, c.attr("dest", "extracted"));
                if (!ok(env, "Extract from APK", need(c, "entry") + " -> " + c.attr("dest", "extracted"))) return denied();
                //noinspection ResultOfMethodCallIgnored
                dest.mkdirs();
                return ApkTools.extract(env.ctx, apk, c.attrs.get("entry"), dest, c.attrBool("decode", true));
            }
            case "view_image": {
                File img;
                if (c.attrs.containsKey("apk")) {
                    File apk = ApkTools.apk(env.ws, c.attrs.get("apk"));
                    String entry = need(c, "entry");
                    File cache = new File(env.ws, ".cache");
                    //noinspection ResultOfMethodCallIgnored
                    cache.mkdirs();
                    img = new File(cache, entry.replace('/', '_'));
                    try (FileOutputStream o = new FileOutputStream(img)) { o.write(ApkTools.readEntry(apk, entry)); }
                } else {
                    String p = need(c, "path");
                    img = p.startsWith("/") ? new File(p) : Workspace.resolve(env.ws, p);
                }
                if (!img.isFile()) throw new IOException("Image not found: " + img.getName());
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(img.getAbsolutePath(), o);
                if (o.outWidth <= 0) throw new IOException("Not a decodable image (vector XML drawables cannot be viewed): " + img.getName());
                AttachUtil.Att a = new AttachUtil.Att();
                a.name = img.getName();
                a.mime = "image/png";
                a.path = img.getAbsolutePath();
                res.atts.add(a);
                return "Image attached: " + img.getName() + " (" + o.outWidth + "x" + o.outHeight + "). Look at it in the next message.";
            }
            case "apk_repack": {
                File in = ApkTools.apk(env.ws, need(c, "path"));
                File out = Workspace.resolve(env.ws, need(c, "out"));
                if (!ok(env, "Repack APK", in.getName() + " -> " + out.getName())) return denied();
                return Signer.repack(env.ws, in, out, c.body);
            }
            case "sign_apk": {
                File in = ApkTools.apk(env.ws, need(c, "path"));
                File out = c.attrs.containsKey("out") ? Workspace.resolve(env.ws, c.attrs.get("out"))
                        : new File(Workspace.artifacts(), in.getName().replaceAll("(?i)\\.apk$", "") + "-signed.apk");
                if (!ok(env, "Sign APK", in.getName())) return denied();
                String msg = Signer.sign(in, out);
                ExtraDb.get().addArtifact(env.sessionId, out.getName(), out.getAbsolutePath(), "apk", out.length());
                return msg;
            }
            case "install_apk": {
                final File apk = ApkTools.apk(env.ws, need(c, "path"));
                if (!ok(env, "Install APK", apk.getName())) return denied();
                ModoraApp.MAIN.post(() -> Installer.install(ModoraApp.instance, apk));
                return "Opened the Android installer for " + apk.getName() + ". The user must confirm.";
            }

            // ------------------------------------------------------------ project / github
            case "scaffold_project": {
                File root = Workspace.resolve(env.ws, c.attr("dir", "."));
                String app = c.attr("app", "My App");
                String pkg = c.attr("package", "com.example." + Workspace.slug(app).replace("-", "").replaceAll("[^a-z0-9]", "x"));
                if (!ok(env, "Create project files", root.getAbsolutePath())) return denied();
                return Scaffold.generate(env.ws, root, c.attr("kind", "webview"), app, pkg, c.attr("webdir", ""));
            }
            case "github_push": {
                GithubClient gh = gh();
                String[] rp = repo(env, c, gh);
                String branch = c.attr("branch", "main");
                File dir = Workspace.resolve(env.ws, c.attr("dir", "."));
                if (!ok(env, "Push to GitHub", rp[0] + "/" + rp[1] + " (" + branch + ")")) return denied();
                GithubClient.PushResult pr = gh.push(rp[0], rp[1], branch, dir, c.attr("message", "Update from Modora"), c.attrBool("mirror", false));
                Prefs.putS("gh_sha_" + rp[0] + "/" + rp[1], pr.sha);
                Prefs.putS("gh_branch_" + rp[0] + "/" + rp[1], branch);
                return (pr.changed ? "Pushed " + pr.files + " files. " : "No changes to push (" + pr.files + " files already up to date). ")
                        + "Commit " + pr.sha.substring(0, 7) + " on " + rp[0] + "/" + rp[1] + "@" + branch + "\n" + pr.url
                        + "\nNext: github_build repo=" + rp[0] + "/" + rp[1] + " (the workflow starts automatically).";
            }
            case "github_build": {
                GithubClient gh = gh();
                String[] rp = repo(env, c, gh);
                String key = rp[0] + "/" + rp[1];
                String branch = Prefs.s("gh_branch_" + key, c.attr("branch", "main"));
                String sha = Prefs.s("gh_sha_" + key, "");
                int timeout = c.attrInt("timeout", 900);
                com.google.gson.JsonObject run = gh.waitRun(rp[0], rp[1], branch, sha, c.attrBool("wait", true) ? timeout : 5, env);
                if (run == null) {
                    res.ok = false;
                    return "No workflow run started for this commit. Check that .github/workflows/build.yml exists in the repo, "
                            + "Actions is enabled, and the token has the \"workflow\" scope.";
                }
                long id = run.get("id").getAsLong();
                String concl = run.get("conclusion").isJsonNull() ? "unknown" : run.get("conclusion").getAsString();
                Prefs.putL("gh_run_" + key, id);
                String url = run.get("html_url").getAsString();
                if ("success".equals(concl)) return "Build #" + run.get("run_number").getAsInt() + " succeeded.\n" + url
                        + "\nNext: github_download repo=" + key;
                res.ok = false;
                return "Build #" + run.get("run_number").getAsInt() + " " + concl.toUpperCase() + ". " + url
                        + "\nFailure details from the logs:\n" + gh.failureExcerpt(rp[0], rp[1], id)
                        + "\nFix the cause with edit_file/write_file, then github_push and github_build again.";
            }
            case "github_download": {
                GithubClient gh = gh();
                String[] rp = repo(env, c, gh);
                String key = rp[0] + "/" + rp[1];
                long runId = Prefs.l("gh_run_" + key, 0);
                if (runId == 0) throw new IOException("No finished build known for " + key + ". Run github_build first.");
                if (!ok(env, "Download build artifact", key)) return denied();
                File dest = new File(Workspace.artifacts(), rp[1]);
                List<File> files = gh.downloadArtifact(rp[0], rp[1], runId, dest);
                StringBuilder sb = new StringBuilder("Downloaded " + files.size() + " file(s) to " + dest.getAbsolutePath() + ":\n");
                for (File f : files) {
                    boolean apk = f.getName().toLowerCase().endsWith(".apk");
                    ExtraDb.get().addArtifact(env.sessionId, f.getName(), f.getAbsolutePath(), apk ? "apk" : "file", f.length());
                    sb.append("  ").append(f.getName()).append(" (").append(Workspace.human(f.length())).append(")\n");
                }
                return sb + "The user can install it from Artifacts in the side menu.";
            }
            case "update_tasks":
                return "Task list updated.";
            default:
                throw new IOException("Unknown tool \"" + c.name + "\". Use only the tools listed in the system prompt.");
        }
    }

    private static String denied() { return "The user denied this action."; }

    private static GithubClient gh() throws IOException {
        String t = Prefs.ghToken();
        if (t.isEmpty()) throw new IOException("No GitHub token saved. Ask the user to open Settings > GitHub and save a token (scopes: repo, workflow).");
        return new GithubClient(t);
    }

    /** @return {owner, name} */
    private static String[] repo(Env env, ToolCall c, GithubClient gh) throws IOException {
        String r = c.attr("repo", "");
        if (r.contains("/")) {
            String[] p = r.split("/", 2);
            return new String[]{p[0], p[1]};
        }
        String owner = Prefs.ghOwner();
        if (owner.isEmpty()) owner = gh.login();
        String name = r.isEmpty() ? Workspace.slug(env.ws.getName()) : r;
        return new String[]{owner, name};
    }

    private static String trimOne(String s) {
        if (s.startsWith("\r\n")) s = s.substring(2); else if (s.startsWith("\n")) s = s.substring(1);
        if (s.endsWith("\n")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static int countOf(String text, String sub) {
        if (sub.isEmpty()) return 0;
        int n = 0, i = 0;
        while ((i = text.indexOf(sub, i)) >= 0) { n++; i += sub.length(); }
        return n;
    }

    private static String readText(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static boolean looksBinary(File f) {
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[512];
            int n = in.read(b);
            for (int i = 0; i < n; i++) if (b[i] == 0) return true;
        } catch (IOException ignored) {}
        return false;
    }

    private static void searchDir(File ws, File dir, Pattern p, StringBuilder sb, int[] hits) {
        File[] kids = dir.isDirectory() ? dir.listFiles() : new File[]{dir};
        if (kids == null) return;
        for (File f : kids) {
            if (hits[0] >= 100) return;
            String n = f.getName();
            if (f.isDirectory()) {
                if (n.equals(".git") || n.equals("build") || n.equals(".gradle") || n.equals("node_modules") || n.equals(".cache")) continue;
                searchDir(ws, f, p, sb, hits);
                continue;
            }
            if (f.length() > 1_000_000 || !Workspace.isTextName(n)) continue;
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String line;
                int ln = 0;
                while ((line = br.readLine()) != null && hits[0] < 100) {
                    ln++;
                    if (p.matcher(line).find()) {
                        hits[0]++;
                        sb.append(Workspace.rel(ws, f)).append(':').append(ln).append(": ")
                                .append(line.length() > 200 ? line.substring(0, 200) + "..." : line.trim()).append('\n');
                    }
                }
            } catch (IOException ignored) {}
        }
    }
}
