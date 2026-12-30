package com.everythingmoe.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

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

    static void setSpeakReplies(Context context, boolean value) {
        prefs(context).edit().putBoolean("speakReplies", value).apply();
    }

    /** True when the endpoint can be called: a key is set, or the endpoint is a local server. */
    static boolean configured(Context context) {
        String endpoint = endpoint(context).toLowerCase(Locale.US);
        if (endpoint.length() == 0) {
            return false;
        }
        if (apiKey(context).length() > 0) {
            return true;
        }
        return !endpoint.contains("openai.com") && !endpoint.contains("openrouter.ai");
    }

    static String systemPrompt(Context context) {
        String base = "You are the assistant inside the EverythingMoe Android app. "
                + "Keep answers short and plain: two sentences or fewer unless the user asks for more. ";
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
}
