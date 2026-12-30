package com.everythingmoe.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/** The assistant chat: saved history plus the send pipeline (local command, then AI). */
final class AiChat {

    interface Listener {
        /** Called on a worker thread. */
        void onReply(String reply);
    }

    static final class Msg {
        final String role;
        final String content;

        Msg(String role, String content) {
            this.role = role;
            this.content = content == null ? "" : content;
        }
    }

    private static final Object LOCK = new Object();
    private static final int MAX_MESSAGES = 40;

    private AiChat() {
    }

    private static File file(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), "ai_chat.json");
    }

    static List<Msg> history(Context context) {
        synchronized (LOCK) {
            return load(context);
        }
    }

    static void clear(Context context) {
        synchronized (LOCK) {
            File file = file(context);
            if (file.exists()) {
                file.delete();
            }
        }
    }

    private static List<Msg> load(Context context) {
        List<Msg> list = new ArrayList<Msg>();
        File file = file(context);
        if (!file.exists()) {
            return list;
        }
        try {
            FileInputStream in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int got;
            while ((got = in.read(buf)) >= 0) {
                out.write(buf, 0, got);
                if (out.size() > 512 * 1024) {
                    break;
                }
            }
            in.close();
            JSONArray array = new JSONArray(out.toString("UTF-8"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item != null) {
                    list.add(new Msg(item.optString("role", "user"), item.optString("content", "")));
                }
            }
        } catch (Exception e) {
            return list;
        }
        return list;
    }

    private static void save(Context context, List<Msg> list) {
        try {
            JSONArray array = new JSONArray();
            int from = Math.max(0, list.size() - MAX_MESSAGES);
            for (int i = from; i < list.size(); i++) {
                Msg msg = list.get(i);
                array.put(new JSONObject().put("role", msg.role).put("content", msg.content));
            }
            FileOutputStream out = new FileOutputStream(file(context));
            try {
                out.write(array.toString().getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Exception e) {
            // Chat history is a convenience; a failed save never blocks an answer.
        }
    }

    /**
     * Runs one user message on a worker thread. A phone command is answered locally;
     * anything else goes to the configured AI endpoint and the final answer is saved.
     */
    static void send(final Context context, final String rawText, final Listener listener) {
        final String text = rawText == null ? "" : rawText.trim();
        if (text.length() == 0) {
            return;
        }
        final Context app = context.getApplicationContext();
        Bg.io(new Runnable() {
            @Override
            public void run() {
                final String reply;
                synchronized (LOCK) {
                    List<Msg> list = load(app);
                    list.add(new Msg("user", text));
                    String answer;
                    Commands.Command command = Commands.parse(text);
                    if (command.kind == Commands.Kind.HELP) {
                        answer = Commands.help();
                    } else if (command.kind != Commands.Kind.UNKNOWN) {
                        answer = AiActions.run(app, command);
                    } else if (!AiConfig.configured(app)) {
                        answer = app.getString(R.string.ai_not_configured);
                    } else {
                        try {
                            String ai = AiClient.complete(app, AiConfig.systemPrompt(app), list);
                            String action = Commands.aiCommand(ai);
                            answer = action != null ? AiActions.run(app, Commands.parse(action)) : ai;
                        } catch (Exception e) {
                            String message = e.getMessage();
                            answer = app.getString(R.string.ai_error,
                                    message == null || message.length() == 0
                                            ? e.getClass().getSimpleName() : message);
                        }
                    }
                    list.add(new Msg("assistant", answer));
                    save(app, list);
                    reply = answer;
                }
                if (listener != null) {
                    listener.onReply(reply);
                }
            }
        });
    }
}
