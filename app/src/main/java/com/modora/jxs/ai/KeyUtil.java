package com.modora.jxs.ai;

import com.google.gson.Gson;
import com.modora.jxs.data.ProviderEntity;
import com.modora.jxs.util.SecureStore;

import java.util.ArrayList;
import java.util.List;

public final class KeyUtil {
    private KeyUtil() {}

    private static final Gson G = new Gson();

    public static List<String> keys(ProviderEntity p) {
        List<String> out = new ArrayList<>();
        if (p == null || p.keysEnc == null || p.keysEnc.isEmpty()) return out;
        String json = SecureStore.decrypt(p.keysEnc);
        if (json == null) return out;
        try {
            String[] arr = G.fromJson(json, String[].class);
            if (arr != null) for (String s : arr) if (s != null && !s.trim().isEmpty()) out.add(s.trim());
        } catch (Exception ignored) {}
        return out;
    }

    public static String encode(List<String> keys) {
        return keys.isEmpty() ? "" : SecureStore.encrypt(G.toJson(keys));
    }
}
