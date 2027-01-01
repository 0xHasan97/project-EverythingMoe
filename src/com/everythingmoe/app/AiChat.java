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
        /** Local JPEG file for a picture or screen capture, or an empty string. */
        final String image;
        /** Local WAV file for a voice message, or an empty string. */
        final String audio;
        /** Emoji reaction, or an empty string. */
        String react;

        Msg(String role, String content) {
            this(role, content, "");
        }

        Msg(String role, String content, String image) {
            this(role, content, image, "");
        }

        Msg(String role, String content, String image, String audio) {
            this.role = role;
            this.content = content == null ? "" : content;
            this.image = image == null ? "" : image;
            this.audio = audio == null ? "" : audio;
            this.react = "";
        }

        boolean hasImage() {
            return image.length() > 0;
        }

        boolean hasAudio() {
            return audio.length() > 0;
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
        send(context, rawText, "", "", listener);
    }

    /**
     * Runs one user message on a worker thread. A phone command is answered locally;
     * anything else goes to the configured AI providers and the final answer is saved.
     * A picture or screen capture (imagePath) travels with the message.
     */
    static void send(final Context context, final String rawText, final String imagePath,
                     final Listener listener) {
        send(context, rawText, imagePath, "", listener);
    }

    /**
     * Same as above with a voice message (audioPath, a WAV file from the system
     * microphone). A voice message goes straight to the AI, never to phone commands.
     */
    static void send(final Context context, final String rawText, final String imagePath,
                     final String audioPath, final Listener listener) {
        final String text = rawText == null ? "" : rawText.trim();
        final String image = imagePath == null ? "" : imagePath.trim();
        final String audio = audioPath == null ? "" : audioPath.trim();
        if (text.length() == 0 && image.length() == 0 && audio.length() == 0) {
            return;
        }
        final Context app = context.getApplicationContext();
        String shown = text.length() > 0 ? text
                : (image.length() > 0 ? app.getString(R.string.ul_photo_message) : "");
        AiChats.append(app, "user", shown, image, audio);
        Bg.io(new Runnable() {
            @Override
            public void run() {
                final String reply;
                List<Msg> list = AiChats.currentMessages(app);
                boolean plain = image.length() == 0 && audio.length() == 0;
                // Listen module: on-phone Whistle turns the voice into words first.
                if (audio.length() > 0 && image.length() == 0
                        && AiModules.offlineModel(app, AiModules.STT, Cactus.WHISTLE).length() > 0
                        && Cactus.ready(app, Cactus.WHISTLE)) {
                    try {
                        String said = Cactus.transcribe(app, audio);
                        if (said != null && said.length() > 0) {
                            AiChats.replaceLast(app, said);
                            list = AiChats.currentMessages(app);
                        }
                    } catch (Exception e) {
                        // Keep the voice message; the configured AI can still take the audio.
                    }
                }
                boolean needle = AiModules.offlineModel(app, AiModules.LLM, Cactus.NEEDLE3).length() > 0
                        && Cactus.ready(app, Cactus.NEEDLE3);
                Commands.Command command = Commands.parse(text);
                String answer;
                if (plain && command.kind == Commands.Kind.HELP) {
                    answer = Commands.help();
                } else if (plain && command.kind != Commands.Kind.UNKNOWN) {
                    answer = AiActions.run(app, command);
                    AiChats.logActivity(app, text + " \u2192 " + answer);
                } else if (!AiConfig.configured(app) && !needle) {
                    answer = app.getString(R.string.ai_not_configured);
                } else {
                    try {
                        String ai = AiClient.complete(app, AiConfig.systemPrompt(app), list);
                        String action = plain ? Commands.aiCommand(ai) : null;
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
                AiChats.append(app, "assistant", answer, "");
                reply = answer;
                if (listener != null) {
                    listener.onReply(reply);
                }
            }
        });
    }
}
