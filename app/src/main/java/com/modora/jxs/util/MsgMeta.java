package com.modora.jxs.util;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Tiny JSON stored in an assistant message's spare "attachments" column (e.g. timing). */
public final class MsgMeta {
    private MsgMeta() {}

    public static String make(String timing) {
        JsonObject o = new JsonObject();
        o.addProperty("timing", timing);
        return o.toString();
    }

    public static String timing(String json) {
        if (json == null || json.isEmpty()) return "";
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
            return o.has("timing") ? o.get("timing").getAsString() : "";
        } catch (Exception e) {
            return "";
        }
    }
}
