package com.modora.jxs.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The text stored in a "tool" message: one <tool_result> block per executed call. */
public final class Results {
    private Results() {}

    public static final class Item {
        public int index;
        public String name = "";
        public boolean ok = true;
        public String text = "";
    }

    private static final Pattern P = Pattern.compile(
            "(?s)<tool_result index=\"(\\d+)\" name=\"([^\"]*)\" status=\"(\\w+)\">\\n?(.*?)\\n?</tool_result>");

    public static String format(List<ToolRunner.Result> rs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rs.size(); i++) {
            ToolRunner.Result r = rs.get(i);
            sb.append("<tool_result index=\"").append(i).append("\" name=\"").append(r.name)
                    .append("\" status=\"").append(r.ok ? "ok" : "error").append("\">\n")
                    .append(r.text).append("\n</tool_result>\n");
        }
        return sb.toString();
    }

    public static List<Item> parse(String content) {
        List<Item> out = new ArrayList<>();
        if (content == null) return out;
        Matcher m = P.matcher(content);
        while (m.find()) {
            Item it = new Item();
            it.index = Integer.parseInt(m.group(1));
            it.name = m.group(2);
            it.ok = "ok".equals(m.group(3));
            it.text = m.group(4);
            out.add(it);
        }
        return out;
    }

    /** Shortens old tool output so long agent sessions keep fitting into the context window. */
    public static String trim(String content, int maxPer) {
        Matcher m = P.matcher(content);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String body = m.group(4);
            if (body.length() > maxPer) body = body.substring(0, maxPer) + "\n...[older output trimmed]";
            m.appendReplacement(sb, Matcher.quoteReplacement("<tool_result index=\"" + m.group(1) + "\" name=\""
                    + m.group(2) + "\" status=\"" + m.group(3) + "\">\n" + body + "\n</tool_result>"));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
