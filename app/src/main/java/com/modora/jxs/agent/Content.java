package com.modora.jxs.agent;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits an assistant message into text, fenced code and tool-call segments.
 * Works on half-written (streaming) text too: unfinished segments have closed == false.
 */
public final class Content {
    private Content() {}

    public static final int TEXT = 0, CODE = 1, TOOL = 2;

    public static final class Seg {
        public int type;
        public String text = "";
        public String lang = "", path = "", mode = "code", code = "";
        public boolean closed = true;
        public ToolCall tool;
    }

    public static List<Seg> parse(String s) {
        List<Seg> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        int n = s.length(), i = 0;
        StringBuilder text = new StringBuilder();
        while (i < n) {
            int f = s.indexOf("```", i);
            int t = indexOfTool(s, i);
            if (f < 0 && t < 0) { text.append(s, i, n); break; }
            if (t >= 0 && (f < 0 || t < f)) {
                text.append(s, i, t);
                flush(out, text);
                int[] end = new int[1];
                ToolCall tc = parseTool(s, t, end);
                addTool(out, tc);
                i = end[0];
            } else {
                text.append(s, i, f);
                flush(out, text);
                int hdrEnd = s.indexOf('\n', f + 3);
                if (hdrEnd < 0) { // header still streaming
                    out.add(codeSeg(s.substring(f + 3).trim(), "", false));
                    i = n;
                    continue;
                }
                String info = s.substring(f + 3, hdrEnd).trim();
                int close = closingFence(s, hdrEnd + 1);
                String code;
                boolean closed;
                int next;
                if (close < 0) { code = s.substring(hdrEnd + 1); closed = false; next = n; }
                else {
                    code = s.substring(hdrEnd + 1, close);
                    closed = true;
                    int le = s.indexOf('\n', close);
                    next = le < 0 ? n : le + 1;
                }
                if (code.endsWith("\n")) code = code.substring(0, code.length() - 1);
                String trimmed = code.trim();
                if (trimmed.startsWith("<tool")) { // a tool call the model wrapped in a code fence
                    int[] e2 = new int[1];
                    ToolCall tc = parseTool(trimmed, 0, e2);
                    if (tc.name != null) { addTool(out, tc); i = next; continue; }
                }
                out.add(codeSeg(info, code, closed));
                i = next;
            }
        }
        flush(out, text);
        return out;
    }

    private static void addTool(List<Seg> out, ToolCall tc) {
        if (tc == null || tc.name == null) return;
        Seg g = new Seg();
        g.type = TOOL;
        g.tool = tc;
        g.closed = tc.closed;
        out.add(g);
    }

    private static void flush(List<Seg> out, StringBuilder text) {
        String t = text.toString().trim();
        text.setLength(0);
        if (t.isEmpty()) return;
        Seg g = new Seg();
        g.type = TEXT;
        g.text = t;
        out.add(g);
    }

    private static int closingFence(String s, int from) {
        int pos = from;
        while (true) {
            int idx = s.indexOf("```", pos);
            if (idx < 0) return -1;
            if (idx == from || s.charAt(idx - 1) == '\n') return idx;
            pos = idx + 3;
        }
    }

    private static int indexOfTool(String s, int from) {
        int pos = from;
        while (true) {
            int idx = s.indexOf("<tool", pos);
            if (idx < 0) return -1;
            int after = idx + 5;
            if (after >= s.length()) return idx;
            char c = s.charAt(after);
            if (Character.isWhitespace(c) || c == '>' || c == '/') return idx;
            pos = after;
        }
    }

    static ToolCall parseTool(String s, int start, int[] endRef) {
        ToolCall tc = new ToolCall();
        int n = s.length(), p = start + 5;
        boolean headerDone = false, selfClose = false;
        while (p < n) {
            char c = s.charAt(p);
            if (Character.isWhitespace(c)) { p++; continue; }
            if (c == '>') { p++; headerDone = true; break; }
            if (c == '/' && p + 1 < n && s.charAt(p + 1) == '>') { p += 2; selfClose = true; headerDone = true; break; }
            int ns = p;
            while (p < n && (Character.isLetterOrDigit(s.charAt(p)) || s.charAt(p) == '_' || s.charAt(p) == '-' || s.charAt(p) == ':')) p++;
            if (p == ns) { p++; continue; }
            String key = s.substring(ns, p);
            while (p < n && Character.isWhitespace(s.charAt(p))) p++;
            String val = "true";
            if (p < n && s.charAt(p) == '=') {
                p++;
                while (p < n && Character.isWhitespace(s.charAt(p))) p++;
                if (p < n && (s.charAt(p) == '"' || s.charAt(p) == '\'')) {
                    char q = s.charAt(p++);
                    StringBuilder v = new StringBuilder();
                    while (p < n && s.charAt(p) != q) {
                        if (s.charAt(p) == '\\' && p + 1 < n) { v.append(s.charAt(p + 1)); p += 2; }
                        else v.append(s.charAt(p++));
                    }
                    p++;
                    val = unescape(v.toString());
                } else {
                    int vs = p;
                    while (p < n && !Character.isWhitespace(s.charAt(p)) && s.charAt(p) != '>') p++;
                    val = s.substring(vs, p);
                }
            }
            if (key.equals("name")) tc.name = val; else tc.attrs.put(key, val);
        }
        if (!headerDone) { tc.closed = false; endRef[0] = n; return tc; }
        if (selfClose) { tc.closed = true; endRef[0] = p; return tc; }
        int close = s.indexOf("</tool>", p);
        String body;
        if (close < 0) { body = s.substring(p); tc.closed = false; endRef[0] = n; }
        else { body = s.substring(p, close); tc.closed = true; endRef[0] = close + 7; }
        if (body.startsWith("\r\n")) body = body.substring(2); else if (body.startsWith("\n")) body = body.substring(1);
        if (body.endsWith("\n")) body = body.substring(0, body.length() - 1);
        tc.body = body;
        return tc;
    }

    private static String unescape(String v) {
        return v.replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
    }

    private static Seg codeSeg(String info, String code, boolean closed) {
        Seg g = new Seg();
        g.type = CODE;
        g.code = code;
        g.closed = closed;
        String lang = "", path = "", mode = "code";
        for (String tok : info.split("\\s+")) {
            if (tok.isEmpty()) continue;
            int eq = tok.indexOf('=');
            if (eq > 0) {
                String k = tok.substring(0, eq).toLowerCase();
                String v = tok.substring(eq + 1).replace("\"", "").replace("'", "");
                if (k.equals("path") || k.equals("file") || k.equals("title")) path = v;
                else if (k.equals("mode")) mode = v.toLowerCase();
                else if (k.equals("lang")) lang = v;
            } else if (lang.isEmpty()) {
                int colon = tok.indexOf(':');
                if (colon > 0 && colon < tok.length() - 1
                        && (tok.substring(colon + 1).contains(".") || tok.substring(colon + 1).contains("/"))) {
                    lang = tok.substring(0, colon);
                    path = tok.substring(colon + 1);
                } else if ((tok.contains("/") || tok.matches(".*\\.[A-Za-z0-9]{1,6}$")) && !tok.matches("^[A-Za-z0-9+#_-]+$")) {
                    path = tok;
                } else {
                    lang = tok;
                }
            }
        }
        if (lang.isEmpty() && !path.isEmpty()) {
            int d = path.lastIndexOf('.');
            lang = d >= 0 ? path.substring(d + 1) : "";
        }
        g.lang = lang;
        g.path = path;
        g.mode = mode;
        return g;
    }
}
