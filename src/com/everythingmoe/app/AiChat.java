package com.everythingmoe.app;

import android.content.Context;

import java.util.List;

/** The assistant chat pipeline: local phone command first, then the AI providers. */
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

    private AiChat() {
    }

    static List<Msg> history(Context context) {
        return AiChats.currentMessages(context);
    }

    static void clear(Context context) {
        AiChats.clearCurrent(context);
    }

    /**
     * Runs one user message on a worker thread. A phone command is answered locally;
     * anything else goes to the configured AI providers and the final answer is saved.
     */
    static void send(final Context context, final String rawText, final Listener listener) {
        final String text = rawText == null ? "" : rawText.trim();
        if (text.length() == 0) {
            return;
        }
        final Context app = context.getApplicationContext();
        AiChats.append(app, "user", text);
        Bg.io(new Runnable() {
            @Override
            public void run() {
                final String reply;
                List<Msg> list = AiChats.currentMessages(app);
                Commands.Command command = Commands.parse(text);
                String answer;
                if (command.kind == Commands.Kind.HELP) {
                    answer = Commands.help();
                } else if (command.kind != Commands.Kind.UNKNOWN) {
                    answer = AiActions.run(app, command);
                    AiChats.logActivity(app, text + " \u2192 " + answer);
                } else if (!AiConfig.configured(app)) {
                    answer = app.getString(R.string.ai_not_configured);
                } else {
                    try {
                        String ai = AiClient.complete(app, AiConfig.systemPrompt(app), list);
                        String action = Commands.aiCommand(ai);
                        if (action != null) {
                            answer = AiActions.run(app, Commands.parse(action));
                            AiChats.logActivity(app, action + " \u2192 " + answer);
                        } else {
                            answer = ai;
                        }
                    } catch (Exception e) {
                        String message = e.getMessage();
                        answer = app.getString(R.string.ai_error,
                                message == null || message.length() == 0
                                        ? e.getClass().getSimpleName() : message);
                    }
                }
                AiChats.append(app, "assistant", answer);
                reply = answer;
                if (listener != null) {
                    listener.onReply(reply);
                }
            }
        });
    }
}
