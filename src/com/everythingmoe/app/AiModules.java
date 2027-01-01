package com.everythingmoe.app;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Per-segment module settings for the AI assistant: which model handles chat (LLM),
 * listen (STT), speak (TTS) and look (vision). Each segment is Automatic, an API
 * provider, or an on-phone Cactus model (or the phone/LFM3 voice for TTS).
 */
final class AiModules {

    static final String LLM = "llm";
    static final String STT = "stt";
    static final String TTS = "tts";
    static final String VISION = "vision";
    static final String[] SEGMENTS = {LLM, STT, TTS, VISION};

    static final String AUTO = "auto";
    static final String PHONE = "phone";
    static final String MODEL = "model";
    private static final String OFFLINE = "offline:";
    private static final String API = "api:";

    private AiModules() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("ai_assistant", Context.MODE_PRIVATE);
    }

    static String choice(Context context, String segment) {
        String value = prefs(context).getString("module_" + segment, AUTO);
        return value == null || value.length() == 0 ? AUTO : value;
    }

    static void setChoice(Context context, String segment, String value) {
        prefs(context).edit().putString("module_" + segment, value == null ? AUTO : value).apply();
    }

    static String segmentName(Context context, String segment) {
        if (LLM.equals(segment)) {
            return context.getString(R.string.ul_module_llm);
        }
        if (STT.equals(segment)) {
            return context.getString(R.string.ul_module_stt);
        }
        if (TTS.equals(segment)) {
            return context.getString(R.string.ul_module_tts);
        }
        return context.getString(R.string.ul_module_vision);
    }

    static String offlineId(String value) {
        return value != null && value.startsWith(OFFLINE) ? value.substring(OFFLINE.length()) : "";
    }

    static String providerId(String value) {
        return value != null && value.startsWith(API) ? value.substring(API.length()) : "";
    }

    static String offlineModel(Context context, String segment, String modelId) {
        String id = offlineId(choice(context, segment));
        return modelId.equals(id) ? id : "";
    }

    static String apiProvider(Context context, String segment) {
        return providerId(choice(context, segment));
    }

    /** Human text for a stored module value. */
    static String describe(Context context, String value) {
        if (value == null || AUTO.equals(value)) {
            return context.getString(R.string.ul_module_auto);
        }
        if (PHONE.equals(value)) {
            return context.getString(R.string.ul_tts_phone);
        }
        if (MODEL.equals(value)) {
            return context.getString(R.string.ul_tts_model);
        }
        String offline = offlineId(value);
        if (offline.length() > 0) {
            String title = Cactus.title(context, offline);
            return context.getString(R.string.ul_module_offline_fmt, title);
        }
        String provider = providerId(value);
        if (provider.length() > 0) {
            return context.getString(R.string.ul_module_api_fmt, AiKeys.name(context, provider));
        }
        return context.getString(R.string.ul_module_auto);
    }

    static String summary(Context context, String segment) {
        String value = choice(context, segment);
        String text = describe(context, value);
        String offline = offlineId(value);
        if (offline.length() > 0 && !Cactus.ready(context, offline)) {
            text = text + " · " + context.getString(R.string.ul_cactus_missing);
        }
        return text;
    }

    /** Short overview for the Modules row in the AI menu. */
    static String overview(Context context) {
        StringBuilder changed = new StringBuilder();
        for (String segment : SEGMENTS) {
            if (!AUTO.equals(choice(context, segment))) {
                if (changed.length() > 0) {
                    changed.append(" · ");
                }
                changed.append(segmentName(context, segment)).append(": ").append(describe(context, choice(context, segment)));
            }
        }
        return changed.length() == 0 ? context.getString(R.string.ul_module_auto) : changed.toString();
    }

    /** Module values offered for one segment, in picker order. */
    static String[] options(String segment) {
        String[] providers = AiKeys.ALL;
        if (TTS.equals(segment)) {
            String[] list = new String[3 + providers.length];
            list[0] = AUTO;
            list[1] = PHONE;
            list[2] = MODEL;
            int at = 3;
            for (String provider : providers) {
                list[at++] = API + provider;
            }
            return list;
        }
        String offline;
        if (LLM.equals(segment)) {
            offline = Cactus.NEEDLE3;
        } else if (STT.equals(segment)) {
            offline = Cactus.WHISTLE;
        } else {
            offline = Cactus.MIRAGE;
        }
        String[] list = new String[2 + providers.length];
        list[0] = AUTO;
        int at = 1;
        for (String provider : providers) {
            list[at++] = API + provider;
        }
        list[at] = OFFLINE + offline;
        return list;
    }

    static int indexOf(String segment, String value) {
        String[] options = options(segment);
        for (int i = 0; i < options.length; i++) {
            if (options[i].equals(value)) {
                return i;
            }
        }
        return 0;
    }
}
