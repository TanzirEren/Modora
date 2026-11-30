package com.modora.jxs.util;

import android.content.Context;
import android.content.SharedPreferences;

import com.modora.jxs.ModoraApp;

public final class Prefs {
    private Prefs() {}

    private static SharedPreferences sp() {
        return ModoraApp.instance.getSharedPreferences("modora", Context.MODE_PRIVATE);
    }

    public static String systemPrompt() { return sp().getString("sys", ""); }
    public static void setSystemPrompt(String s) { sp().edit().putString("sys", s).apply(); }

    /** Small by default; changeable from Settings. */
    public static int textSp() { return sp().getInt("text_sp", 14); }
    public static void setTextSp(int v) { sp().edit().putInt("text_sp", v).apply(); }

    public static long selProvider() { return sp().getLong("sel_p", 0); }
    public static String selModel() { return sp().getString("sel_m", ""); }
    public static void setSelection(long providerId, String modelId) {
        sp().edit().putLong("sel_p", providerId).putString("sel_m", modelId).apply();
    }
}
