package com.modora.jxs.util;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small regex syntax highlighter tuned for the Modora palette. */
public final class Highlighter {
    private Highlighter() {}

    private static final int COMMENT = 0xFF8A8578, STRING = 0xFF8C5A2B, NUMBER = 0xFF3E6E8E,
            KEYWORD = 0xFF101010, ANNOT = 0xFF7A5C9E, TAG = 0xFF2F6F5E, ATTR = 0xFF9A6A2E,
            TYPE = 0xFF2F6F5E;

    private static final class Lang {
        final Pattern pattern;
        final int[] colors;
        final int[] styles; // 0 normal, 1 bold, 2 italic

        Lang(String[] rx, int[] colors, int[] styles) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < rx.length; i++) {
                if (i > 0) sb.append('|');
                sb.append('(').append(rx[i]).append(')');
            }
            this.pattern = Pattern.compile(sb.toString());
            this.colors = colors;
            this.styles = styles;
        }
    }

    private static final String CSTR = "\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'|`(?:\\\\.|[^`\\\\])*`";
    private static final String NUM = "\\b0x[0-9a-fA-F]+\\b|\\b\\d+(?:\\.\\d+)?[fFlLdD]?\\b";
    private static final String CKW = "\\b(?:abstract|as|async|await|break|case|catch|class|const|continue|data|default|do|else|enum|extends|final|finally|for|fun|function|if|implements|import|in|instanceof|interface|is|let|new|null|object|override|package|private|protected|public|return|static|super|switch|this|throw|throws|true|false|try|typeof|val|var|void|when|while|int|long|float|double|boolean|char|byte|short|string|def|from|export|struct|impl|fn|mut|pub|use|mod|type|where|yield|with|lateinit|init|companion|sealed|internal|open|suspend|inline|synchronized|volatile|native|transient)\\b";

    private static final Map<String, Lang> CACHE = new HashMap<>();

    private static Lang cLike() {
        return get("c", () -> new Lang(
                new String[]{"//[^\\n]*|/\\*[\\s\\S]*?\\*/", CSTR, "@\\w+", NUM, CKW},
                new int[]{COMMENT, STRING, ANNOT, NUMBER, KEYWORD}, new int[]{2, 0, 0, 0, 1}));
    }

    private interface Make { Lang make(); }

    private static synchronized Lang get(String key, Make m) {
        Lang l = CACHE.get(key);
        if (l == null) { l = m.make(); CACHE.put(key, l); }
        return l;
    }

    private static Lang forLang(String lang) {
        String l = lang == null ? "" : lang.toLowerCase();
        switch (l) {
            case "xml": case "html": case "htm": case "svg": case "vue":
                return get("xml", () -> new Lang(
                        new String[]{"<!--[\\s\\S]*?-->", "\"[^\"]*\"|'[^']*'", "</?[\\w:.-]+|/?>", "[\\w:.-]+(?==)"},
                        new int[]{COMMENT, STRING, TAG, ATTR}, new int[]{2, 0, 1, 0}));
            case "json": case "webmanifest":
                return get("json", () -> new Lang(
                        new String[]{"\"(?:\\\\.|[^\"\\\\])*\"(?=\\s*:)", "\"(?:\\\\.|[^\"\\\\])*\"", "-?\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?\\b", "\\b(?:true|false|null)\\b"},
                        new int[]{ATTR, STRING, NUMBER, KEYWORD}, new int[]{0, 0, 0, 1}));
            case "css": case "scss":
                return get("css", () -> new Lang(
                        new String[]{"/\\*[\\s\\S]*?\\*/", "\"[^\"]*\"|'[^']*'", "#[0-9a-fA-F]{3,8}\\b", "-?\\d+(?:\\.\\d+)?(?:px|em|rem|%|vh|vw|s|ms|dp|sp)?\\b", "[\\w-]+(?=\\s*:)"},
                        new int[]{COMMENT, STRING, NUMBER, NUMBER, ATTR}, new int[]{2, 0, 0, 0, 0}));
            case "py": case "python": case "sh": case "bash": case "shell": case "yaml": case "yml":
            case "properties": case "toml": case "rb": case "ruby": case "dockerfile":
                return get("hash", () -> new Lang(
                        new String[]{"#[^\\n]*", "\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'", NUM,
                                "\\b(?:def|class|import|from|return|if|elif|else|for|while|in|not|and|or|is|None|True|False|try|except|finally|with|as|lambda|pass|break|continue|raise|yield|global|async|await|then|fi|do|done|case|esac|function|echo|export|cd|set|local|true|false|null)\\b"},
                        new int[]{COMMENT, STRING, NUMBER, KEYWORD}, new int[]{2, 0, 0, 1}));
            case "smali":
                return get("smali", () -> new Lang(
                        new String[]{"#[^\\n]*", "\"(?:\\\\.|[^\"\\\\])*\"", "\\.(?:class|super|source|field|method|end method|annotation|end annotation|locals|registers|param|line|prologue|implements|end field|end param)\\b",
                                "\\b(?:invoke-[\\w/]+|move-[\\w/-]+|const(?:-[\\w/]+)?|return(?:-[\\w]+)?|if-[\\w]+|goto(?:/\\d+)?|[is](?:get|put)(?:-[\\w]+)?|new-[\\w]+|check-cast|instance-of|throw|a(?:get|put)(?:-[\\w]+)?|(?:add|sub|mul|div|rem|and|or|xor|shl|shr)-[\\w/]+|nop)\\b",
                                "L[\\w/$]+;", "\\b[vp]\\d+\\b"},
                        new int[]{COMMENT, STRING, KEYWORD, KEYWORD, TYPE, NUMBER}, new int[]{2, 0, 1, 1, 0, 0}));
            case "sql":
                return get("sql", () -> new Lang(
                        new String[]{"--[^\\n]*", "'(?:''|[^'])*'", NUM, "(?i)\\b(?:select|from|where|insert|into|values|update|set|delete|create|table|drop|alter|join|left|right|inner|on|group|by|order|limit|and|or|not|null|primary|key|integer|text)\\b"},
                        new int[]{COMMENT, STRING, NUMBER, KEYWORD}, new int[]{2, 0, 0, 1}));
            default:
                return cLike();
        }
    }

    public static CharSequence apply(String code, String lang) {
        SpannableStringBuilder sb = new SpannableStringBuilder(code);
        if (code.length() > 80000) return sb;
        try {
            Lang l = forLang(lang);
            Matcher m = l.pattern.matcher(code);
            while (m.find()) {
                for (int g = 1; g <= l.colors.length; g++) {
                    if (m.start(g) >= 0) {
                        sb.setSpan(new ForegroundColorSpan(l.colors[g - 1]), m.start(g), m.end(g),
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        if (l.styles[g - 1] == 1)
                            sb.setSpan(new StyleSpan(Typeface.BOLD), m.start(g), m.end(g), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        else if (l.styles[g - 1] == 2)
                            sb.setSpan(new StyleSpan(Typeface.ITALIC), m.start(g), m.end(g), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        break;
                    }
                }
            }
        } catch (Exception ignored) {}
        return sb;
    }
}
