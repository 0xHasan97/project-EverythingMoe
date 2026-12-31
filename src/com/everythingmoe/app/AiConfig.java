package com.everythingmoe.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

import org.json.JSONArray;
import org.json.JSONObject;

/** Settings for the AI assistant: endpoint, model, API key and voice reply. */
final class AiConfig {

    private static final String PREFS = "ai_assistant";
    private static final String KEY_SEALED = "apiKeySealed";
    private static final String KEY_PLAIN = "apiKeyPlain";

    static final String DEFAULT_ENDPOINT = "https://api.openai.com/v1";
    static final String DEFAULT_MODEL = "gpt-4o-mini";

    private AiConfig() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String endpoint(Context context) {
        String value = prefs(context).getString("endpoint", DEFAULT_ENDPOINT);
        return value == null ? "" : value.trim();
    }

    static void setEndpoint(Context context, String value) {
        String clean = value == null ? "" : value.trim();
        prefs(context).edit().putString("endpoint", clean.length() == 0 ? DEFAULT_ENDPOINT : clean).apply();
    }

    static String model(Context context) {
        String value = prefs(context).getString("model", DEFAULT_MODEL);
        return value == null || value.trim().length() == 0 ? DEFAULT_MODEL : value.trim();
    }

    static void setModel(Context context, String value) {
        String clean = value == null ? "" : value.trim();
        prefs(context).edit().putString("model", clean.length() == 0 ? DEFAULT_MODEL : clean).apply();
    }

    static String apiKey(Context context) {
        SharedPreferences p = prefs(context);
        String sealed = p.getString(KEY_SEALED, "");
        if (sealed != null && sealed.length() > 0) {
            try {
                return SecretBox.open(sealed);
            } catch (Exception e) {
                return "";
            }
        }
        String plain = p.getString(KEY_PLAIN, "");
        return plain == null ? "" : plain;
    }

    static void setApiKey(Context context, String value) {
        String clean = value == null ? "" : value.trim();
        SharedPreferences.Editor edit = prefs(context).edit();
        edit.remove(KEY_SEALED).remove(KEY_PLAIN);
        if (clean.length() > 0) {
            try {
                edit.putString(KEY_SEALED, SecretBox.seal(clean));
            } catch (Exception e) {
                edit.putString(KEY_PLAIN, clean);
            }
        }
        edit.apply();
    }

    static boolean speakReplies(Context context) {
        return prefs(context).getBoolean("speakReplies", true);
    }

    /** True when replies are spoken by the on-phone LFM3 Omni server instead of phone TTS. */
    static boolean voiceModel(Context context) {
        return "model".equals(prefs(context).getString("voiceEngine", "phone"));
    }

    static void setVoiceModel(Context context, boolean value) {
        prefs(context).edit().putString("voiceEngine", value ? "model" : "phone").apply();
    }

    static void setSpeakReplies(Context context, boolean value) {
        prefs(context).edit().putBoolean("speakReplies", value).apply();
    }

    /** True when at least one AI provider can be called (key, custom address or linked PC). */
    static boolean configured(Context context) {
        return AiKeys.anyConfigured(context);
    }

    // ---------------------------------------------------------------- Ultron settings

    static final String[] LANGUAGE_TAGS = {"en-IN", "en-US", "en-GB", "bn-BD", "hi-IN"};
    static final int[] COLOR_VALUES = {
            0xFFF0382A, 0xFF2F8BFF, 0xFF3FD8F0, 0xFFF25C7A, 0xFFF5B942, 0xFF3FD98A, 0xFFA978F5
    };

    static String callName(Context context) {
        String value = prefs(context).getString("callName", "sir");
        return value == null || value.trim().length() == 0 ? "sir" : value.trim();
    }

    static void setCallName(Context context, String value) {
        String clean = value == null ? "" : value.trim();
        prefs(context).edit().putString("callName", clean.length() > 40 ? clean.substring(0, 40) : clean).apply();
    }

    static String userName(Context context) {
        return prefs(context).getString("userName", "").trim();
    }

    static void setUserName(Context context, String value) {
        String clean = value == null ? "" : value.trim();
        prefs(context).edit().putString("userName", clean.length() > 60 ? clean.substring(0, 60) : clean).apply();
    }

    static boolean detailed(Context context) {
        return prefs(context).getBoolean("detailed", false);
    }

    static void setDetailed(Context context, boolean value) {
        prefs(context).edit().putBoolean("detailed", value).apply();
    }

    static boolean femaleVoice(Context context) {
        return "female".equals(prefs(context).getString("voiceGender", "male"));
    }

    static void setFemaleVoice(Context context, boolean value) {
        prefs(context).edit().putString("voiceGender", value ? "female" : "male").apply();
    }

    /** Speaking speed as a percent of normal, 50 to 200 (default 105). */
    static int voiceSpeedPercent(Context context) {
        int value = prefs(context).getInt("voiceSpeed", 105);
        return Math.max(50, Math.min(200, value));
    }

    static void setVoiceSpeedPercent(Context context, int value) {
        prefs(context).edit().putInt("voiceSpeed", Math.max(50, Math.min(200, value))).apply();
    }

    static int language(Context context) {
        int value = prefs(context).getInt("language", 0);
        return value < 0 || value >= LANGUAGE_TAGS.length ? 0 : value;
    }

    static void setLanguage(Context context, int value) {
        prefs(context).edit().putInt("language", Math.max(0, Math.min(LANGUAGE_TAGS.length - 1, value))).apply();
    }

    static String languageTag(Context context) {
        return LANGUAGE_TAGS[language(context)];
    }

    static String languageName(Context context) {
        int[] names = {R.string.ul_lang_en_in, R.string.ul_lang_en_us, R.string.ul_lang_en_gb,
                R.string.ul_lang_bn, R.string.ul_lang_hi};
        return context.getString(names[language(context)]);
    }

    static boolean wakeWord(Context context) {
        return prefs(context).getBoolean("wakeWord", false);
    }

    static void setWakeWord(Context context, boolean value) {
        prefs(context).edit().putBoolean("wakeWord", value).apply();
    }

    static int look(Context context) {
        int value = prefs(context).getInt("look", 0);
        return value < 0 || value > 2 ? 0 : value;
    }

    static void setLook(Context context, int value) {
        prefs(context).edit().putInt("look", Math.max(0, Math.min(2, value))).apply();
    }

    static int colour(Context context) {
        int value = prefs(context).getInt("colour", 0);
        return value < 0 || value >= COLOR_VALUES.length ? 0 : value;
    }

    static void setColour(Context context, int value) {
        prefs(context).edit().putInt("colour", Math.max(0, Math.min(COLOR_VALUES.length - 1, value))).apply();
    }

    static int colourValue(Context context) {
        return COLOR_VALUES[colour(context)];
    }

    static String lookName(Context context) {
        int[] names = {R.string.ul_look_neural, R.string.ul_look_web, R.string.ul_look_humanoid};
        return context.getString(names[look(context)]);
    }

    static String colourName(Context context) {
        int[] names = {R.string.ul_colour_red, R.string.ul_colour_blue, R.string.ul_colour_cyan,
                R.string.ul_colour_pink, R.string.ul_colour_amber, R.string.ul_colour_green,
                R.string.ul_colour_purple};
        return context.getString(names[colour(context)]);
    }

    static String languageLabel(Context context) {
        return (femaleVoice(context) ? context.getString(R.string.ul_female) : context.getString(R.string.ul_male))
                + ", " + languageName(context);
    }

    static String replyLabel(Context context) {
        return (detailed(context) ? context.getString(R.string.ul_detailed) : context.getString(R.string.ul_short))
                + " " + context.getString(R.string.ul_replies_word) + ", "
                + context.getString(R.string.ul_calls_you) + " " + callName(context);
    }

    static String lookLabel(Context context) {
        return lookName(context) + ", " + colourName(context);
    }

    static String assistantName(Context context) {
        String value = prefs(context).getString("assistantName", "Ultron");
        return value == null || value.trim().length() == 0 ? "Ultron" : value.trim();
    }

    static void setAssistantName(Context context, String value) {
        String clean = value == null ? "" : value.trim();
        if (clean.length() > 30) {
            clean = clean.substring(0, 30);
        }
        prefs(context).edit().putString("assistantName", clean).apply();
    }

    static String systemPrompt(Context context) {
        String call = callName(context);
        String style = detailed(context)
                ? "Give clear, complete answers when the question needs them. "
                : "Keep answers short and plain: two sentences or fewer unless the user asks for more. ";
        String base = "You are the assistant inside the EverythingMoe Android app. "
                + "Your name is " + assistantName(context) + ". You call the user \"" + call + "\". " + style;
        String maker = userName(context);
        if (maker.length() > 0) {
            base += "If someone asks who made you or whose phone this is, say " + maker + ". ";
        }
        String commands = "To act on the phone, answer with exactly one line that starts with CMD: "
                + "followed by one command. Phone commands: torch on | torch off | volume up | "
                + "volume down | volume <0-100> | mute | battery | timer <n> minutes | "
                + "alarm HH:MM | open <app name> | scan network | wake <mac>. ";
        if (PilotService.connected()) {
            commands += "Accessibility agent commands: tap <x> <y> | swipe <x1> <y1> <x2> <y2> | "
                    + "scroll down | scroll up | type <text> | back | home | recents | "
                    + "wait <seconds>. ";
        }
        return base + commands + "Use CMD only when the user asks to do one of these. "
                + "Do not invent commands.";
    }
    // ---------------------------------------------------------------- orb models

    static final String BUILTIN_SHARINGAN = "sharingan";
    static final String BUILTIN_ANIME = "sharingan_anime";
    static final String KIND_3D = "3d";
    static final String KIND_2D_LIVE = "2dlive";
    static final String KIND_2D_STILL = "2dstill";

    private static JSONObject builtin(Context context, String id, String scene, String defaultName) {
        JSONObject item = new JSONObject();
        try {
            item.put("id", id);
            item.put("name", modelName(context, id, defaultName));
            item.put("kind", "builtin");
            item.put("scene", scene);
            item.put("source", "");
            item.put("builtin", true);
        } catch (Exception e) {
            // JSONObject never rejects these values.
        }
        return item;
    }

    private static JSONArray customModels(Context context) {
        JSONArray result = new JSONArray();
        try {
            String raw = prefs(context).getString("customModels", "[]");
            JSONArray parsed = new JSONArray(raw == null ? "[]" : raw);
            for (int i = 0; i < parsed.length(); i++) {
                JSONObject item = parsed.optJSONObject(i);
                if (item != null) {
                    result.put(item);
                }
            }
        } catch (Exception e) {
            // Corrupt list; start empty.
        }
        return result;
    }

    private static void saveCustomModels(Context context, JSONArray models) {
        prefs(context).edit().putString("customModels", models.toString()).apply();
    }

    private static String modelName(Context context, String id, String fallback) {
        String value = prefs(context).getString("modelName_" + id, fallback);
        if (value == null || value.trim().length() == 0) {
            return fallback;
        }
        return value.trim();
    }

    /** All orb models: the two built-in Sharingan models first, then custom models. */
    static JSONArray allModels(Context context) {
        JSONArray result = new JSONArray();
        result.put(builtin(context, BUILTIN_SHARINGAN, "sharingan",
                context.getString(R.string.ul_model_sharingan)));
        result.put(builtin(context, BUILTIN_ANIME, "anime2d",
                context.getString(R.string.ul_model_anime)));
        JSONArray custom = customModels(context);
        for (int i = 0; i < custom.length(); i++) {
            JSONObject item = custom.optJSONObject(i);
            if (item != null) {
                result.put(item);
            }
        }
        return result;
    }

    static JSONObject modelById(Context context, String id) {
        JSONArray models = allModels(context);
        for (int i = 0; i < models.length(); i++) {
            JSONObject item = models.optJSONObject(i);
            if (item != null && id.equals(item.optString("id"))) {
                return item;
            }
        }
        return null;
    }

    static String selectedModelId(Context context) {
        String id = prefs(context).getString("orbModel", BUILTIN_SHARINGAN);
        if (id == null || modelById(context, id) == null) {
            return BUILTIN_SHARINGAN;
        }
        return id;
    }

    static void selectModel(Context context, String id) {
        if (modelById(context, id) != null) {
            prefs(context).edit().putString("orbModel", id).apply();
        }
    }

    static JSONObject currentModel(Context context) {
        JSONObject item = modelById(context, selectedModelId(context));
        return item != null ? item : builtin(context, BUILTIN_SHARINGAN, "sharingan",
                context.getString(R.string.ul_model_sharingan));
    }

    static String modelName(Context context, String id) {
        JSONObject item = modelById(context, id);
        if (item == null) {
            return "";
        }
        return item.optString("name", "");
    }

    static void renameModel(Context context, String id, String name) {
        String clean = name == null ? "" : name.trim();
        if (clean.length() > 30) {
            clean = clean.substring(0, 30);
        }
        if (clean.length() == 0 || modelById(context, id) == null) {
            return;
        }
        if (BUILTIN_SHARINGAN.equals(id) || BUILTIN_ANIME.equals(id)) {
            prefs(context).edit().putString("modelName_" + id, clean).apply();
            return;
        }
        JSONArray custom = customModels(context);
        try {
            for (int i = 0; i < custom.length(); i++) {
                JSONObject item = custom.optJSONObject(i);
                if (item != null && id.equals(item.optString("id"))) {
                    item.put("name", clean);
                }
            }
        } catch (Exception e) {
            // Skip the bad entry.
        }
        saveCustomModels(context, custom);
    }

    static String addModel(Context context, String name, String kind, String source) {
        String clean = name == null ? "" : name.trim();
        if (clean.length() > 30) {
            clean = clean.substring(0, 30);
        }
        if (clean.length() == 0 || source == null || source.trim().length() == 0) {
            return "";
        }
        String safeKind = KIND_3D.equals(kind) || KIND_2D_LIVE.equals(kind) ? kind : KIND_2D_STILL;
        String id = "c" + System.currentTimeMillis();
        JSONArray custom = customModels(context);
        try {
            JSONObject item = new JSONObject();
            item.put("id", id);
            item.put("name", clean);
            item.put("kind", safeKind);
            item.put("scene", "");
            item.put("source", source.trim());
            item.put("builtin", false);
            custom.put(item);
        } catch (Exception e) {
            return "";
        }
        saveCustomModels(context, custom);
        return id;
    }

    static void removeModel(Context context, String id) {
        if (BUILTIN_SHARINGAN.equals(id) || BUILTIN_ANIME.equals(id)) {
            return;
        }
        JSONArray custom = customModels(context);
        JSONArray kept = new JSONArray();
        for (int i = 0; i < custom.length(); i++) {
            JSONObject item = custom.optJSONObject(i);
            if (item != null && !id.equals(item.optString("id"))) {
                kept.put(item);
            }
        }
        saveCustomModels(context, kept);
        if (id.equals(prefs(context).getString("orbModel", BUILTIN_SHARINGAN))) {
            prefs(context).edit().putString("orbModel", BUILTIN_SHARINGAN).apply();
        }
    }

    static String modelKindLabel(Context context, JSONObject model) {
        if (model == null) {
            return "";
        }
        String kind = model.optString("kind", "builtin");
        if ("builtin".equals(kind)) {
            return "anime2d".equals(model.optString("scene"))
                    ? context.getString(R.string.ul_model_kind_2dlive)
                    : context.getString(R.string.ul_model_kind_3d);
        }
        if (KIND_3D.equals(kind)) {
            return context.getString(R.string.ul_model_kind_3d);
        }
        if (KIND_2D_LIVE.equals(kind)) {
            return context.getString(R.string.ul_model_kind_2dlive);
        }
        return context.getString(R.string.ul_model_kind_2dstill);
    }

    /** Pushes the selected model into an orb view. */
    static void applyModel(Context context, Orb3DView view) {
        if (view == null) {
            return;
        }
        JSONObject item = currentModel(context);
        view.setModel(item.optString("kind", "builtin"), item.optString("scene", "sharingan"),
                colourValue(context), item.optString("source", ""));
    }

    static void applyModelToView(Context context, Orb3DView view, JSONObject item) {
        if (view == null || item == null) {
            return;
        }
        view.setModel(item.optString("kind", "builtin"), item.optString("scene", "sharingan"),
                colourValue(context), item.optString("source", ""));
    }

    /** Listener for model, colour and name changes, so the floating bubble stays in sync. */
    static void watch(Context context, SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs(context).registerOnSharedPreferenceChangeListener(listener);
    }

    static void unwatch(Context context, SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs(context).unregisterOnSharedPreferenceChangeListener(listener);
    }
}
