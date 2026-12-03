package com.modora.jxs.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.modora.jxs.ModoraApp;
import com.modora.jxs.data.ProviderEntity;
import com.modora.jxs.util.Net;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.sse.EventSource;
import okhttp3.sse.EventSourceListener;
import okhttp3.sse.EventSources;

/**
 * Streams a chat completion token-by-token (SSE).
 * Supports OpenAI-compatible endpoints and Anthropic's native Messages API,
 * with automatic API-key rotation when a key hits its limit.
 */
public final class ChatEngine {
    private ChatEngine() {}

    public interface Callback {
        void onToken(String text);
        /** Reasoning / "thinking" text some models stream before the answer. */
        void onReasoning(String text);
        void onDone(int tokensIn, int tokensOut, String timing, long firstTokenMs);
        void onError(String message);
    }

    public static final class Handle {
        volatile boolean cancelled;
        volatile EventSource source;

        public void cancel() {
            cancelled = true;
            EventSource s = source;
            if (s != null) s.cancel();
        }
    }

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final Map<Long, Integer> KEY_POS = new ConcurrentHashMap<>();

    public static Handle stream(ProviderEntity p, String model, String system,
                                List<ChatMsg> history, Callback cb) {
        Handle h = new Handle();
        List<String> keys = KeyUtil.keys(p);
        if (keys.isEmpty()) keys.add(""); // local servers need no key
        Integer pos = KEY_POS.get(p.id);
        int start = pos == null ? 0 : pos % keys.size();
        attempt(h, p, model, system, history, keys, start, 0, cb);
        return h;
    }

    private static void post(Runnable r) { ModoraApp.MAIN.post(r); }

    private static void attempt(final Handle h, final ProviderEntity p, final String model,
                                final String system, final List<ChatMsg> history,
                                final List<String> keys, final int start, final int n,
                                final Callback cb) {
        ModoraApp.IO.execute(() -> {
            if (h.cancelled) return;
            final boolean anthropic = ProviderEntity.T_ANTHROPIC.equals(p.type);
            final String key = keys.get((start + n) % keys.size());
            final Net.Timing timing = new Net.Timing();
            Request r0 = null;
            String body0 = "";
            try {
                String base = p.baseUrl.trim();
                while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
                JsonObject body = anthropic
                        ? anthropicBody(model, system, history)
                        : openAiBody(p, model, system, history);
                body0 = body.toString();
                String url;
                Request.Builder rb = new Request.Builder().tag(Net.Timing.class, timing);
                if (anthropic) {
                    url = base.endsWith("/v1") ? base + "/messages" : base + "/v1/messages";
                    rb.header("x-api-key", key).header("anthropic-version", "2023-06-01");
                } else {
                    url = base + "/chat/completions";
                    if (!key.isEmpty()) rb.header("Authorization", "Bearer " + key);
                    if (base.contains("openrouter.ai")) rb.header("X-Title", "Modora");
                }
                r0 = rb.url(url).post(RequestBody.create(body0, JSON)).build();
            } catch (Exception e) {
                final String m = "Request error: " + e.getMessage();
                post(() -> cb.onError(m));
                return;
            }
            final Request req = r0;
            final int estIn = body0.length() / 4;
            final OkHttpClient client = Net.client(15, 300);

            EventSourceListener listener = new EventSourceListener() {
                boolean got = false, finished = false;
                int tin = 0, tout = 0, chars = 0;

                @Override
                public void onEvent(EventSource es, String id, String type, String data) {
                    if (h.cancelled || finished) return;
                    if (data == null || "[DONE]".equals(data.trim())) return;
                    String text = null, reasoning = null;
                    try {
                        JsonObject o = JsonParser.parseString(data).getAsJsonObject();
                        if (anthropic) {
                            String t = o.has("type") ? o.get("type").getAsString() : "";
                            if ("message_start".equals(t) && o.has("message")) {
                                JsonObject msg = o.getAsJsonObject("message");
                                JsonObject u = msg.has("usage") ? msg.getAsJsonObject("usage") : null;
                                if (u != null && u.has("input_tokens")) tin = u.get("input_tokens").getAsInt();
                            } else if ("content_block_delta".equals(t) && o.has("delta")) {
                                JsonObject d = o.getAsJsonObject("delta");
                                if (d.has("text")) text = d.get("text").getAsString();
                                else if (d.has("thinking")) reasoning = d.get("thinking").getAsString();
                            } else if ("message_delta".equals(t) && o.has("usage")) {
                                JsonObject u = o.getAsJsonObject("usage");
                                if (u.has("output_tokens")) tout = u.get("output_tokens").getAsInt();
                            } else if ("error".equals(t)) {
                                finished = true;
                                final String m = extractError(data);
                                post(() -> cb.onError(m));
                                return;
                            }
                        } else {
                            if (o.has("usage") && o.get("usage").isJsonObject()) {
                                JsonObject u = o.getAsJsonObject("usage");
                                if (u.has("prompt_tokens") && !u.get("prompt_tokens").isJsonNull())
                                    tin = u.get("prompt_tokens").getAsInt();
                                if (u.has("completion_tokens") && !u.get("completion_tokens").isJsonNull())
                                    tout = u.get("completion_tokens").getAsInt();
                            }
                            if (o.has("choices") && o.get("choices").isJsonArray()) {
                                JsonArray ch = o.getAsJsonArray("choices");
                                if (ch.size() > 0 && ch.get(0).isJsonObject()) {
                                    JsonObject c0 = ch.get(0).getAsJsonObject();
                                    if (c0.has("delta") && c0.get("delta").isJsonObject()) {
                                        JsonObject d = c0.getAsJsonObject("delta");
                                        if (d.has("content") && !d.get("content").isJsonNull())
                                            text = d.get("content").getAsString();
                                        if (d.has("reasoning_content") && !d.get("reasoning_content").isJsonNull())
                                            reasoning = d.get("reasoning_content").getAsString();
                                        else if (d.has("reasoning") && d.get("reasoning").isJsonPrimitive())
                                            reasoning = d.get("reasoning").getAsString();
                                    }
                                }
                            }
                        }
                    } catch (Exception ignored) {
                        return;
                    }
                    if (reasoning != null && !reasoning.isEmpty()) {
                        timing.markFirst();
                        final String r = reasoning;
                        post(() -> { if (!h.cancelled) cb.onReasoning(r); });
                    }
                    if (text != null && !text.isEmpty()) {
                        got = true;
                        timing.markFirst();
                        chars += text.length();
                        final String t = text;
                        post(() -> { if (!h.cancelled) cb.onToken(t); });
                    }
                }

                private void finish() {
                    if (finished) return;
                    finished = true;
                    if (h.cancelled) return;
                    final int a = tin > 0 ? tin : estIn;
                    final int b = tout > 0 ? tout : chars / 4;
                    final long first = timing.firstMs();
                    final String ts = timing.summary() + (first >= 0 ? " | first token " + secs(first) : "")
                            + " | total " + secs(timing.totalMs());
                    post(() -> cb.onDone(a, b, ts, first));
                }

                @Override
                public void onClosed(EventSource es) { finish(); }

                @Override
                public void onFailure(EventSource es, Throwable t, Response resp) {
                    if (h.cancelled || finished) return;
                    int code = resp != null ? resp.code() : 0;
                    String bodyText = "";
                    try {
                        if (resp != null && resp.body() != null) bodyText = resp.body().string();
                    } catch (Exception ignored) {}
                    if (got && code == 200) { finish(); return; }
                    boolean limitHit = code == 401 || code == 402 || code == 403 || code == 429;
                    if (!got && limitHit && n + 1 < keys.size()) {
                        finished = true;
                        KEY_POS.put(p.id, (start + n + 1) % keys.size());
                        attempt(h, p, model, system, history, keys, start, n + 1, cb);
                        return;
                    }
                    finished = true;
                    final String m = code != 0
                            ? "HTTP " + code + ": " + extractError(bodyText)
                            : (t != null ? Net.explain(t) : "Network error");
                    post(() -> cb.onError(m));
                }
            };
            h.source = EventSources.createFactory(client).newEventSource(req, listener);
        });
    }

    static String secs(long ms) {
        return ms < 1000 ? ms + "ms" : String.format("%.1fs", ms / 1000.0);
    }

    // ------------------------------------------------------------------ bodies

    private static JsonObject openAiBody(ProviderEntity p, String model, String system,
                                         List<ChatMsg> history) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("stream", true);
        String base = p.baseUrl == null ? "" : p.baseUrl;
        if (base.contains("api.openai.com") || base.contains("openrouter.ai")) {
            JsonObject so = new JsonObject();
            so.addProperty("include_usage", true);
            body.add("stream_options", so);
        }
        JsonArray msgs = new JsonArray();
        if (system != null && !system.trim().isEmpty()) msgs.add(msg("system", system));
        for (ChatMsg m : history) {
            if (m.atts.isEmpty()) {
                msgs.add(msg(m.role, m.content));
                continue;
            }
            JsonObject o = new JsonObject();
            o.addProperty("role", m.role);
            JsonArray parts = new JsonArray();
            StringBuilder text = new StringBuilder(m.content == null ? "" : m.content);
            for (AttachUtil.Att a : m.atts) {
                if (AttachUtil.isImage(a)) {
                    JsonObject part = new JsonObject();
                    part.addProperty("type", "image_url");
                    JsonObject iu = new JsonObject();
                    iu.addProperty("url", "data:image/jpeg;base64," + AttachUtil.imageBase64(a.path));
                    part.add("image_url", iu);
                    parts.add(part);
                } else {
                    text.append(AttachUtil.fileNote(a));
                }
            }
            JsonObject tp = new JsonObject();
            tp.addProperty("type", "text");
            tp.addProperty("text", text.toString());
            parts.add(tp);
            o.add("content", parts);
            msgs.add(o);
        }
        body.add("messages", msgs);
        return body;
    }

    private static JsonObject anthropicBody(String model, String system,
                                            List<ChatMsg> history) throws Exception {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("max_tokens", 8192);
        body.addProperty("stream", true);
        if (system != null && !system.trim().isEmpty()) body.addProperty("system", system);
        JsonArray msgs = new JsonArray();
        for (ChatMsg m : history) {
            JsonObject o = new JsonObject();
            o.addProperty("role", "assistant".equals(m.role) ? "assistant" : "user");
            JsonArray parts = new JsonArray();
            StringBuilder text = new StringBuilder(m.content == null ? "" : m.content);
            for (AttachUtil.Att a : m.atts) {
                if (AttachUtil.isImage(a)) {
                    JsonObject part = new JsonObject();
                    part.addProperty("type", "image");
                    JsonObject src = new JsonObject();
                    src.addProperty("type", "base64");
                    src.addProperty("media_type", "image/jpeg");
                    src.addProperty("data", AttachUtil.imageBase64(a.path));
                    part.add("source", src);
                    parts.add(part);
                } else {
                    text.append(AttachUtil.fileNote(a));
                }
            }
            JsonObject tp = new JsonObject();
            tp.addProperty("type", "text");
            tp.addProperty("text", text.length() == 0 ? " " : text.toString());
            parts.add(tp);
            o.add("content", parts);
            msgs.add(o);
        }
        body.add("messages", msgs);
        return body;
    }

    private static JsonObject msg(String role, String content) {
        JsonObject o = new JsonObject();
        o.addProperty("role", role);
        o.addProperty("content", content == null ? "" : content);
        return o;
    }

    static String extractError(String body) {
        if (body == null || body.trim().isEmpty()) return "no details";
        try {
            JsonElement e = JsonParser.parseString(body);
            if (e.isJsonObject()) {
                JsonObject o = e.getAsJsonObject();
                if (o.has("error")) {
                    JsonElement er = o.get("error");
                    if (er.isJsonObject() && er.getAsJsonObject().has("message"))
                        return er.getAsJsonObject().get("message").getAsString();
                    if (er.isJsonPrimitive()) return er.getAsString();
                }
                if (o.has("message") && o.get("message").isJsonPrimitive())
                    return o.get("message").getAsString();
            }
        } catch (Exception ignored) {}
        String s = body.trim();
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }
}
