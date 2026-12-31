package com.everythingmoe.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The floating assistant: a small "AI" bubble over other apps. Tap it for a chat panel
 * (text or voice), drag it to move, hold it to close. Replies are spoken when enabled.
 */
public class FloatingAiService extends Service {

    static volatile boolean running;

    private WindowManager wm;
    private View bubble;
    private Orb3DView bubbleOrb;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener modelWatcher =
            new android.content.SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(android.content.SharedPreferences prefs,
                        String key) {
                    final Orb3DView view = bubbleOrb;
                    if (view != null) {
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                AiConfig.applyModel(FloatingAiService.this, view);
                            }
                        });
                    }
                }
            };
    private WindowManager.LayoutParams bubbleParams;
    private View panel;
    private LinearLayout messages;
    private ScrollView scroll;
    private EditText input;
    private TextView sendButton;
    private TextView micButton;
    private boolean busy;
    private boolean listening;
    private TextToSpeech tts;
    private boolean ttsReady;
    private final MicRec micRec = new MicRec();
    private boolean recording;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Themes.apply(this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        AiConfig.watch(this, modelWatcher);
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                if (status != TextToSpeech.SUCCESS || tts == null) {
                    return;
                }
                ttsReady = true;
                int set = tts.setLanguage(Locale.getDefault());
                if (set == TextToSpeech.LANG_MISSING_DATA || set == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.US);
                }
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (wm == null || !Settings.canDrawOverlays(this)) {
            running = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.createNotificationChannel(new NotificationChannel("ai_bubble",
                    getString(R.string.ai_notify_channel), NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, AiChatActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 7, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "ai_bubble")
                : new Notification.Builder(this);
        Notification notification = builder
                .setContentTitle(getString(R.string.ai_notify_title))
                .setContentText(getString(R.string.ai_notify_text))
                .setSmallIcon(R.drawable.ic_chat)
                .setContentIntent(pending)
                .build();
        startForeground(13, notification);
        running = true;
        if (bubble == null) {
            showBubble();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        AiConfig.unwatch(this, modelWatcher);
        closePanel();
        removeBubble();
        micRec.cancel();
        VoiceOut.stop();
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (Exception e) {
                // The speech engine is already gone.
            }
            tts = null;
            ttsReady = false;
        }
        super.onDestroy();
    }

    private void showBubble() {
        final DisplayMetrics metrics = getResources().getDisplayMetrics();
        final int size = dp(62);
        final FrameLayout box = new FrameLayout(this);
        android.graphics.drawable.GradientDrawable bubbleBg =
                new android.graphics.drawable.GradientDrawable();
        bubbleBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        bubbleBg.setColor(0xCC170B09);
        bubbleBg.setStroke(Math.max(1, dp(1)), 0x99FF5A4A);
        box.setBackground(bubbleBg);
        box.setElevation(dp(6));
        bubbleOrb = new Orb3DView(this);
        FrameLayout.LayoutParams orbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        orbLp.setMargins(dp(4), dp(4), dp(4), dp(4));
        box.addView(bubbleOrb, orbLp);
        AiConfig.applyModel(this, bubbleOrb);
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        bubbleParams = new WindowManager.LayoutParams(size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = Math.max(0, metrics.widthPixels - size - dp(10));
        bubbleParams.y = (int) (metrics.heightPixels * 0.36f);
        box.setOnTouchListener(new View.OnTouchListener() {
            float downX;
            float downY;
            int baseX;
            int baseY;
            long downAt;
            boolean moved;
            boolean longFired;
            final Runnable longPress = new Runnable() {
                @Override
                public void run() {
                    if (!moved) {
                        longFired = true;
                        stopSelf();
                    }
                }
            };

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (bubbleParams == null || wm == null) {
                    return false;
                }
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    downX = event.getRawX();
                    downY = event.getRawY();
                    baseX = bubbleParams.x;
                    baseY = bubbleParams.y;
                    downAt = System.currentTimeMillis();
                    moved = false;
                    longFired = false;
                    main.postDelayed(longPress, 550);
                    return true;
                }
                if (action == MotionEvent.ACTION_MOVE) {
                    int dx = (int) (event.getRawX() - downX);
                    int dy = (int) (event.getRawY() - downY);
                    if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) {
                        moved = true;
                        main.removeCallbacks(longPress);
                    }
                    if (moved) {
                        bubbleParams.x = Math.max(0, Math.min(metrics.widthPixels - size, baseX + dx));
                        bubbleParams.y = Math.max(0, Math.min(metrics.heightPixels - size, baseY + dy));
                        wm.updateViewLayout(box, bubbleParams);
                    }
                    return true;
                }
                if (action == MotionEvent.ACTION_UP) {
                    main.removeCallbacks(longPress);
                    if (longFired) {
                        return true;
                    }
                    if (moved) {
                        bubbleParams.x = bubbleParams.x + size / 2 < metrics.widthPixels / 2
                                ? 0 : Math.max(0, metrics.widthPixels - size);
                        wm.updateViewLayout(box, bubbleParams);
                    } else if (System.currentTimeMillis() - downAt < 550) {
                        if (panel == null) {
                            openPanel();
                        } else {
                            closePanel();
                        }
                    }
                    return true;
                }
                if (action == MotionEvent.ACTION_CANCEL) {
                    main.removeCallbacks(longPress);
                    return true;
                }
                return false;
            }
        });
        try {
            wm.addView(box, bubbleParams);
            bubble = box;
        } catch (RuntimeException e) {
            bubble = null;
            stopSelf();
        }
    }

    private void removeBubble() {
        if (bubble != null && wm != null) {
            try {
                wm.removeView(bubble);
            } catch (IllegalArgumentException e) {
                // The bubble was already removed.
            }
        }
        bubble = null;
        bubbleOrb = null;
        bubbleParams = null;
    }

    private void openPanel() {
        if (wm == null || panel != null) {
            return;
        }
        final DisplayMetrics metrics = getResources().getDisplayMetrics();
        int width = Math.min(metrics.widthPixels - dp(20), dp(360));
        int height = Math.min((int) (metrics.heightPixels * 0.62f), dp(480));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 18f));
        box.setClipToOutline(true);
        box.setPadding(dp(12), dp(8), dp(12), dp(10));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(Ui.label(this, getString(R.string.ai_panel_title), 15f, Ui.TEXT, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView hide = Ui.label(this, getString(R.string.ai_panel_hide), 20f, Ui.TEXT_DIM, false);
        hide.setPadding(dp(12), dp(2), dp(4), dp(2));
        hide.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePanel();
            }
        });
        header.addView(hide);
        box.addView(header);

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(0, dp(4), 0, dp(4));
        scroll.addView(messages, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        List<AiChat.Msg> history = AiChat.history(this);
        if (history.isEmpty()) {
            addBubble("assistant", getString(R.string.ai_panel_welcome));
        }
        for (AiChat.Msg msg : history) {
            String text = msg.content;
            if (msg.hasAudio() && text.length() == 0) {
                text = "\uD83C\uDFA4  " + getString(R.string.ul_voice_message);
            }
            addBubble(msg.role, text);
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, 0);
        input = new EditText(this);
        input.setHint(R.string.ai_input_hint);
        input.setHintTextColor(Ui.HINT);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(13.5f);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 10f));
        input.setPadding(dp(10), dp(8), dp(10), dp(8));
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_GO
                        || actionId == EditorInfo.IME_ACTION_DONE) {
                    sendFromInput();
                    return true;
                }
                return false;
            }
        });
        row.addView(input, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sendButton = panelButton(getString(R.string.ai_send), true);
        sendButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendFromInput();
            }
        });
        row.addView(sendButton, panelSlot(6));
        micButton = panelButton(getString(R.string.ai_mic), false);
        micButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listen();
            }
        });
        row.addView(micButton, panelSlot(6));
        box.addView(row);

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width, height, type,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = (metrics.widthPixels - width) / 2;
        params.y = (int) (metrics.heightPixels * 0.14f);
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        try {
            wm.addView(box, params);
            panel = box;
            input.requestFocus();
            input.postDelayed(new Runnable() {
                @Override
                public void run() {
                    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null && input != null) {
                        imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                    }
                }
            }, 150);
        } catch (RuntimeException e) {
            panel = null;
        }
    }

    private void closePanel() {
        if (panel != null && wm != null) {
            try {
                wm.removeView(panel);
            } catch (IllegalArgumentException e) {
                // The panel was already removed.
            }
        }
        panel = null;
        messages = null;
        scroll = null;
        input = null;
        sendButton = null;
        micButton = null;
    }

    private TextView addBubble(String role, String text) {
        if (messages == null) {
            return null;
        }
        boolean user = "user".equals(role);
        TextView view = Ui.label(this, text, 13.5f, user ? Ui.ON_ACCENT : Ui.TEXT, false);
        view.setBackground(Ui.rounded(this, user ? Ui.ACCENT : Ui.SURFACE_ALT,
                user ? Ui.ACCENT : Ui.STROKE, 12f));
        view.setPadding(dp(10), dp(8), dp(10), dp(8));
        view.setTextIsSelectable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = user ? Gravity.END : Gravity.START;
        lp.topMargin = dp(6);
        view.setMaxWidth(dp(280));
        messages.addView(view, lp);
        scrollDown();
        return view;
    }

    private void scrollDown() {
        final ScrollView target = scroll;
        if (target != null) {
            target.post(new Runnable() {
                @Override
                public void run() {
                    target.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    private void sendFromInput() {
        if (input == null || busy) {
            return;
        }
        final String text = input.getText().toString().trim();
        if (text.length() == 0) {
            return;
        }
        busy = true;
        if (sendButton != null) {
            sendButton.setEnabled(false);
            sendButton.setAlpha(0.5f);
        }
        input.setText("");
        addBubble("user", text);
        final TextView pending = addBubble("assistant", getString(R.string.ai_thinking));
        AiChat.send(getApplicationContext(), text, new AiChat.Listener() {
            @Override
            public void onReply(final String reply) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (sendButton != null) {
                            sendButton.setEnabled(true);
                            sendButton.setAlpha(1f);
                        }
                        if (pending != null && pending.getParent() != null) {
                            pending.setText(reply);
                        } else {
                            addBubble("assistant", reply);
                        }
                        scrollDown();
                        speak(reply);
                    }
                });
            }
        });
    }

    private void speak(final String text) {
        if (!AiConfig.speakReplies(this) || text == null || text.length() == 0) {
            return;
        }
        if (AiConfig.voiceModel(this) && VoiceOut.speakModel(this, text,
                AiConfig.femaleVoice(this), new Runnable() {
                    @Override
                    public void run() {
                        speakPhone(text);
                    }
                })) {
            return;
        }
        speakPhone(text);
    }

    private void speakPhone(String text) {
        if (tts == null || !ttsReady || text == null || text.length() == 0) {
            return;
        }
        try {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "em-ai");
        } catch (Exception e) {
            // Speech engine stopped between the ready check and the call.
        }
    }

    /** System microphone recording to a WAV file; no Android speech recognition. */
    private void listen() {
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(getApplicationContext(), R.string.ai_mic_needed, Toast.LENGTH_LONG).show();
            return;
        }
        if (recording) {
            micRec.stop();
            return;
        }
        final File out = new File(getCacheDir(), "voice_" + System.currentTimeMillis() + ".wav");
        boolean ok = micRec.start(out, new MicRec.Done() {
            @Override
            public void onDone(final String path) {
                recording = false;
                if (micButton != null) {
                    micButton.setText(R.string.ai_mic);
                }
                if (path != null && path.length() > 0) {
                    sendVoice(path);
                } else {
                    Toast.makeText(getApplicationContext(), R.string.ul_mic_failed,
                            Toast.LENGTH_SHORT).show();
                }
            }
        });
        if (!ok) {
            Toast.makeText(getApplicationContext(), R.string.ul_mic_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        recording = true;
        if (micButton != null) {
            micButton.setText(R.string.ai_mic_listening);
        }
    }

    /** Sends the recorded WAV as a voice message from the floating panel. */
    private void sendVoice(final String path) {
        if (busy) {
            return;
        }
        busy = true;
        if (sendButton != null) {
            sendButton.setEnabled(false);
            sendButton.setAlpha(0.5f);
        }
        addBubble("user", "\uD83C\uDFA4  " + getString(R.string.ul_voice_message));
        final TextView pending = addBubble("assistant", getString(R.string.ai_thinking));
        AiChat.send(getApplicationContext(), "", "", path, new AiChat.Listener() {
            @Override
            public void onReply(final String reply) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        if (sendButton != null) {
                            sendButton.setEnabled(true);
                            sendButton.setAlpha(1f);
                        }
                        if (pending != null && pending.getParent() != null) {
                            pending.setText(reply);
                        } else {
                            addBubble("assistant", reply);
                        }
                        scrollDown();
                        speak(reply);
                    }
                });
            }
        });
    }

    private TextView panelButton(String text, boolean primary) {
        TextView view = Ui.label(this, text, 13f, primary ? Ui.ON_ACCENT : Ui.TEXT, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(11), dp(8), dp(11), dp(8));
        view.setBackground(primary
                ? Ui.rounded(this, Ui.ACCENT, Ui.ACCENT, 10f)
                : Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 10f));
        view.setClickable(true);
        return view;
    }

    private LinearLayout.LayoutParams panelSlot(int leftMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(leftMargin);
        return lp;
    }

    private int dp(int value) {
        return Ui.dp(this, value);
    }
}
