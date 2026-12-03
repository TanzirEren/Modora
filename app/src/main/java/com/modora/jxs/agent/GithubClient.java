package com.modora.jxs.agent;

import android.util.Base64;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.modora.jxs.util.Net;
import com.modora.jxs.util.Workspace;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Minimal GitHub REST client: push a folder, wait for the Actions run, read failures, fetch the APK. */
final class GithubClient {
    static final class GhException extends IOException {
        final int code;
        GhException(int code, String msg) { super("GitHub " + code + ": " + msg); this.code = code; }
    }

    static final class PushResult {
        String sha, url;
        int files;
        boolean changed;
    }

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private final String token;
    private final OkHttpClient http = Net.client(15, 90);

    GithubClient(String token) { this.token = token; }

    private Request.Builder req(String path) {
        return new Request.Builder()
                .url(path.startsWith("http") ? path : "https://api.github.com" + path)
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "Modora");
    }

    JsonElement call(String method, String path, JsonObject body) throws IOException {
        RequestBody rb = body == null
                ? ("GET".equals(method) ? null : RequestBody.create("", JSON))
                : RequestBody.create(body.toString(), JSON);
        try (Response r = http.newCall(req(path).method(method, rb).build()).execute()) {
            String s = r.body() != null ? r.body().string() : "";
            if (!r.isSuccessful()) {
                String msg = s;
                try { msg = JsonParser.parseString(s).getAsJsonObject().get("message").getAsString(); } catch (Exception ignored) {}
                throw new GhException(r.code(), msg);
            }
            return s.isEmpty() ? JsonNull.INSTANCE : JsonParser.parseString(s);
        }
    }

    byte[] bytes(String path) throws IOException {
        try (Response r = http.newCall(req(path).build()).execute()) {
            if (!r.isSuccessful()) throw new GhException(r.code(), "download failed");
            return r.body() == null ? new byte[0] : r.body().bytes();
        }
    }

    String login() throws IOException {
        return call("GET", "/user", null).getAsJsonObject().get("login").getAsString();
    }

    void ensureRepo(String owner, String name) throws IOException {
        try {
            call("GET", "/repos/" + owner + "/" + name, null);
        } catch (GhException e) {
            if (e.code != 404) throw e;
            JsonObject b = new JsonObject();
            b.addProperty("name", name);
            b.addProperty("private", true);
            b.addProperty("auto_init", true);
            String me = login();
            call("POST", me.equalsIgnoreCase(owner) ? "/user/repos" : "/orgs/" + owner + "/repos", b);
            try { Thread.sleep(2500); } catch (InterruptedException ignored) {}
        }
    }

    // ------------------------------------------------------------------ push

    private static final Set<String> SKIP_DIRS = new HashSet<>(java.util.Arrays.asList(
            ".git", "build", ".gradle", ".idea", ".cache", "artifacts", "node_modules", ".cxx"));

    private static void collect(File root, File dir, List<File> out) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File f : kids) {
            String n = f.getName();
            if (f.isDirectory()) { if (!SKIP_DIRS.contains(n)) collect(root, f, out); continue; }
            String l = n.toLowerCase();
            if (l.endsWith(".jks") || l.endsWith(".keystore") || l.endsWith(".p12") || l.equals("local.properties")) continue;
            out.add(f);
        }
    }

    private static String textOrNull(byte[] data) {
        if (data.length > 900_000) return null;
        for (int i = 0; i < Math.min(data.length, 4096); i++) if (data[i] == 0) return null;
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    PushResult push(String owner, String repo, String branch, File dir, String message, boolean mirror) throws IOException {
        ensureRepo(owner, repo);
        String base = "/repos/" + owner + "/" + repo;
        String baseSha;
        try {
            baseSha = call("GET", base + "/git/ref/heads/" + branch, null).getAsJsonObject()
                    .getAsJsonObject("object").get("sha").getAsString();
        } catch (GhException e) {
            if (e.code != 404 && e.code != 409) throw e;
            String def = call("GET", base, null).getAsJsonObject().get("default_branch").getAsString();
            baseSha = call("GET", base + "/git/ref/heads/" + def, null).getAsJsonObject()
                    .getAsJsonObject("object").get("sha").getAsString();
            JsonObject nr = new JsonObject();
            nr.addProperty("ref", "refs/heads/" + branch);
            nr.addProperty("sha", baseSha);
            call("POST", base + "/git/refs", nr);
        }
        String baseTree = call("GET", base + "/git/commits/" + baseSha, null).getAsJsonObject()
                .getAsJsonObject("tree").get("sha").getAsString();

        List<File> files = new ArrayList<>();
        collect(dir, dir, files);
        if (files.isEmpty()) throw new IOException("Nothing to push: " + dir.getAbsolutePath() + " has no files");
        JsonArray tree = new JsonArray();
        Set<String> local = new HashSet<>();
        for (File f : files) {
            String rel = Workspace.rel(dir, f).replace(File.separatorChar, '/');
            local.add(rel);
            byte[] data = readAll(f);
            JsonObject e = new JsonObject();
            e.addProperty("path", rel);
            e.addProperty("mode", f.getName().equals("gradlew") ? "100755" : "100644");
            e.addProperty("type", "blob");
            String text = textOrNull(data);
            if (text != null) {
                e.addProperty("content", text);
            } else {
                JsonObject bl = new JsonObject();
                bl.addProperty("content", Base64.encodeToString(data, Base64.NO_WRAP));
                bl.addProperty("encoding", "base64");
                e.addProperty("sha", call("POST", base + "/git/blobs", bl).getAsJsonObject().get("sha").getAsString());
            }
            tree.add(e);
        }
        if (mirror) {
            JsonObject old = call("GET", base + "/git/trees/" + baseTree + "?recursive=1", null).getAsJsonObject();
            for (JsonElement el : old.getAsJsonArray("tree")) {
                JsonObject o = el.getAsJsonObject();
                if (!"blob".equals(o.get("type").getAsString())) continue;
                String p = o.get("path").getAsString();
                if (local.contains(p)) continue;
                JsonObject d = new JsonObject();
                d.addProperty("path", p);
                d.addProperty("mode", "100644");
                d.addProperty("type", "blob");
                d.add("sha", JsonNull.INSTANCE);
                tree.add(d);
            }
        }
        JsonObject tb = new JsonObject();
        tb.addProperty("base_tree", baseTree);
        tb.add("tree", tree);
        String newTree = call("POST", base + "/git/trees", tb).getAsJsonObject().get("sha").getAsString();

        PushResult res = new PushResult();
        res.files = files.size();
        if (newTree.equals(baseTree)) {
            res.sha = baseSha;
            res.changed = false;
        } else {
            JsonObject cb = new JsonObject();
            cb.addProperty("message", message);
            cb.addProperty("tree", newTree);
            JsonArray parents = new JsonArray();
            parents.add(baseSha);
            cb.add("parents", parents);
            res.sha = call("POST", base + "/git/commits", cb).getAsJsonObject().get("sha").getAsString();
            JsonObject ub = new JsonObject();
            ub.addProperty("sha", res.sha);
            call("PATCH", base + "/git/refs/heads/" + branch, ub);
            res.changed = true;
        }
        res.url = "https://github.com/" + owner + "/" + repo + "/tree/" + branch;
        return res;
    }

    // ------------------------------------------------------------------ actions

    /** Waits for the run of this commit to finish. Returns null if no run ever started. */
    JsonObject waitRun(String owner, String repo, String branch, String sha, int timeoutSec,
                       ToolRunner.Env env) throws IOException {
        String base = "/repos/" + owner + "/" + repo + "/actions/runs?per_page=5"
                + (sha != null && !sha.isEmpty() ? "&head_sha=" + sha : "&branch=" + branch);
        long end = System.currentTimeMillis() + timeoutSec * 1000L;
        long startedLooking = System.currentTimeMillis();
        while (System.currentTimeMillis() < end && !env.cancelled) {
            JsonArray runs = call("GET", base, null).getAsJsonObject().getAsJsonArray("workflow_runs");
            if (runs != null && runs.size() > 0) {
                JsonObject run = runs.get(0).getAsJsonObject();
                if ("completed".equals(run.get("status").getAsString())) return run;
            } else if (System.currentTimeMillis() - startedLooking > 120_000) {
                return null;
            }
            try { Thread.sleep(7000); } catch (InterruptedException ignored) { break; }
        }
        throw new IOException(env.cancelled ? "Cancelled" : "Timed out while waiting for the build (still running on GitHub).");
    }

    /** Reads the run logs and returns the part that explains the failure. */
    String failureExcerpt(String owner, String repo, long runId) {
        try {
            byte[] zip = bytes("/repos/" + owner + "/" + repo + "/actions/runs/" + runId + "/logs");
            StringBuilder best = new StringBuilder();
            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
                ZipEntry e;
                while ((e = zis.getNextEntry()) != null) {
                    if (e.isDirectory() || !e.getName().endsWith(".txt")) continue;
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = zis.read(buf)) > 0 && bos.size() < 800_000) bos.write(buf, 0, n);
                    String text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                    String ex = excerpt(text);
                    if (ex != null && best.length() < 7000) best.append("--- ").append(e.getName()).append(" ---\n").append(ex).append('\n');
                }
            }
            return best.length() == 0 ? "(no error lines found in the logs, open the run on GitHub)" : best.toString();
        } catch (Exception ex) {
            return "(could not download logs: " + ex.getMessage() + ")";
        }
    }

    private static String excerpt(String text) {
        String[] lines = text.split("\n");
        int idx = -1;
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            if (l.contains("error:") || l.contains("FAILURE: Build failed") || l.contains("What went wrong")
                    || l.contains("Execution failed") || l.contains("AAPT: error") || l.matches(".*\\be: file:.*")
                    || l.contains("Could not resolve") || l.contains("cannot find symbol")) { idx = i; break; }
        }
        if (idx < 0) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(0, idx - 6); i < Math.min(lines.length, idx + 45); i++) {
            sb.append(lines[i].replaceFirst("^\\d{4}-\\d\\d-\\d\\dT[\\d:.]+Z ", "")).append('\n');
        }
        return sb.toString();
    }

    /** Downloads the newest artifact of the run into dest and returns the extracted files. */
    List<File> downloadArtifact(String owner, String repo, long runId, File dest) throws IOException {
        JsonArray arts = call("GET", "/repos/" + owner + "/" + repo + "/actions/runs/" + runId + "/artifacts", null)
                .getAsJsonObject().getAsJsonArray("artifacts");
        if (arts == null || arts.size() == 0) throw new IOException("This run produced no artifacts");
        JsonObject a = arts.get(0).getAsJsonObject();
        byte[] zip = bytes(a.get("archive_download_url").getAsString());
        //noinspection ResultOfMethodCallIgnored
        dest.mkdirs();
        List<File> out = new ArrayList<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                File f = new File(dest, new File(e.getName()).getName());
                try (FileOutputStream fo = new FileOutputStream(f)) {
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = zis.read(buf)) > 0) fo.write(buf, 0, n);
                }
                out.add(f);
            }
        }
        return out;
    }

    private static byte[] readAll(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }
}
