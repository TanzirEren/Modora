package com.modora.jxs.agent;

import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.google.gson.JsonParser;
import com.modora.jxs.ModoraApp;
import com.modora.jxs.util.Net;
import com.modora.jxs.util.Workspace;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** web_fetch and web_clone. */
final class WebTools {
    private WebTools() {}

    static final String UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/124.0 Mobile Safari/537.36";

    // ------------------------------------------------------------------ fetch

    static byte[] get(OkHttpClient c, String url, long max) throws IOException {
        Request r = new Request.Builder().url(url).header("User-Agent", UA).build();
        try (Response resp = c.newCall(r).execute()) {
            if (!resp.isSuccessful()) throw new IOException("HTTP " + resp.code() + " for " + url);
            if (resp.body() == null) return new byte[0];
            long len = resp.body().contentLength();
            if (len > max) throw new IOException("Too large (" + Workspace.human(len) + ")");
            try (InputStream in = resp.body().byteStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                    if (bos.size() > max) throw new IOException("Too large (over " + Workspace.human(max) + ")");
                }
                return bos.toByteArray();
            }
        }
    }

    static String fetch(String url, String mode) throws IOException {
        OkHttpClient c = Net.client(15, 40);
        String body = new String(get(c, url, 3_000_000), StandardCharsets.UTF_8);
        if ("html".equals(mode)) return "URL: " + url + "\n\n" + body;
        String t = body.replaceAll("(?is)<script.*?</script>", " ").replaceAll("(?is)<style.*?</style>", " ")
                .replaceAll("(?s)<[^>]+>", " ")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'")
                .replaceAll("[ \\t\\r\\f]+", " ").replaceAll("\\n\\s*\\n+", "\n").trim();
        return "URL: " + url + "\n\n" + t;
    }

    // ------------------------------------------------------------------ clone

    private static final Pattern P_ATTR = Pattern.compile("(?is)(\\b(?:src|data-src|poster)\\s*=\\s*)([\"'])(.*?)\\2");
    private static final Pattern P_LINK = Pattern.compile("(?is)(<link\\b[^>]*?\\bhref\\s*=\\s*)([\"'])(.*?)\\2");
    private static final Pattern P_SRCSET = Pattern.compile("(?is)(\\bsrcset\\s*=\\s*)([\"'])(.*?)\\2");
    private static final Pattern P_CSSURL = Pattern.compile("(?i)(url\\(\\s*)([\"']?)(.*?)\\2(\\s*\\))");
    private static final Pattern P_IMPORT = Pattern.compile("(?i)(@import\\s+)([\"'])(.*?)\\2");

    private static String transform(String text, Function<String, String> map, boolean html) {
        text = sub(text, P_CSSURL, map, 3, 4);
        text = sub(text, P_IMPORT, map, 3, -1);
        if (html) {
            text = sub(text, P_ATTR, map, 3, -1);
            text = sub(text, P_LINK, map, 3, -1);
            Matcher m = P_SRCSET.matcher(text);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                StringBuilder parts = new StringBuilder();
                for (String part : m.group(3).split(",")) {
                    String p = part.trim();
                    if (p.isEmpty()) continue;
                    String[] ud = p.split("\\s+", 2);
                    if (parts.length() > 0) parts.append(", ");
                    parts.append(map.apply(ud[0])).append(ud.length > 1 ? " " + ud[1] : "");
                }
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + m.group(2) + parts + m.group(2)));
            }
            m.appendTail(sb);
            text = sb.toString();
        }
        return text;
    }

    private static String sub(String text, Pattern p, Function<String, String> map, int refGroup, int tailGroup) {
        Matcher m = p.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String raw = m.group(refGroup);
            String rep = map.apply(raw);
            String quote = m.group(2) == null ? "" : m.group(2);
            String whole = m.group(1) + quote + rep + quote + (tailGroup > 0 ? m.group(tailGroup) : "");
            m.appendReplacement(sb, Matcher.quoteReplacement(whole));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static boolean skip(String r) {
        String l = r.toLowerCase();
        return l.isEmpty() || l.startsWith("data:") || l.startsWith("javascript:") || l.startsWith("mailto:")
                || l.startsWith("tel:") || l.startsWith("#") || l.startsWith("blob:") || l.startsWith("about:");
    }

    private static String localFor(HttpUrl u) {
        String path = u.encodedPath();
        if (path.endsWith("/")) path += "index";
        String name = path.startsWith("/") ? path.substring(1) : path;
        try { name = java.net.URLDecoder.decode(name, "UTF-8"); } catch (Exception ignored) {}
        name = name.replaceAll("[^A-Za-z0-9._/-]", "_");
        if (u.encodedQuery() != null) {
            String h = Integer.toHexString(u.encodedQuery().hashCode());
            int dot = name.lastIndexOf('.');
            name = dot > name.lastIndexOf('/') ? name.substring(0, dot) + "_" + h + name.substring(dot) : name + "_" + h;
        }
        return "assets/" + u.host() + "/" + name;
    }

    private static String relPath(String fromDir, String to) {
        String[] a = fromDir.isEmpty() ? new String[0] : fromDir.split("/");
        String[] b = to.split("/");
        int i = 0;
        while (i < a.length && i < b.length - 1 && a[i].equals(b[i])) i++;
        StringBuilder sb = new StringBuilder();
        for (int k = i; k < a.length; k++) sb.append("../");
        for (int k = i; k < b.length; k++) sb.append(b[k]).append(k < b.length - 1 ? "/" : "");
        return sb.toString();
    }

    private static String dirOf(String local) {
        int s = local.lastIndexOf('/');
        return s < 0 ? "" : local.substring(0, s);
    }

    private static final class Dl {
        HttpUrl url;
        byte[] data;
        String err;
    }

    static String clone(ToolRunner.Env env, String startUrl, String dirRel, boolean render, boolean keepJs,
                        int maxFiles) throws Exception {
        HttpUrl start = HttpUrl.parse(startUrl);
        if (start == null) throw new IOException("Invalid URL: " + startUrl);
        File out = Workspace.resolve(env.ws, dirRel.isEmpty() ? "clone" : dirRel);
        //noinspection ResultOfMethodCallIgnored
        out.mkdirs();
        OkHttpClient client = Net.client(15, 40);

        String html = render ? renderedHtml(startUrl)
                : new String(get(client, startUrl, 6_000_000), StandardCharsets.UTF_8);
        if (render && !keepJs) html = html.replaceAll("(?is)<script\\b.*?</script>", "");
        html = html.replaceAll("(?i)\\s+integrity\\s*=\\s*([\"']).*?\\1", "")
                .replaceAll("(?i)\\s+crossorigin(\\s*=\\s*([\"']).*?\\2)?", "");

        final Map<String, String> urlToLocal = new LinkedHashMap<>(); // absolute url -> local path
        final Map<String, String> cssText = new LinkedHashMap<>();     // local path -> css source
        final Map<String, HttpUrl> cssUrl = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();
        long totalBytes = 0;
        int count = 0;

        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            Set<HttpUrl> level = collect(html, start, urlToLocal);
            for (int depth = 0; depth < 3 && !level.isEmpty() && count < maxFiles && !env.cancelled; depth++) {
                List<Future<Dl>> jobs = new ArrayList<>();
                for (HttpUrl u : level) {
                    if (count + jobs.size() >= maxFiles) break;
                    jobs.add(pool.submit((Callable<Dl>) () -> {
                        Dl d = new Dl();
                        d.url = u;
                        try { d.data = get(client, u.toString(), 8_000_000); } catch (Exception e) { d.err = e.getMessage(); }
                        return d;
                    }));
                }
                Set<HttpUrl> next = new LinkedHashSet<>();
                for (Future<Dl> f : jobs) {
                    Dl d = f.get(90, TimeUnit.SECONDS);
                    String local = urlToLocal.get(d.url.toString());
                    if (d.data == null) { errors.add(d.url + " -> " + d.err); urlToLocal.remove(d.url.toString()); continue; }
                    totalBytes += d.data.length;
                    count++;
                    boolean css = local.endsWith(".css") || d.url.encodedPath().endsWith(".css");
                    if (css) {
                        String text = new String(d.data, StandardCharsets.UTF_8);
                        cssText.put(local, text);
                        cssUrl.put(local, d.url);
                        next.addAll(collect(text, d.url, urlToLocal));
                    } else {
                        File fo = new File(out, local);
                        //noinspection ResultOfMethodCallIgnored
                        fo.getParentFile().mkdirs();
                        try (FileOutputStream os = new FileOutputStream(fo)) { os.write(d.data); }
                    }
                }
                // only download what we do not have yet
                next.removeIf(u -> new File(out, urlToLocal.get(u.toString())).exists()
                        || cssText.containsKey(urlToLocal.get(u.toString())));
                level = next;
            }
        } finally {
            pool.shutdownNow();
        }

        // rewrite css, then html, to point at the local copies
        for (Map.Entry<String, String> e : cssText.entrySet()) {
            final String local = e.getKey();
            final HttpUrl base = cssUrl.get(local);
            String rewritten = transform(e.getValue(), ref -> mapRef(ref, base, dirOf(local), urlToLocal, out), false);
            File fo = new File(out, local);
            //noinspection ResultOfMethodCallIgnored
            fo.getParentFile().mkdirs();
            try (FileOutputStream os = new FileOutputStream(fo)) { os.write(rewritten.getBytes(StandardCharsets.UTF_8)); }
        }
        String finalHtml = transform(html, ref -> mapRef(ref, start, "", urlToLocal, out), true);
        File index = new File(out, "index.html");
        try (FileOutputStream os = new FileOutputStream(index)) { os.write(finalHtml.getBytes(StandardCharsets.UTF_8)); }

        StringBuilder sb = new StringBuilder();
        sb.append("Cloned ").append(startUrl).append(render ? " (rendered DOM, scripts " + (keepJs ? "kept" : "removed") + ")" : "")
                .append("\nSaved ").append(count).append(" assets (").append(Workspace.human(totalBytes))
                .append(") + index.html into ").append(out.getAbsolutePath()).append('\n');
        if (!errors.isEmpty()) {
            sb.append("Failed downloads (").append(errors.size()).append("):\n");
            for (int i = 0; i < Math.min(8, errors.size()); i++) sb.append("  ").append(errors.get(i)).append('\n');
        }
        sb.append("Next: read index.html, then use preview_web path=\"").append(Workspace.rel(env.ws, index)).append("\".");
        return sb.toString();
    }

    /** Finds asset references, registers their local path and returns the absolute URLs to download. */
    private static Set<HttpUrl> collect(String text, HttpUrl base, Map<String, String> urlToLocal) {
        final Set<HttpUrl> found = new LinkedHashSet<>();
        transform(text, ref -> {
            String r = ref.trim();
            if (skip(r)) return ref;
            HttpUrl abs = base.resolve(r);
            if (abs == null || !(abs.scheme().equals("http") || abs.scheme().equals("https"))) return ref;
            HttpUrl clean = abs.newBuilder().fragment(null).build();
            String key = clean.toString();
            if (!urlToLocal.containsKey(key)) {
                urlToLocal.put(key, localFor(clean));
                found.add(clean);
            }
            return ref;
        }, text.contains("<html") || text.contains("<HTML") || text.contains("<body") || text.contains("<link"));
        return found;
    }

    private static String mapRef(String ref, HttpUrl base, String fromDir, Map<String, String> urlToLocal, File out) {
        String r = ref.trim();
        if (skip(r)) return ref;
        HttpUrl abs = base.resolve(r);
        if (abs == null) return ref;
        String local = urlToLocal.get(abs.newBuilder().fragment(null).build().toString());
        if (local == null) return ref;
        String frag = abs.encodedFragment() == null ? "" : "#" + abs.encodedFragment();
        return relPath(fromDir, local) + frag;
    }

    // ------------------------------------------------------------------ rendered DOM (WebView)

    static String renderedHtml(final String url) throws Exception {
        final CountDownLatch latch = new CountDownLatch(1);
        final String[] result = new String[1];
        final boolean[] done = {false};
        ModoraApp.MAIN.post(() -> {
            final WebView wv = new WebView(ModoraApp.instance);
            WebSettings s = wv.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setUserAgentString(UA);
            wv.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageFinished(final WebView view, String u) {
                    ModoraApp.MAIN.postDelayed(() -> {
                        if (done[0]) return;
                        done[0] = true;
                        view.evaluateJavascript("document.documentElement.outerHTML", v -> {
                            try { result[0] = JsonParser.parseString(v).getAsString(); } catch (Exception e) { result[0] = null; }
                            latch.countDown();
                            view.destroy();
                        });
                    }, 3000);
                }
            });
            wv.loadUrl(url);
        });
        if (!latch.await(60, TimeUnit.SECONDS) || result[0] == null) throw new IOException("Could not render the page in a WebView (timeout)");
        return "<!DOCTYPE html>\n" + result[0];
    }
}
