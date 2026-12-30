package com.everythingmoe.app;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * AI providers and their keys, like the Ultron "AI and keys" page: free providers take
 * turns when one fails, a paid provider answers first only while it is switched on.
 * Keys are sealed with the phone keystore. Everything stays in the same prefs file.
 */
final class AiKeys {

    static final String OPENROUTER = "openrouter";
    static final String NVIDIA = "nvidia";
    static final String GOOGLE = "google";
    static final String CLAUDE = "claude";
    static final String OPENAI = "openai";
    static final String CUSTOM = "custom";

    static final String[] FREE = {OPENROUTER, NVIDIA, GOOGLE};
    static final String[] PAID = {CLAUDE, OPENAI};
    static final String[] ALL = {OPENROUTER, NVIDIA, GOOGLE, CLAUDE, OPENAI};

    static final String GEMMA = "gemma";
    static final String PC = "pc";

    private static final String PREFS = "ai_assistant";

    private AiKeys() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String endpoint(Context context, String id) {
        if (OPENROUTER.equals(id)) {
            return "https://openrouter.ai/api/v1";
        }
        if (NVIDIA.equals(id)) {
            return "https://integrate.api.nvidia.com/v1";
        }
        if (GOOGLE.equals(id)) {
            return "https://generativelanguage.googleapis.com/v1beta/openai";
        }
        if (CLAUDE.equals(id)) {
            return "https://api.anthropic.com/v1";
        }
        if (OPENAI.equals(id)) {
            return "https://api.openai.com/v1";
        }
        if (CUSTOM.equals(id)) {
            return prefs(context).getString("custom_endpoint", "").trim();
        }
        if (PC.equals(id)) {
            return pcHost(context);
        }
        if (GEMMA.equals(id)) {
            return gemmaEndpoint(context);
        }
        return "";
    }

    static String defaultModel(String id) {
        if (OPENROUTER.equals(id)) {
            return "meta-llama/llama-3.3-70b-instruct:free";
        }
        if (NVIDIA.equals(id)) {
            return "meta/llama-3.3-70b-instruct";
        }
        if (GOOGLE.equals(id)) {
            return "gemini-2.0-flash";
        }
        if (CLAUDE.equals(id)) {
            return "claude-3-5-haiku-latest";
        }
        if (OPENAI.equals(id)) {
            return "gpt-4o-mini";
        }
        if (CUSTOM.equals(id)) {
            return "default";
        }
        if (PC.equals(id)) {
            return "ultron";
        }
        return "";
    }

    static String model(Context context, String id) {
        if (GEMMA.equals(id)) {
            return gemmaModel(context);
        }
        String value = prefs(context).getString("model_" + id, "");
        return value == null || value.trim().length() == 0 ? defaultModel(id) : value.trim();
    }

    static void setModel(Context context, String id, String value) {
        String clean = value == null ? "" : value.trim();
        if (clean.length() == 0) {
            prefs(context).edit().remove("model_" + id).apply();
        } else {
            prefs(context).edit().putString("model_" + id, clean).apply();
        }
    }

    static String key(Context context, String id) {
        SharedPreferences p = prefs(context);
        String sealed = p.getString("key_" + id, "");
        if (sealed != null && sealed.length() > 0) {
            try {
                return SecretBox.open(sealed);
            } catch (Exception e) {
                return "";
            }
        }
        if (OPENAI.equals(id)) {
            // Key saved by the first AI manager version.
            String legacy = p.getString("apiKeySealed", "");
            if (legacy != null && legacy.length() > 0) {
                try {
                    return SecretBox.open(legacy);
                } catch (Exception e) {
                    return "";
                }
            }
        }
        return "";
    }

    static void setKey(Context context, String id, String value) {
        String clean = value == null ? "" : value.trim();
        SharedPreferences.Editor edit = prefs(context).edit();
        edit.remove("key_" + id);
        if (clean.length() > 0) {
            try {
                edit.putString("key_" + id, SecretBox.seal(clean));
            } catch (Exception e) {
                // Keystore not ready: leave the key unset rather than storing it open.
            }
        }
        edit.apply();
    }

    /** The code typed for a linked PC works as the key of that endpoint. */
    static String code(Context context, String id) {
        if (PC.equals(id)) {
            return prefs(context).getString("pc_code", "").trim();
        }
        return key(context, id);
    }

    static boolean paid(String id) {
        return CLAUDE.equals(id) || OPENAI.equals(id);
    }

    static boolean enabled(Context context, String id) {
        return prefs(context).getBoolean("on_" + id, false);
    }

    static void setEnabled(Context context, String id, boolean value) {
        prefs(context).edit().putBoolean("on_" + id, value).apply();
    }

    static boolean configured(Context context, String id) {
        if (CUSTOM.equals(id)) {
            return endpoint(context, id).length() > 0;
        }
        if (PC.equals(id)) {
            return pcLinked(context) && pcHost(context).length() > 0;
        }
        if (GEMMA.equals(id)) {
            return gemmaReady(context) && gemmaModelReady(context);
        }
        return key(context, id).length() > 0;
    }

    static boolean anyConfigured(Context context) {
        if (AiKeys.configured(context, CUSTOM)) {
            return true;
        }
        if (AiKeys.configured(context, PC) || AiKeys.configured(context, GEMMA)) {
            return true;
        }
        for (String id : ALL) {
            if (configured(context, id)) {
                return true;
            }
        }
        return false;
    }

    /** Short status for the "AI and keys" row: "Add a free key", "OpenRouter" or "2 keys". */
    static String summary(Context context) {
        int count = 0;
        String first = "";
        for (String id : ALL) {
            if (configured(context, id)) {
                count++;
                if (first.length() == 0) {
                    first = name(context, id);
                }
            }
        }
        if (configured(context, CUSTOM)) {
            count++;
            if (first.length() == 0) {
                first = context.getString(R.string.ul_another_ai);
            }
        }
        if (configured(context, PC)) {
            count++;
            if (first.length() == 0) {
                first = context.getString(R.string.ul_your_pc);
            }
        }
        if (configured(context, GEMMA)) {
            count++;
            if (first.length() == 0) {
                first = context.getString(R.string.ul_gemma);
            }
        }
        if (count == 0) {
            return context.getString(R.string.ul_add_free_key);
        }
        if (count == 1) {
            return first;
        }
        return context.getString(R.string.ul_keys_count, count);
    }

    static String name(Context context, String id) {
        if (OPENROUTER.equals(id)) {
            return context.getString(R.string.ul_provider_openrouter);
        }
        if (NVIDIA.equals(id)) {
            return context.getString(R.string.ul_provider_nvidia);
        }
        if (GOOGLE.equals(id)) {
            return context.getString(R.string.ul_provider_google);
        }
        if (CLAUDE.equals(id)) {
            return context.getString(R.string.ul_provider_claude);
        }
        if (OPENAI.equals(id)) {
            return context.getString(R.string.ul_provider_openai);
        }
        if (CUSTOM.equals(id)) {
            String custom = prefs(context).getString("custom_name", "").trim();
            return custom.length() == 0 ? context.getString(R.string.ul_another_ai) : custom;
        }
        if (GEMMA.equals(id)) {
            return context.getString(R.string.ul_gemma);
        }
        return context.getString(R.string.ul_your_pc);
    }

    // ---------------------------------------------------------------- custom AI

    static String customName(Context context) {
        return prefs(context).getString("custom_name", "").trim();
    }

    static void setCustom(Context context, String name, String address, String model, String key) {
        SharedPreferences.Editor edit = prefs(context).edit();
        String cleanName = name == null ? "" : name.trim();
        edit.putString("custom_name", cleanName.length() > 120 ? cleanName.substring(0, 120) : cleanName);
        String cleanAddress = address == null ? "" : address.trim();
        edit.putString("custom_endpoint", cleanAddress);
        String cleanModel = model == null ? "" : model.trim();
        if (cleanModel.length() == 0) {
            edit.remove("model_custom");
        } else {
            edit.putString("model_custom", cleanModel);
        }
        edit.apply();
        if (key != null) {
            setKey(context, CUSTOM, key);
        }
    }

    // ---------------------------------------------------------------- Your PC

    static boolean pcLinked(Context context) {
        return prefs(context).getBoolean("pc_linked", false);
    }

    static String pcHost(Context context) {
        return prefs(context).getString("pc_host", "").trim();
    }

    static String pcCode(Context context) {
        return prefs(context).getString("pc_code", "").trim();
    }

    static void linkPc(Context context, String host, String code) {
        String cleanHost = host == null ? "" : host.trim();
        String cleanCode = code == null ? "" : code.trim();
        prefs(context).edit()
                .putBoolean("pc_linked", cleanHost.length() > 0)
                .putString("pc_host", cleanHost)
                .putString("pc_code", cleanCode)
                .apply();
    }

    // ---------------------------------------------------------------- Gemma on this phone

    static String gemmaPath(Context context) {
        return prefs(context).getString("gemma_path", "").trim();
    }

    static String gemmaName(Context context) {
        return prefs(context).getString("gemma_name", "").trim();
    }

    static long gemmaSize(Context context) {
        return prefs(context).getLong("gemma_size", 0L);
    }

    static boolean gemmaModelReady(Context context) {
        String path = gemmaPath(context);
        return path.length() > 0 && new java.io.File(path).length() > 0;
    }

    static void setGemmaModel(Context context, String path, String name, long size) {
        prefs(context).edit()
                .putString("gemma_path", path == null ? "" : path)
                .putString("gemma_name", name == null ? "" : name)
                .putLong("gemma_size", size)
                .putBoolean("gemma_ready", false)
                .apply();
    }

    static void clearGemmaModel(Context context) {
        prefs(context).edit()
                .remove("gemma_path").remove("gemma_name").remove("gemma_size")
                .putBoolean("gemma_ready", false)
                .apply();
    }

    static String gemmaEndpoint(Context context) {
        String value = prefs(context).getString("gemma_endpoint", "");
        return value == null || value.trim().length() == 0 ? Gemma.DEFAULT_ENDPOINT : value.trim();
    }

    static void setGemmaEndpoint(Context context, String value) {
        String clean = value == null ? "" : value.trim();
        prefs(context).edit()
                .putString("gemma_endpoint", clean.length() == 0 ? Gemma.DEFAULT_ENDPOINT : clean)
                .apply();
    }

    static String gemmaModel(Context context) {
        return gemmaModelName(context);
    }

    static String gemmaModelName(Context context) {
        String value = prefs(context).getString("gemma_model", "");
        return value == null || value.trim().length() == 0 ? "gemma" : value.trim();
    }

    static void setGemmaModelName(Context context, String value) {
        String clean = value == null ? "" : value.trim();
        prefs(context).edit().putString("gemma_model", clean.length() == 0 ? "gemma" : clean).apply();
    }

    static boolean gemmaReady(Context context) {
        return prefs(context).getBoolean("gemma_ready", false);
    }

    static void setGemmaReady(Context context, boolean value) {
        prefs(context).edit().putBoolean("gemma_ready", value).apply();
    }

    static void unlinkPc(Context context) {
        prefs(context).edit()
                .putBoolean("pc_linked", false)
                .remove("pc_host")
                .remove("pc_code")
                .apply();
    }
}
