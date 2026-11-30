package com.modora.jxs.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.modora.jxs.ModoraApp;
import com.modora.jxs.data.ProviderEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Calls the provider's /models endpoint and tags free models. */
public final class ModelFetcher {
    private ModelFetcher() {}

    public static final class Item {
        public String id;
        public boolean free;
    }

    public interface Cb {
        void ok(List<Item> items);
        void fail(String message);
    }

    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .build();

    public static void fetch(final String type, final String baseUrl, final String key, final Cb cb) {
        ModoraApp.IO.execute(() -> {
            try {
                String base = baseUrl.trim();
                while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
                Request.Builder rb = new Request.Builder();
                String url;
                if (ProviderEntity.T_ANTHROPIC.equals(type)) {
                    url = (base.endsWith("/v1") ? base + "/models" : base + "/v1/models") + "?limit=1000";
                    rb.header("x-api-key", key == null ? "" : key).header("anthropic-version", "2023-06-01");
                } else {
                    url = base + "/models";
                    if (key != null && !key.isEmpty()) rb.header("Authorization", "Bearer " + key);
                }
                try (Response r = CLIENT.newCall(rb.url(url).build()).execute()) {
                    String body = r.body() != null ? r.body().string() : "";
                    if (!r.isSuccessful()) {
                        final String m = "HTTP " + r.code() + ": " + ChatEngine.extractError(body);
                        ModoraApp.MAIN.post(() -> cb.fail(m));
                        return;
                    }
                    final List<Item> items = parse(body);
                    ModoraApp.MAIN.post(() -> cb.ok(items));
                }
            } catch (Exception e) {
                final String m = e.getMessage() == null ? "Network error" : e.getMessage();
                ModoraApp.MAIN.post(() -> cb.fail(m));
            }
        });
    }

    static List<Item> parse(String body) {
        List<Item> out = new ArrayList<>();
        JsonElement root = JsonParser.parseString(body);
        JsonArray arr = null;
        if (root.isJsonObject()) {
            JsonObject o = root.getAsJsonObject();
            if (o.has("data") && o.get("data").isJsonArray()) arr = o.getAsJsonArray("data");
            else if (o.has("models") && o.get("models").isJsonArray()) arr = o.getAsJsonArray("models");
        } else if (root.isJsonArray()) {
            arr = root.getAsJsonArray();
        }
        if (arr == null) return out;
        for (JsonElement e : arr) {
            String id = null;
            boolean free = false;
            if (e.isJsonPrimitive()) {
                id = e.getAsString();
            } else if (e.isJsonObject()) {
                JsonObject m = e.getAsJsonObject();
                if (m.has("id") && m.get("id").isJsonPrimitive()) id = m.get("id").getAsString();
                else if (m.has("name") && m.get("name").isJsonPrimitive()) id = m.get("name").getAsString();
                if (m.has("pricing") && m.get("pricing").isJsonObject()) {
                    JsonObject pr = m.getAsJsonObject("pricing");
                    free = isZero(pr.get("prompt")) && isZero(pr.get("completion"));
                }
            }
            if (id == null || id.isEmpty()) continue;
            if (id.startsWith("models/")) id = id.substring(7);
            if (id.endsWith(":free")) free = true;
            Item it = new Item();
            it.id = id;
            it.free = free;
            out.add(it);
        }
        return out;
    }

    private static boolean isZero(JsonElement e) {
        if (e == null || e.isJsonNull()) return false;
        try { return Double.parseDouble(e.getAsString()) == 0.0; } catch (Exception ex) { return false; }
    }
}
