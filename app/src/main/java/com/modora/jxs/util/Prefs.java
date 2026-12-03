package com.modora.jxs.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.modora.jxs.ModoraApp;

public final class Prefs {
    private Prefs() {}

    private static SharedPreferences sp() {
        return ModoraApp.instance.getSharedPreferences("modora", Context.MODE_PRIVATE);
    }

    // generic accessors
    public static String s(String k, String d) { return sp().getString(k, d); }
    public static void putS(String k, String v) { sp().edit().putString(k, v).apply(); }
    public static boolean b(String k, boolean d) { return sp().getBoolean(k, d); }
    public static void putB(String k, boolean v) { sp().edit().putBoolean(k, v).apply(); }
    public static int i(String k, int d) { return sp().getInt(k, d); }
    public static void putI(String k, int v) { sp().edit().putInt(k, v).apply(); }
    public static long l(String k, long d) { return sp().getLong(k, d); }
    public static void putL(String k, long v) { sp().edit().putLong(k, v).apply(); }

    public static String systemPrompt() { return s("sys", ""); }
    public static void setSystemPrompt(String v) { putS("sys", v); }

    /** Small by default; changeable from Settings. */
    public static int textSp() { return i("text_sp", 14); }
    public static void setTextSp(int v) { putI("text_sp", v); }

    public static long selProvider() { return l("sel_p", 0); }
    public static String selModel() { return s("sel_m", ""); }
    public static void setSelection(long providerId, String modelId) {
        sp().edit().putLong("sel_p", providerId).putString("sel_m", modelId).apply();
    }

    // agent
    public static String mode() { return s("mode", "build"); }
    public static void setMode(String m) { putS("mode", m); }
    public static boolean autoApprove() { return b("auto_approve", true); }
    public static int maxSteps() { return i("max_steps", 25); }

    // network knobs (diagnostics for slow connections)
    public static boolean ipv4First() { return b("ipv4_first", true); }
    public static boolean http1() { return b("http1", false); }

    // GitHub
    public static String ghToken() {
        String enc = s("gh_token_enc", "");
        if (enc.isEmpty()) return "";
        String d = SecureStore.decrypt(enc);
        return d == null ? "" : d;
    }
    public static void setGhToken(String t) {
        putS("gh_token_enc", t == null || t.trim().isEmpty() ? "" : SecureStore.encrypt(t.trim()));
    }
    public static String ghOwner() { return s("gh_owner", ""); }

    // per-provider token limit (0 = unlimited)
    public static long tokenLimit(long providerId) { return l("limit_" + providerId, 0); }
    public static void setTokenLimit(long providerId, long v) { putL("limit_" + providerId, v); }

    /** Personalization text appended to the system prompt. */
    public static String profileBlock() {
        if (!b("p_use", true)) return "";
        StringBuilder sb = new StringBuilder();
        add(sb, "Name", s("p_name", ""));
        add(sb, "About the user", s("p_about", ""));
        add(sb, "Skills and stack", s("p_skills", ""));
        add(sb, "Preferred reply language", s("p_lang", ""));
        String style = s("p_style", "balanced");
        if ("concise".equals(style)) sb.append("Reply style: concise and direct.\n");
        else if ("detailed".equals(style)) sb.append("Reply style: detailed, explain reasoning.\n");
        add(sb, "Always follow these rules", s("p_rules", ""));
        return sb.length() == 0 ? "" : "USER PROFILE (use it to personalize replies):\n" + sb;
    }

    private static void add(StringBuilder sb, String label, String v) {
        if (v != null && !v.trim().isEmpty()) sb.append(label).append(": ").append(v.trim()).append('\n');
    }
}
