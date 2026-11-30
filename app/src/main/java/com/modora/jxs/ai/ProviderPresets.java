package com.modora.jxs.ai;

import com.modora.jxs.data.ProviderEntity;

import java.util.Arrays;
import java.util.List;

/**
 * Starting points only. Every URL stays editable in the app, because providers change
 * endpoints and free tiers from time to time.
 */
public final class ProviderPresets {
    private ProviderPresets() {}

    public static final class Preset {
        public final String name, baseUrl, type;
        public final boolean freeTier;
        Preset(String name, String baseUrl, String type, boolean freeTier) {
            this.name = name; this.baseUrl = baseUrl; this.type = type; this.freeTier = freeTier;
        }
    }

    private static Preset o(String n, String u, boolean f) { return new Preset(n, u, ProviderEntity.T_OPENAI, f); }

    public static final List<Preset> ALL = Arrays.asList(
            o("OpenAI", "https://api.openai.com/v1", false),
            new Preset("Anthropic", "https://api.anthropic.com", ProviderEntity.T_ANTHROPIC, false),
            o("Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", true),
            o("OpenRouter", "https://openrouter.ai/api/v1", true),
            o("Groq", "https://api.groq.com/openai/v1", true),
            o("DeepSeek", "https://api.deepseek.com/v1", false),
            o("Mistral AI", "https://api.mistral.ai/v1", true),
            o("xAI (Grok)", "https://api.x.ai/v1", false),
            o("Together AI", "https://api.together.xyz/v1", false),
            o("Fireworks AI", "https://api.fireworks.ai/inference/v1", false),
            o("Perplexity", "https://api.perplexity.ai", false),
            o("Cerebras", "https://api.cerebras.ai/v1", true),
            o("SambaNova", "https://api.sambanova.ai/v1", true),
            o("NVIDIA NIM", "https://integrate.api.nvidia.com/v1", true),
            o("Hugging Face Router", "https://router.huggingface.co/v1", true),
            o("GitHub Models", "https://models.github.ai/inference", true),
            o("Cohere (compat)", "https://api.cohere.ai/compatibility/v1", true),
            o("DeepInfra", "https://api.deepinfra.com/v1/openai", false),
            o("Hyperbolic", "https://api.hyperbolic.xyz/v1", false),
            o("Novita AI", "https://api.novita.ai/v3/openai", false),
            o("SiliconFlow", "https://api.siliconflow.cn/v1", true),
            o("Moonshot (Kimi)", "https://api.moonshot.ai/v1", false),
            o("Zhipu (GLM)", "https://open.bigmodel.cn/api/paas/v4", true),
            o("Alibaba Qwen (DashScope)", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1", true),
            o("Cloudflare Workers AI", "https://api.cloudflare.com/client/v4/accounts/ACCOUNT_ID/ai/v1", true),
            o("Vercel AI Gateway", "https://ai-gateway.vercel.sh/v1", false),
            o("Nebius AI Studio", "https://api.studio.nebius.com/v1", false),
            o("Scaleway", "https://api.scaleway.ai/v1", false),
            o("Chutes", "https://llm.chutes.ai/v1", false),
            o("kluster.ai", "https://api.kluster.ai/v1", false),
            o("Venice", "https://api.venice.ai/api/v1", false),
            o("Ollama (local)", "http://localhost:11434/v1", true),
            o("LM Studio (local)", "http://localhost:1234/v1", true),
            o("Jan (local)", "http://localhost:1337/v1", true)
    );
}
