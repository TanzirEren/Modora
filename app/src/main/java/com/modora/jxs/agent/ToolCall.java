package com.modora.jxs.agent;

import java.util.LinkedHashMap;
import java.util.Map;

/** One <tool name="..." attr="..."> body </tool> call written by the model. */
public final class ToolCall {
    public String name;
    public final Map<String, String> attrs = new LinkedHashMap<>();
    public String body = "";
    public boolean closed;

    public String attr(String k, String d) {
        String v = attrs.get(k);
        return v == null || v.isEmpty() ? d : v;
    }

    public int attrInt(String k, int d) {
        try { return Integer.parseInt(attr(k, "").trim()); } catch (Exception e) { return d; }
    }

    public boolean attrBool(String k, boolean d) {
        String v = attr(k, "");
        if (v.isEmpty()) return d;
        return v.equalsIgnoreCase("true") || v.equals("1") || v.equalsIgnoreCase("yes");
    }

    /** Short human label for chips: the most telling argument. */
    public String mainArg() {
        for (String k : new String[]{"path", "url", "query", "class", "entry", "repo", "dir", "app"}) {
            String v = attrs.get(k);
            if (v != null && !v.isEmpty()) return v;
        }
        return "";
    }
}
