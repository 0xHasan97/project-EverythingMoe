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
    private static volatile FloatingAiService active;

    private WindowManager wm;
    private View bubble;
    private Orb3DView bubbleOrb;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener modelWatcher =
            new android.content.SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(android.content.SharedPreferences prefs,
                        String key) {
                    final Orb3DView view = bubbleOrb;
                    final Orb3DView big = panelOrb;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (view != null) {
                                AiConfig.applyModel(FloatingAiService.this, view);
                            }
                            if (big != null) {
                                AiConfig.applyModel(FloatingAiService.this, big);
                            }
                            refreshHeader();
                        }
                    });
                }
            };
    private WindowManager.LayoutParams bubbleParams;
    private View panel;
    private Orb3DView panelOrb;
    private TextView panelBrand;
    private TextView panelState;
    private TextView panelGreeting;
    private TextView panelHint;
    private LinearLayout panelChipRow;
    private LinearLayout panelChipPilot;
    private LinearLayout panelChipSee;
    private LinearLayout attachChip;
    private String attachImage = "";
    private int shownCount = -1;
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
        active = this;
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
        if (active == this) {
            active = null;
        }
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
        // A transparent shield takes the touches: the WebView below would swallow them.
        final View shield = new View(this);
        box.addView(shield, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        AiConfig.applyModel(this, bubbleOrb);
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        bubbleParams = new WindowManager.LayoutParams(size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = Math.max(0, metrics.widthPixels - size - dp(10));
        bubbleParams.y = (int) (metrics.heightPixels * 0.36f);
        shield.setOnTouchListener(new View.OnTouchListener() {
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
        int width = Math.min(metrics.widthPixels - dp(14), dp(400));
        int height = Math.min((int) (metrics.heightPixels * 0.82f), dp(660));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 18f));
        box.setClipToOutline(true);
        box.setPadding(dp(12), dp(8), dp(12), dp(10));

        // Header: brand + state, model switch, open the full home page, hide.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout brandBlock = new LinearLayout(this);
        brandBlock.setOrientation(LinearLayout.VERTICAL);
        panelBrand = UltronUi.word(this, getString(R.string.ul_brand), 15f, UltronUi.TEXT, true);
        panelBrand.setLetterSpacing(0.2f);
        brandBlock.addView(panelBrand);
        panelState = UltronUi.word(this, "", 11f, UltronUi.DIM, false);
        panelState.setPadding(0, dp(2), 0, 0);
        brandBlock.addView(panelState);
        header.addView(brandBlock, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.ImageView look = new android.widget.ImageView(this);
        look.setImageResource(R.drawable.ic_agent);
        look.setColorFilter(0xFFF4ECE6);
        look.setPadding(dp(9), dp(9), dp(9), dp(9));
        look.setContentDescription(getString(R.string.ul_look_theme));
        look.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cycleModel();
            }
        });
        header.addView(look, new LinearLayout.LayoutParams(dp(38), dp(38)));
        TextView openHome = panelButton(getString(R.string.ul_float_open), false);
        openHome.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent home = new Intent(FloatingAiService.this, AiHomeActivity.class);
                home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(home);
            }
        });
        header.addView(openHome, panelSlot(4));
        TextView hide = Ui.label(this, getString(R.string.ai_panel_hide), 20f, Ui.TEXT_DIM, false);
        hide.setPadding(dp(10), dp(2), dp(4), dp(2));
        hide.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePanel();
            }
        });
        header.addView(hide);
        box.addView(header);

        // Same orb as the AI home page; double tap it to talk.
        FrameLayout orbHolder = new FrameLayout(this);
        orbHolder.setContentDescription(getString(R.string.ul_double_tap_core));
        panelOrb = new Orb3DView(this);
        orbHolder.addView(panelOrb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View orbShield = new View(this);
        orbHolder.addView(orbShield, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        orbShield.setOnTouchListener(new View.OnTouchListener() {
            long lastTap;
            float downX;
            float downY;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    downX = event.getX();
                    downY = event.getY();
                    return true;
                }
                if (action == MotionEvent.ACTION_UP) {
                    if (Math.abs(event.getX() - downX) > dp(24)
                            || Math.abs(event.getY() - downY) > dp(24)) {
                        lastTap = 0;
                        return true;
                    }
                    long now = System.currentTimeMillis();
                    if (now - lastTap < 340) {
                        lastTap = 0;
                        listen();
                    } else {
                        lastTap = now;
                    }
                    return true;
                }
                return true;
            }
        });
        box.addView(orbHolder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(126)));

        panelGreeting = UltronUi.word(this, "", 15f, UltronUi.TEXT, true);
        panelGreeting.setGravity(Gravity.CENTER);
        box.addView(panelGreeting, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        panelHint = UltronUi.word(this, "", 12f, 0xFFE8DEDA, false);
        panelHint.setGravity(Gravity.CENTER);
        panelHint.setBackground(UltronUi.round(this, 0xFF2A1713, 0xFF33201B, 14f));
        panelHint.setPadding(dp(12), dp(7), dp(12), dp(7));
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(6);
        box.addView(panelHint, hintLp);

        // Quick chips, same as the home page.
        android.widget.HorizontalScrollView chips = new android.widget.HorizontalScrollView(this);
        chips.setHorizontalScrollBarEnabled(false);
        panelChipRow = new LinearLayout(this);
        panelChipRow.setOrientation(LinearLayout.HORIZONTAL);
        panelChipRow.setPadding(0, dp(8), 0, dp(2));
        panelChipSee = panelChip(getString(R.string.ul_chip_see), R.drawable.ic_camera);
        panelChipSee.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openCameraFromFloat();
            }
        });
        panelChipRow.addView(panelChipSee);
        panelChipPilot = panelChip(getString(R.string.ul_chip_pilot), R.drawable.ic_agent);
        panelChipPilot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent home = new Intent(FloatingAiService.this, AiHomeActivity.class);
                home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(home);
            }
        });
        LinearLayout.LayoutParams pilotLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pilotLp.leftMargin = dp(8);
        panelChipRow.addView(panelChipPilot, pilotLp);
        chips.addView(panelChipRow, new android.widget.HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(chips, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Attachment chip (camera picture waiting for a question).
        attachChip = panelChip(getString(R.string.ul_float_picture_attached), R.drawable.ic_image);
        attachChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                attachImage = "";
                updateAttachChip();
            }
        });
        attachChip.setVisibility(View.GONE);
        LinearLayout.LayoutParams attachLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        attachLp.topMargin = dp(6);
        box.addView(attachChip, attachLp);

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(0, dp(4), 0, dp(4));
        scroll.addView(messages, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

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
        params.y = (int) (metrics.heightPixels * 0.08f);
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        try {
            wm.addView(box, params);
            panel = box;
            refreshHeader();
            rebuildMessages();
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
            main.postDelayed(syncTick, 1200);
        } catch (RuntimeException e) {
            panel = null;
        }
    }

    /** Keeps the panel in step with the home page: model, greeting, hint, history. */
    private final Runnable syncTick = new Runnable() {
        @Override
        public void run() {
            if (panel == null) {
                return;
            }
            refreshHeader();
            int count = AiChat.history(FloatingAiService.this).size();
            if (!busy && count != shownCount) {
                rebuildMessages();
            }
            main.postDelayed(this, 1200);
        }
    };

    private void refreshHeader() {
        if (panel == null) {
            return;
        }
        String name = AiConfig.assistantName(this);
        if (panelBrand != null) {
            panelBrand.setText(name.toUpperCase(Locale.US));
        }
        if (panelState != null) {
            panelState.setText("\u25CB " + getString(R.string.ul_standalone));
        }
        if (panelGreeting != null) {
            int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            int res = hour < 12 ? R.string.ul_good_morning
                    : hour < 17 ? R.string.ul_good_afternoon : R.string.ul_good_evening;
            panelGreeting.setText(getString(res, AiConfig.callName(this)));
        }
        if (panelHint != null) {
            if (!AiConfig.configured(this) && !Cactus.ready(this, Cactus.NEEDLE3)) {
                panelHint.setText(R.string.ul_hint_no_key);
            } else if (PilotService.connected()) {
                panelHint.setText(R.string.ul_hint_pilot);
            } else {
                panelHint.setText(R.string.ul_hint_ready);
            }
        }
        if (panelChipPilot != null) {
            panelChipPilot.setVisibility(PilotService.connected() ? View.VISIBLE : View.GONE);
        }
        if (panelOrb != null) {
            AiConfig.applyModel(this, panelOrb);
        }
    }

    private void rebuildMessages() {
        if (messages == null) {
            return;
        }
        messages.removeAllViews();
        List<AiChat.Msg> history = AiChat.history(this);
        shownCount = history.size();
        if (history.isEmpty()) {
            addBubble("assistant", getString(R.string.ai_panel_welcome));
            return;
        }
        for (AiChat.Msg msg : history) {
            String text = msg.content;
            if (msg.hasAudio() && text.length() == 0) {
                text = "\uD83C\uDFA4  " + getString(R.string.ul_voice_message);
            } else if (msg.hasImage() && text.length() == 0) {
                text = getString(R.string.ul_photo_message);
            }
            if (text.length() > 0) {
                addBubble(msg.role, text);
            }
        }
        scrollDown();
    }

    private void cycleModel() {
        org.json.JSONArray models = AiConfig.allModels(this);
        String currentId = AiConfig.selectedModelId(this);
        int next = 0;
        for (int i = 0; i < models.length(); i++) {
            org.json.JSONObject item = models.optJSONObject(i);
            if (item != null && currentId.equals(item.optString("id"))) {
                next = (i + 1) % models.length();
            }
        }
        org.json.JSONObject picked = models.optJSONObject(next);
        if (picked == null) {
            return;
        }
        AiConfig.selectModel(this, picked.optString("id"));
        Toast.makeText(this, getString(R.string.ul_look_now, picked.optString("name")),
                Toast.LENGTH_SHORT).show();
    }

    private void updateAttachChip() {
        if (attachChip != null) {
            attachChip.setVisibility(attachImage.length() > 0 ? View.VISIBLE : View.GONE);
        }
    }

    /** Opens the same camera page as AI home; the picture comes back here. */
    private void openCameraFromFloat() {
        Intent cam = new Intent(this, AiCamActivity.class);
        cam.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        cam.putExtra(AiCamActivity.EXTRA_FLOAT, true);
        try {
            startActivity(cam);
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.ul_attach_failed, Toast.LENGTH_SHORT).show();
        }
    }

    /** Called by AiCamActivity when it was opened from the floating window. */
    static void deliverPhoto(String path, String prompt) {
        final FloatingAiService service = active;
        if (service == null || path == null || path.length() == 0) {
            return;
        }
        final String photo = path;
        final String ask = prompt == null ? "" : prompt;
        service.main.post(new Runnable() {
            @Override
            public void run() {
                service.onCameraPhoto(photo, ask);
            }
        });
    }

    private void onCameraPhoto(String path, String prompt) {
        if (panel == null) {
            openPanel();
        }
        if (prompt.length() > 0) {
            sendAi(prompt, path, "", prompt);
        } else {
            attachImage = path;
            updateAttachChip();
            Toast.makeText(this, R.string.ul_float_picture_ready, Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout panelChip(String text, int iconRes) {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setBackground(UltronUi.round(this, UltronUi.CHIP, UltronUi.CHIP_STROKE, 20f));
        view.setPadding(dp(12), dp(8), dp(15), dp(8));
        android.widget.ImageView icon = new android.widget.ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(0xFFF4ECE6);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(17), dp(17)));
        view.addView(icon);
        TextView label = UltronUi.word(this, text, 13f, 0xFFF4ECE6, false);
        label.setPadding(dp(7), 0, 0, 0);
        view.addView(label);
        return view;
    }

    private void closePanel() {
        if (panel != null && wm != null) {
            try {
                wm.removeView(panel);
            } catch (IllegalArgumentException e) {
                // The panel was already removed.
            }
        }
        main.removeCallbacks(syncTick);
        panel = null;
        panelOrb = null;
        panelBrand = null;
        panelState = null;
        panelGreeting = null;
        panelHint = null;
        panelChipRow = null;
        panelChipPilot = null;
        panelChipSee = null;
        attachChip = null;
        shownCount = -1;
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
        if (text.length() == 0 && attachImage.length() == 0) {
            return;
        }
        input.setText("");
        final String image = attachImage;
        attachImage = "";
        updateAttachChip();
        sendAi(text, image, "", text.length() > 0 ? text : getString(R.string.ul_photo_message));
    }

    /** Sends one message from the floating panel; same pipeline as the home page. */
    private void sendAi(final String text, final String image, final String audio, String shown) {
        if (busy) {
            return;
        }
        busy = true;
        if (sendButton != null) {
            sendButton.setEnabled(false);
            sendButton.setAlpha(0.5f);
        }
        addBubble("user", shown);
        final TextView pending = addBubble("assistant", getString(R.string.ai_thinking));
        AiChat.send(getApplicationContext(), text, image, audio, new AiChat.Listener() {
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
                        shownCount = AiChat.history(FloatingAiService.this).size();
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
        final Runnable phone = new Runnable() {
            @Override
            public void run() {
                speakPhone(text);
            }
        };
        String choice = AiModules.choice(this, AiModules.TTS);
        String provider = AiModules.apiProvider(this, AiModules.TTS);
        if (provider.length() > 0 && VoiceOut.speakProvider(this, provider, text,
                AiConfig.femaleVoice(this), phone)) {
            return;
        }
        boolean wantModel = AiModules.MODEL.equals(choice)
                || (AiModules.AUTO.equals(choice) && AiConfig.voiceModel(this));
        if (wantModel && VoiceOut.speakModel(this, text, AiConfig.femaleVoice(this), phone)) {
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
        sendAi("", "", path, "\uD83C\uDFA4  " + getString(R.string.ul_voice_message));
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
