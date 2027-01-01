package com.everythingmoe.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * The Ultron home: a 3D orb drawn with three.js on black, "Tap the core to talk", the
 * greeting, the quick chips, the Ask bar (attach, camera, text, mic, send) and the chat
 * sheet (Chat and Activity). Messages can be selected for reply, copy, reaction and
 * delete; pictures and screen captures travel with a message.
 */
public class AiHomeActivity extends Activity {

    private static final int REQ_MIC = 711;
    private static final int REQ_ATTACH_PHOTO = 721;
    private static final int REQ_ATTACH_CAMERA = 722;
    private static final int REQ_SCREEN_CONSENT = 723;

    private FrameLayout root;
    private LinearLayout homeLayer;
    private FrameLayout sheetLayer;
    private Orb3DView orb;
    private TextView stateLabel;
    private TextView brandView;
    private TextView greeting;
    private TextView hint;
    private LinearLayout chipPilot;
    private EditText askInput;
    private TextView attachChip;

    private TextView tabChat;
    private TextView tabActivity;
    private TextView chatTitle;
    private LinearLayout selectorRow;
    private LinearLayout selBar;
    private LinearLayout chipBar;
    private ScrollView msgScroll;
    private LinearLayout msgList;
    private EditText sheetInput;

    private TextToSpeech tts;
    private boolean ttsReady;
    private int sheetTab;
    private boolean sheetOpen;
    private boolean sending;
    private String pendingListen = "home";
    private int tempLook = -1;

    /** Picture or screen capture waiting to go with the next message. */
    private String attachImage = "";
    /** Message text the next message replies to, or an empty string. */
    private String replyQuote = "";
    /** Index of the selected message in the current chat, or -1. */
    private int selectedMsg = -1;
    private boolean pendingFloatStart;
    /** System microphone recorder for voice messages. */
    private final MicRec micRec = new MicRec();
    private boolean recording;
    private ImageView homeMic;
    private ImageView sheetMic;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UltronUi.BG);
        getWindow().setNavigationBarColor(UltronUi.BG);
        root = new FrameLayout(this);
        root.setBackgroundColor(UltronUi.BG);
        buildHome();
        buildSheet();
        setContentView(root);
        SystemBars.install(this, root);
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                ttsReady = status == TextToSpeech.SUCCESS && tts != null;
                applyVoice();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        tempLook = -1;
        refreshHome();
        applyVoice();
        if (sheetOpen) {
            refreshSheet();
        }
        if (pendingFloatStart) {
            pendingFloatStart = false;
            if (Settings.canDrawOverlays(this)) {
                startFloating();
            }
        }
    }

    @Override
    protected void onDestroy() {
        micRec.cancel();
        VoiceOut.stop();
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (Exception e) {
                // The speech engine is already gone.
            }
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (sheetOpen) {
            closeSheet();
            return;
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- home

    private void buildHome() {
        homeLayer = new LinearLayout(this);
        homeLayer.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 4));

        LinearLayout brandBlock = new LinearLayout(this);
        brandBlock.setOrientation(LinearLayout.VERTICAL);
        brandView = UltronUi.word(this, getString(R.string.ul_brand), 17f, UltronUi.TEXT, true);
        brandView.setLetterSpacing(0.22f);
        brandBlock.addView(brandView);
        stateLabel = UltronUi.word(this, "", 12f, UltronUi.DIM, false);
        stateLabel.setPadding(0, Ui.dp(this, 4), 0, 0);
        brandBlock.addView(stateLabel);
        top.addView(brandBlock, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView floatBtn = new ImageView(this);
        floatBtn.setImageResource(R.drawable.ic_float);
        floatBtn.setColorFilter(0xFFF4ECE6);
        floatBtn.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        floatBtn.setContentDescription(getString(R.string.ai_bubble_row));
        floatBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleFloating();
            }
        });
        top.addView(floatBtn, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));

        ImageView mode = new ImageView(this);
        mode.setImageResource(R.drawable.ic_agent);
        mode.setColorFilter(0xFFF4ECE6);
        mode.setPadding(Ui.dp(this, 9), Ui.dp(this, 9), Ui.dp(this, 9), Ui.dp(this, 9));
        mode.setContentDescription(getString(R.string.ul_look_theme));
        mode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                org.json.JSONArray models = AiConfig.allModels(AiHomeActivity.this);
                String currentId = AiConfig.selectedModelId(AiHomeActivity.this);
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
                AiConfig.selectModel(AiHomeActivity.this, picked.optString("id"));
                AiConfig.applyModel(AiHomeActivity.this, orb);
                Toast.makeText(AiHomeActivity.this,
                        getString(R.string.ul_look_now, picked.optString("name")),
                        Toast.LENGTH_SHORT).show();
            }
        });
        top.addView(mode, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));

        ImageView chats = new ImageView(this);
        chats.setImageResource(R.drawable.ic_chat);
        chats.setColorFilter(0xFFF4ECE6);
        chats.setPadding(Ui.dp(this, 9), Ui.dp(this, 9), Ui.dp(this, 9), Ui.dp(this, 9));
        chats.setContentDescription(getString(R.string.ul_tab_chat));
        chats.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSheet(0);
            }
        });
        top.addView(chats, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));

        ImageView tune = new ImageView(this);
        tune.setImageResource(R.drawable.ic_tune);
        tune.setColorFilter(0xFFF4ECE6);
        tune.setPadding(Ui.dp(this, 9), Ui.dp(this, 9), Ui.dp(this, 9), Ui.dp(this, 9));
        tune.setContentDescription(getString(R.string.ul_settings));
        tune.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(AiHomeActivity.this, AiManagerActivity.class));
            }
        });
        top.addView(tune, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));
        homeLayer.addView(top);

        // 3D orb: three.js scene in a transparent WebView inside a clickable holder.
        FrameLayout orbHolder = new FrameLayout(this);
        orb = new Orb3DView(this);
        orbHolder.addView(orb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        orbHolder.setContentDescription(getString(R.string.ul_double_tap_core));
        orbHolder.setOnTouchListener(new View.OnTouchListener() {
            long lastTap;
            float downX;
            float downY;

            @Override
            public boolean onTouch(View v, android.view.MotionEvent event) {
                int action = event.getActionMasked();
                if (action == android.view.MotionEvent.ACTION_DOWN) {
                    downX = event.getX();
                    downY = event.getY();
                    return true;
                }
                if (action == android.view.MotionEvent.ACTION_UP) {
                    if (Math.abs(event.getX() - downX) > Ui.dp(AiHomeActivity.this, 24)
                            || Math.abs(event.getY() - downY) > Ui.dp(AiHomeActivity.this, 24)) {
                        lastTap = 0;
                        return true;
                    }
                    long now = System.currentTimeMillis();
                    if (now - lastTap < 340) {
                        lastTap = 0;
                        listen("home");
                    } else {
                        lastTap = now;
                    }
                    return true;
                }
                return true;
            }
        });
        homeLayer.addView(orbHolder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView tap = UltronUi.word(this, getString(R.string.ul_double_tap_core), 13.5f, UltronUi.DIM, false);
        tap.setGravity(Gravity.CENTER);
        homeLayer.addView(tap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        greeting = UltronUi.title(this, "", 31f);
        greeting.setGravity(Gravity.CENTER);
        greeting.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 14));
        homeLayer.addView(greeting, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout hintWrap = new LinearLayout(this);
        hintWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        hintWrap.setPadding(Ui.dp(this, 26), 0, Ui.dp(this, 26), 0);
        hint = UltronUi.word(this, "", 14f, 0xFFE8DEDA, false);
        hint.setGravity(Gravity.CENTER);
        hint.setBackground(UltronUi.round(this, 0xFF2A1713, 0xFF33201B, 16f));
        hint.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 18), Ui.dp(this, 12));
        hintWrap.addView(hint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        homeLayer.addView(hintWrap);

        View gap = new View(this);
        homeLayer.addView(gap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 22)));

        ScrollView chips = new ScrollView(this);
        chips.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);

        LinearLayout chipSee = chip(getString(R.string.ul_chip_see), R.drawable.ic_camera);
        chipSee.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openCamera();
            }
        });
        chipRow.addView(chipSee);
        LinearLayout.LayoutParams chipGap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipGap.leftMargin = Ui.dp(this, 10);
        chipPilot = chip(getString(R.string.ul_chip_pilot), R.drawable.ic_agent);
        chipPilot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPilot();
            }
        });
        chipRow.addView(chipPilot, chipGap);
        chips.addView(chipRow, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        homeLayer.addView(chips, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Attachment chip above the bar.
        attachChip = UltronUi.word(this, "", 13f, 0xFFF4ECE6, false);
        attachChip.setBackground(UltronUi.round(this, 0xFF2A1713, 0xFF5A2A1E, 14f));
        attachChip.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        attachChip.setGravity(Gravity.CENTER);
        attachChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                attachImage = "";
                updateAttachChip();
            }
        });
        LinearLayout.LayoutParams chipWrap = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipWrap.gravity = Gravity.CENTER_HORIZONTAL;
        homeLayer.addView(attachChip, chipWrap);
        updateAttachChip();

        // Ask bar: screen share, camera, text, mic, send.
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable barBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF240D08, 0xFF5A1A0E});
        barBg.setCornerRadius(Ui.dp(this, 30));
        barBg.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFF5A2A1E);
        bar.setBackground(barBg);
        bar.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));

        ImageView screenShare = new ImageView(this);
        screenShare.setImageResource(R.drawable.ic_screen_share);
        screenShare.setColorFilter(0xFFF4ECE6);
        screenShare.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        screenShare.setContentDescription(getString(R.string.ul_attach_screen));
        screenShare.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shareScreen();
            }
        });
        bar.addView(screenShare, new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));

        ImageView cam = new ImageView(this);
        cam.setImageResource(R.drawable.ic_camera);
        cam.setColorFilter(0xFFF4ECE6);
        cam.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        cam.setContentDescription(getString(R.string.ul_attach_camera));
        cam.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                attachCamera();
            }
        });
        bar.addView(cam, new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));

        askInput = new EditText(this);
        askInput.setHint(R.string.ul_ask);
        askInput.setHintTextColor(0xFFD9B9B2);
        askInput.setTextColor(UltronUi.TEXT);
        askInput.setTextSize(16f);
        askInput.setBackground(null);
        askInput.setSingleLine(true);
        askInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        askInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        askInput.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        askInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEND
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN)) {
                    String text = askInput.getText().toString();
                    sendText(text);
                    return true;
                }
                return false;
            }
        });
        bar.addView(askInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout micHolder = new FrameLayout(this);
        homeMic = new ImageView(this);
        ImageView mic = homeMic;
        mic.setImageResource(R.drawable.ic_mic);
        mic.setColorFilter(Color.WHITE);
        mic.setPadding(Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11));
        micHolder.addView(mic, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        micHolder.setBackground(UltronUi.circle(0xFF2A1512, 0xFF6B3328, false, this));
        micHolder.setContentDescription(getString(R.string.ul_tap_core));
        micHolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listen("home");
            }
        });
        bar.addView(micHolder, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));

        FrameLayout sendHolder = new FrameLayout(this);
        ImageView send = new ImageView(this);
        send.setImageResource(R.drawable.ic_send);
        send.setColorFilter(Color.WHITE);
        send.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        sendHolder.addView(send, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sendHolder.setBackground(UltronUi.circle(UltronUi.RED, 0, false, this));
        sendHolder.setContentDescription(getString(R.string.ul_send));
        sendHolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendText(askInput.getText().toString());
            }
        });
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42));
        sendLp.leftMargin = Ui.dp(this, 6);
        bar.addView(sendHolder, sendLp);

        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.setMargins(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 14));
        homeLayer.addView(bar, barLp);

        root.addView(homeLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private LinearLayout chip(String text, int iconRes) {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setBackground(UltronUi.round(this, UltronUi.CHIP, UltronUi.CHIP_STROKE, 22f));
        view.setPadding(Ui.dp(this, 14), Ui.dp(this, 11), Ui.dp(this, 18), Ui.dp(this, 11));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(0xFFF4ECE6);
        icon.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        view.addView(icon);
        TextView label = UltronUi.word(this, text, 15f, 0xFFF4ECE6, false);
        label.setPadding(Ui.dp(this, 8), 0, 0, 0);
        view.addView(label);
        return view;
    }

    private void refreshHome() {
        String name = AiConfig.assistantName(this);
        brandView.setText(name.toUpperCase(Locale.US));
        stateLabel.setText("\u25CB " + getString(R.string.ul_standalone));
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        int res = hour < 12 ? R.string.ul_good_morning
                : hour < 17 ? R.string.ul_good_afternoon : R.string.ul_good_evening;
        greeting.setText(getString(res, AiConfig.callName(this)));
        if (!AiConfig.configured(this) && !Cactus.ready(this, Cactus.NEEDLE3)) {
            hint.setText(R.string.ul_hint_no_key);
        } else if (PilotService.connected()) {
            hint.setText(R.string.ul_hint_pilot);
        } else {
            hint.setText(R.string.ul_hint_ready);
        }
        chipPilot.setVisibility(PilotService.connected() ? View.VISIBLE : View.GONE);
        AiConfig.applyModel(this, orb);
    }

    private void openCamera() {
        attachCamera();
    }

    private void openPilot() {
        if (PilotService.connected()) {
            Pop.of(this)
                    .heading(getString(R.string.ul_chip_pilot))
                    .body(getString(R.string.ul_hint_pilot))
                    .action(getString(R.string.ul_settings), UltronUi.RED, new Runnable() {
                        @Override
                        public void run() {
                            try {
                                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                            } catch (Exception e) {
                                // No accessibility settings screen on this phone.
                            }
                        }
                    })
                    .action(getString(R.string.ul_cancel), UltronUi.DIM, null)
                    .show();
            return;
        }
        Pop.of(this)
                .heading(getString(R.string.ul_chip_pilot))
                .body(getString(R.string.ul_pilot_off))
                .action(getString(R.string.ul_settings), UltronUi.RED, new Runnable() {
                    @Override
                    public void run() {
                        try {
                            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                        } catch (Exception e) {
                            // No accessibility settings screen on this phone.
                        }
                    }
                })
                .action(getString(R.string.ul_cancel), UltronUi.DIM, null)
                .show();
    }

    // ---------------------------------------------------------------- floating bubble

    private void toggleFloating() {
        if (FloatingAiService.running) {
            stopService(new Intent(this, FloatingAiService.class));
            FloatingAiService.running = false;
            Toast.makeText(this, R.string.ul_float_off, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            pendingFloatStart = true;
            Pop.of(this)
                    .heading(getString(R.string.ul_overlay_title))
                    .body(getString(R.string.ul_overlay_body))
                    .action(getString(R.string.ul_overlay_open), UltronUi.RED, new Runnable() {
                        @Override
                        public void run() {
                            try {
                                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:" + getPackageName())));
                            } catch (Exception e) {
                                pendingFloatStart = false;
                                Toast.makeText(AiHomeActivity.this, R.string.ai_floating_fail,
                                        Toast.LENGTH_SHORT).show();
                            }
                        }
                    })
                    .action(getString(R.string.ul_cancel), UltronUi.DIM, new Runnable() {
                        @Override
                        public void run() {
                            pendingFloatStart = false;
                        }
                    })
                    .show();
            return;
        }
        startFloating();
    }

    private void startFloating() {
        try {
            Intent service = new Intent(this, FloatingAiService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(service);
            } else {
                startService(service);
            }
            FloatingAiService.running = true;
            Toast.makeText(this, R.string.ul_float_on, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            FloatingAiService.running = false;
            Toast.makeText(this, R.string.ai_floating_fail, Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- attachments

    private File mediaDir() {
        File dir = new File(getFilesDir(), "ai_media");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private void updateAttachChip() {
        if (attachChip == null) {
            return;
        }
        if (attachImage.length() == 0) {
            attachChip.setVisibility(View.GONE);
        } else {
            attachChip.setVisibility(View.VISIBLE);
            attachChip.setText(getString(R.string.ul_attached)
                    + "  \u00B7  " + getString(R.string.ul_attach_remove));
        }
        refreshSheet();
    }

    private void attachSheet() {
        Pop.of(this)
                .heading(getString(R.string.ul_attach))
                .action(getString(R.string.ul_attach_photo), UltronUi.TEXT, new Runnable() {
                    @Override
                    public void run() {
                        pickPhoto();
                    }
                })
                .action(getString(R.string.ul_attach_camera), UltronUi.TEXT, new Runnable() {
                    @Override
                    public void run() {
                        attachCamera();
                    }
                })
                .action(getString(R.string.ul_attach_screen), UltronUi.TEXT, new Runnable() {
                    @Override
                    public void run() {
                        shareScreen();
                    }
                })
                .action(getString(R.string.ul_cancel), UltronUi.DIM, null)
                .show();
    }

    private void pickPhoto() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_ATTACH_PHOTO);
        } catch (Exception e) {
            Toast.makeText(this, R.string.ul_attach_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void attachCamera() {
        try {
            startActivityForResult(new Intent(this, AiCamActivity.class), REQ_ATTACH_CAMERA);
        } catch (Exception e) {
            Toast.makeText(this, R.string.ul_camera_missing, Toast.LENGTH_SHORT).show();
        }
    }

    private void shareScreen() {
        MediaProjectionManager manager =
                (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        if (manager == null) {
            Toast.makeText(this, R.string.ul_screen_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivityForResult(manager.createScreenCaptureIntent(), REQ_SCREEN_CONSENT);
        } catch (Exception e) {
            Toast.makeText(this, R.string.ul_screen_failed, Toast.LENGTH_SHORT).show();
        }
    }

    /** Copies a picked picture into the app folder as a JPEG of at most 1024 px. */
    private void saveImageFromUri(final Uri uri) {
        Bg.io(new Runnable() {
            @Override
            public void run() {
                String result = "";
                InputStream in = null;
                try {
                    in = getContentResolver().openInputStream(uri);
                    if (in != null) {
                        Bitmap bitmap = BitmapFactory.decodeStream(in);
                        if (bitmap != null) {
                            result = saveBitmap(bitmap, "photo_" + System.currentTimeMillis() + ".jpg");
                        }
                    }
                } catch (Exception e) {
                    result = "";
                } finally {
                    if (in != null) {
                        try {
                            in.close();
                        } catch (Exception e) {
                            // Already closed.
                        }
                    }
                }
                final String path = result;
                mainPost(new Runnable() {
                    @Override
                    public void run() {
                        if (path.length() > 0) {
                            attachImage = path;
                            updateAttachChip();
                            Toast.makeText(AiHomeActivity.this, R.string.ul_attached,
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(AiHomeActivity.this, R.string.ul_attach_failed,
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        });
    }

    private void saveImageFromFile(final File source) {
        saveImageFromFile(source, "");
    }

    private void saveImageFromFile(final File source, final String prompt) {
        Bg.io(new Runnable() {
            @Override
            public void run() {
                String result = "";
                try {
                    Bitmap bitmap = BitmapFactory.decodeFile(source.getAbsolutePath());
                    if (bitmap != null) {
                        result = saveBitmap(bitmap, "photo_" + System.currentTimeMillis() + ".jpg");
                    }
                } catch (Exception e) {
                    result = "";
                }
                final String path = result;
                mainPost(new Runnable() {
                    @Override
                    public void run() {
                        if (path.length() > 0) {
                            attachImage = path;
                            updateAttachChip();
                            if (prompt != null && prompt.length() > 0) {
                                sendText(prompt);
                            } else {
                                Toast.makeText(AiHomeActivity.this, R.string.ul_attached,
                                        Toast.LENGTH_SHORT).show();
                            }
                        } else {
                            Toast.makeText(AiHomeActivity.this, R.string.ul_attach_failed,
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        });
    }

    /** Shrinks a picture to at most 1024 px on its long side and saves it as JPEG. */
    private String saveBitmap(Bitmap source, String name) {
        float scale = Math.min(1f, 1024f / Math.max(source.getWidth(), source.getHeight()));
        Bitmap out = scale < 1f
                ? Bitmap.createScaledBitmap(source,
                        Math.max(1, (int) (source.getWidth() * scale)),
                        Math.max(1, (int) (source.getHeight() * scale)), true)
                : source;
        try {
            File file = new File(mediaDir(), name);
            FileOutputStream stream = new FileOutputStream(file);
            boolean saved;
            try {
                saved = out.compress(Bitmap.CompressFormat.JPEG, 82, stream);
            } finally {
                stream.close();
            }
            return saved && file.length() > 0 ? file.getAbsolutePath() : "";
        } catch (Exception e) {
            return "";
        } finally {
            if (out != source) {
                out.recycle();
            }
            source.recycle();
        }
    }

    private void mainPost(Runnable action) {
        runOnUiThread(action);
    }

    // ---------------------------------------------------------------- voice

    private void applyVoice() {
        if (!ttsReady || tts == null) {
            return;
        }
        Locale locale = Locale.forLanguageTag(AiConfig.languageTag(this));
        int set = tts.setLanguage(locale);
        if (set == TextToSpeech.LANG_MISSING_DATA || set == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale.US);
        }
        tts.setSpeechRate(AiConfig.voiceSpeedPercent(this) / 100f);
        tts.setPitch(AiConfig.femaleVoice(this) ? 1.05f : 0.9f);
    }

    private void speak(final String text) {
        if (text == null || text.length() == 0) {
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
        if (!ttsReady || tts == null || text == null || text.length() == 0) {
            return;
        }
        try {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "em-ultron");
        } catch (Exception e) {
            // Speech engine stopped between the ready check and the call.
        }
    }

    private void listen(String target) {
        pendingListen = target;
        if (recording) {
            micRec.stop();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        startRecording();
    }

    /** Records the system microphone to a WAV file; no Android speech recognition. */
    private void startRecording() {
        if (recording || sending) {
            return;
        }
        final File out = new File(mediaDir(), "voice_" + System.currentTimeMillis() + ".wav");
        boolean ok = micRec.start(out, new MicRec.Done() {
            @Override
            public void onDone(String path) {
                recording = false;
                setMicRecording(false);
                if (path != null && path.length() > 0) {
                    sendVoice(path);
                } else {
                    Toast.makeText(AiHomeActivity.this, R.string.ul_mic_failed, Toast.LENGTH_SHORT).show();
                }
            }
        });
        if (!ok) {
            Toast.makeText(this, R.string.ul_mic_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        recording = true;
        setMicRecording(true);
        Toast.makeText(this, R.string.ul_voice_rec, Toast.LENGTH_SHORT).show();
    }

    private void setMicRecording(boolean on) {
        int tint = on ? 0xFFFF5A4E : Color.WHITE;
        if (homeMic != null) {
            homeMic.setColorFilter(tint);
        }
        if (sheetMic != null) {
            sheetMic.setColorFilter(tint);
        }
    }

    /** Sends the recorded WAV as a voice message. */
    private void sendVoice(final String path) {
        if (sending) {
            return;
        }
        if (!sheetOpen || sheetTab != 0) {
            showSheet(0);
        }
        sending = true;
        attachImage = "";
        replyQuote = "";
        selectedMsg = -1;
        updateAttachChip();
        AiChat.send(this, "", "", path, new AiChat.Listener() {
            @Override
            public void onReply(final String reply) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        sending = false;
                        if (!isFinishing()) {
                            refreshSheet();
                            speak(reply);
                        }
                    }
                });
            }
        });
        refreshSheet();
    }

    private void playWav(File file) {
        VoiceOut.stop();
        try {
            final MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(file.getAbsolutePath());
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer player) {
                    try {
                        player.release();
                    } catch (Exception e) {
                        // Already released.
                    }
                }
            });
            mp.prepare();
            mp.start();
        } catch (Exception e) {
            Toast.makeText(this, R.string.ul_mic_failed, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startRecording();
            } else {
                Toast.makeText(this, R.string.ul_mic_permission, Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ATTACH_PHOTO && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            saveImageFromUri(data.getData());
            return;
        }
        if (requestCode == REQ_ATTACH_CAMERA && resultCode == RESULT_OK && data != null) {
            String camPath = data.getStringExtra(AiCamActivity.EXTRA_PATH);
            String camPrompt = data.getStringExtra(AiCamActivity.EXTRA_PROMPT);
            if (camPath != null && camPath.length() > 0) {
                saveImageFromFile(new File(camPath), camPrompt == null ? "" : camPrompt);
            }
            return;
        }
        if (requestCode == REQ_SCREEN_CONSENT && resultCode == RESULT_OK && data != null) {
            final File out = new File(mediaDir(), "screen_" + System.currentTimeMillis() + ".jpg");
            ScreenShotService.callback = new Runnable() {
                @Override
                public void run() {
                    String path = ScreenShotService.lastPath;
                    if (path != null && path.length() > 0) {
                        attachImage = path;
                        updateAttachChip();
                        Toast.makeText(AiHomeActivity.this, R.string.ul_screen_attached,
                                Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(AiHomeActivity.this, R.string.ul_screen_failed,
                                Toast.LENGTH_SHORT).show();
                    }
                }
            };
            try {
                Intent service = new Intent(this, ScreenShotService.class);
                service.putExtra(ScreenShotService.EXTRA_CODE, resultCode);
                service.putExtra(ScreenShotService.EXTRA_DATA, data);
                service.putExtra(ScreenShotService.EXTRA_OUT, out.getAbsolutePath());
                if (Build.VERSION.SDK_INT >= 26) {
                    startForegroundService(service);
                } else {
                    startService(service);
                }
            } catch (Exception e) {
                ScreenShotService.callback = null;
                Toast.makeText(this, R.string.ul_screen_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    // ---------------------------------------------------------------- chat sheet

    private void buildSheet() {
        sheetLayer = new FrameLayout(this);
        sheetLayer.setBackgroundColor(0x99000000);
        sheetLayer.setVisibility(View.GONE);
        sheetLayer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSheet();
            }
        });

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(UltronUi.round(this, 0xFF0B0504, 0xFF2E1915, 26f));
        panel.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 12));
        panel.setClickable(true);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackground(UltronUi.round(this, UltronUi.TRACK, UltronUi.CARD_STROKE, 24f));
        tabs.setPadding(Ui.dp(this, 5), Ui.dp(this, 5), Ui.dp(this, 5), Ui.dp(this, 5));
        tabChat = sheetTab(header, tabs, getString(R.string.ul_tab_chat), 0);
        tabActivity = sheetTab(header, tabs, getString(R.string.ul_tab_activity), 1);
        header.addView(tabs);

        View spacer = new View(this);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView close = UltronUi.word(this, "\u2715", 20f, UltronUi.DIM, false);
        close.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSheet();
            }
        });
        header.addView(close);
        panel.addView(header);

        selectorRow = new LinearLayout(this);
        LinearLayout selector = selectorRow;
        selector.setOrientation(LinearLayout.HORIZONTAL);
        selector.setGravity(Gravity.CENTER_VERTICAL);
        selector.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 6));

        chatTitle = UltronUi.word(this, "", 16f, UltronUi.TEXT, false);
        chatTitle.setBackground(UltronUi.round(this, UltronUi.CARD, UltronUi.CARD_STROKE, 14f));
        chatTitle.setPadding(Ui.dp(this, 16), Ui.dp(this, 13), Ui.dp(this, 16), Ui.dp(this, 13));
        chatTitle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickChat();
            }
        });
        selector.addView(chatTitle, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView rename = new ImageView(this);
        rename.setImageResource(R.drawable.ic_edit);
        rename.setColorFilter(0xFFD8CBC8);
        rename.setPadding(Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11));
        rename.setContentDescription(getString(R.string.ul_chat_rename));
        rename.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Menus.prompt(AiHomeActivity.this, getString(R.string.ul_chat_rename),
                        getString(R.string.ul_chat_rename_hint),
                        AiChats.current(AiHomeActivity.this).title,
                        getString(R.string.ul_rename), new Menus.Text() {
                            @Override
                            public void done(String value) {
                                AiChats.renameCurrent(AiHomeActivity.this, value);
                                refreshSheet();
                            }
                        });
            }
        });
        selector.addView(rename, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

        ImageView delete = new ImageView(this);
        delete.setImageResource(R.drawable.ic_delete);
        delete.setColorFilter(0xFFD8CBC8);
        delete.setPadding(Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11));
        delete.setContentDescription(getString(R.string.ul_remove_key));
        delete.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AiChats.deleteCurrent(AiHomeActivity.this);
                selectedMsg = -1;
                refreshSheet();
            }
        });
        selector.addView(delete, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

        TextView add = UltronUi.word(this, "+", 28f, 0xFFD8CBC8, false);
        add.setGravity(Gravity.CENTER);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AiChats.addChat(AiHomeActivity.this);
                selectedMsg = -1;
                refreshSheet();
            }
        });
        selector.addView(add, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        panel.addView(selector);

        // Message selection bar (hidden until a message is selected).
        selBar = new LinearLayout(this);
        selBar.setOrientation(LinearLayout.HORIZONTAL);
        selBar.setGravity(Gravity.CENTER_VERTICAL);
        selBar.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 6));
        selBar.setVisibility(View.GONE);
        panel.addView(selBar);

        msgScroll = new ScrollView(this);
        msgScroll.setVerticalScrollBarEnabled(false);
        msgList = new LinearLayout(this);
        msgList.setOrientation(LinearLayout.VERTICAL);
        msgList.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        msgScroll.addView(msgList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(msgScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        chipBar = new LinearLayout(this);
        chipBar.setOrientation(LinearLayout.VERTICAL);
        panel.addView(chipBar);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(0, Ui.dp(this, 8), 0, 0);

        ImageView sheetAttach = new ImageView(this);
        sheetAttach.setImageResource(R.drawable.ic_attach);
        sheetAttach.setColorFilter(0xFFD8CBC8);
        sheetAttach.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        sheetAttach.setContentDescription(getString(R.string.ul_attach));
        sheetAttach.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                attachSheet();
            }
        });
        inputRow.addView(sheetAttach, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));

        sheetInput = new EditText(this);
        sheetInput.setHint(R.string.ul_ask);
        sheetInput.setHintTextColor(0xFF9C827C);
        sheetInput.setTextColor(UltronUi.TEXT);
        sheetInput.setTextSize(16f);
        sheetInput.setBackground(UltronUi.round(this, UltronUi.CARD, UltronUi.CARD_STROKE, 24f));
        sheetInput.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        sheetInput.setSingleLine(true);
        sheetInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        sheetInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    sendFromSheet();
                    return true;
                }
                return false;
            }
        });
        inputRow.addView(sheetInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout micHolder = new FrameLayout(this);
        sheetMic = new ImageView(this);
        ImageView mic = sheetMic;
        mic.setImageResource(R.drawable.ic_mic);
        mic.setColorFilter(Color.WHITE);
        mic.setPadding(Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11));
        micHolder.addView(mic, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        micHolder.setBackground(UltronUi.circle(0xFF2A1512, 0xFF6B3328, false, this));
        micHolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listen("sheet");
            }
        });
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42));
        micLp.leftMargin = Ui.dp(this, 8);
        inputRow.addView(micHolder, micLp);

        FrameLayout sendHolder = new FrameLayout(this);
        ImageView send = new ImageView(this);
        send.setImageResource(R.drawable.ic_send);
        send.setColorFilter(Color.WHITE);
        send.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        sendHolder.addView(send, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sendHolder.setBackground(UltronUi.circle(UltronUi.RED, 0, false, this));
        sendHolder.setContentDescription(getString(R.string.ul_send));
        sendHolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendFromSheet();
            }
        });
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42));
        sendLp.leftMargin = Ui.dp(this, 6);
        inputRow.addView(sendHolder, sendLp);
        panel.addView(inputRow);

        int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.82f);
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height, Gravity.BOTTOM);
        sheetLayer.addView(panel, panelLp);
        root.addView(sheetLayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private TextView sheetTab(LinearLayout header, LinearLayout tabs, String text, final int index) {
        final TextView tab = UltronUi.word(this, text, 15f, UltronUi.DIM, false);
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(Ui.dp(this, 16), Ui.dp(this, 11), Ui.dp(this, 16), Ui.dp(this, 11));
        tab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sheetTab = index;
                selectedMsg = -1;
                refreshSheet();
            }
        });
        tabs.addView(tab);
        return tab;
    }

    private void showSheet(int tab) {
        sheetTab = tab;
        sheetOpen = true;
        sheetLayer.setVisibility(View.VISIBLE);
        refreshSheet();
    }

    private void closeSheet() {
        sheetOpen = false;
        selectedMsg = -1;
        sheetLayer.setVisibility(View.GONE);
    }

    private void pickChat() {
        final List<AiChats.Chat> list = AiChats.all(this);
        String[] titles = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
            titles[i] = list.get(i).title;
        }
        Menus.sheet(this, getString(R.string.ul_tab_chat), titles, AiChats.currentIndex(this),
                new Menus.Choice() {
                    @Override
                    public void picked(int index) {
                        AiChats.setCurrent(AiHomeActivity.this, index);
                        selectedMsg = -1;
                        refreshSheet();
                    }
                });
    }

    private void styleTab(TextView tab, boolean on) {
        tab.setTextColor(on ? UltronUi.PILL_TEXT : UltronUi.DIM);
        tab.setTypeface(on ? android.graphics.Typeface.DEFAULT_BOLD
                : android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
        tab.setBackground(on ? UltronUi.round(this, UltronUi.PILL, UltronUi.PILL, 20f) : null);
    }

    private void refreshSheet() {
        if (sheetLayer == null) {
            return;
        }
        styleTab(tabChat, sheetTab == 0);
        styleTab(tabActivity, sheetTab == 1);
        chatTitle.setText(AiChats.current(this).title + "  \u25BE");
        selectorRow.setVisibility(sheetTab == 0 ? View.VISIBLE : View.GONE);
        buildChipBar();
        buildSelBar();

        msgList.removeAllViews();
        if (sheetTab == 0) {
            fillChat();
        } else {
            fillActivity();
        }
        msgScroll.post(new Runnable() {
            @Override
            public void run() {
                msgScroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private void buildChipBar() {
        if (chipBar == null) {
            return;
        }
        chipBar.removeAllViews();
        if (attachImage.length() > 0) {
            TextView chip = UltronUi.word(this,
                    getString(R.string.ul_attached) + "  \u00B7  " + getString(R.string.ul_attach_remove),
                    13f, 0xFFF4ECE6, false);
            chip.setBackground(UltronUi.round(this, 0xFF2A1713, 0xFF5A2A1E, 14f));
            chip.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    attachImage = "";
                    updateAttachChip();
                }
            });
            chipBar.addView(chip);
        }
        if (replyQuote.length() > 0) {
            TextView chip = UltronUi.word(this, getString(R.string.ul_replying, replyQuote),
                    13f, 0xFFE8DEDA, false);
            chip.setSingleLine(true);
            chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setBackground(UltronUi.round(this, 0xFF2A1713, 0xFF5A2A1E, 14f));
            chip.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    replyQuote = "";
                    refreshSheet();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 6);
            chipBar.addView(chip, lp);
        }
    }

    private void buildSelBar() {
        if (selBar == null) {
            return;
        }
        selBar.removeAllViews();
        boolean show = sheetTab == 0 && selectedMsg >= 0 && selectedMsg < AiChats.currentMessages(this).size();
        selBar.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            return;
        }
        final int index = selectedMsg;
        selBar.addView(selButton(getString(R.string.ul_reply), new Runnable() {
            @Override
            public void run() {
                replyTo(index);
            }
        }));
        selBar.addView(selButton(getString(R.string.ul_copy), new Runnable() {
            @Override
            public void run() {
                copyMessage(index);
            }
        }));
        selBar.addView(selButton(getString(R.string.ul_react), new Runnable() {
            @Override
            public void run() {
                reactTo(index);
            }
        }));
        selBar.addView(selButton(getString(R.string.ul_delete_msg), new Runnable() {
            @Override
            public void run() {
                AiChats.removeCurrentMessage(AiHomeActivity.this, index);
                selectedMsg = -1;
                refreshSheet();
            }
        }));
        selBar.addView(selButton("\u2715", new Runnable() {
            @Override
            public void run() {
                selectedMsg = -1;
                refreshSheet();
            }
        }));
    }

    private TextView selButton(String label, final Runnable action) {
        TextView view = UltronUi.word(this, label, 13f, 0xFFF4ECE6, false);
        view.setBackground(UltronUi.round(this, 0xFF2A1713, 0xFF5A2A1E, 14f));
        view.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(this, 6);
        view.setLayoutParams(lp);
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        return view;
    }

    private void replyTo(int index) {
        List<AiChat.Msg> list = AiChats.currentMessages(this);
        if (index < 0 || index >= list.size()) {
            return;
        }
        String quote = list.get(index).content.trim().replace('\n', ' ');
        if (quote.length() > 90) {
            quote = quote.substring(0, 90) + "\u2026";
        }
        replyQuote = quote;
        selectedMsg = -1;
        refreshSheet();
        if (sheetInput != null) {
            sheetInput.requestFocus();
        }
    }

    private void copyMessage(int index) {
        List<AiChat.Msg> list = AiChats.currentMessages(this);
        if (index < 0 || index >= list.size()) {
            return;
        }
        try {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("message", list.get(index).content));
                Toast.makeText(this, R.string.ul_copied, Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            // Clipboard not available.
        }
        selectedMsg = -1;
        refreshSheet();
    }

    private void reactTo(final int index) {
        final String[] emojis = {"\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDD25"};
        Pop sheet = Pop.of(this).heading(getString(R.string.ul_react));
        for (final String emoji : emojis) {
            sheet.action(emoji, UltronUi.TEXT, new Runnable() {
                @Override
                public void run() {
                    AiChats.reactCurrent(AiHomeActivity.this, index, emoji);
                    selectedMsg = -1;
                    refreshSheet();
                }
            });
        }
        sheet.action(getString(R.string.ul_react_remove), UltronUi.DIM, new Runnable() {
            @Override
            public void run() {
                AiChats.reactCurrent(AiHomeActivity.this, index, "");
                selectedMsg = -1;
                refreshSheet();
            }
        });
        sheet.action(getString(R.string.ul_cancel), UltronUi.DIM, null);
        sheet.show();
    }

    private void fillChat() {
        List<AiChat.Msg> history = AiChats.currentMessages(this);
        if (selectedMsg >= history.size()) {
            selectedMsg = -1;
        }
        if (history.isEmpty() && !sending) {
            msgList.addView(centeredNote(getString(R.string.ul_chat_empty)));
            return;
        }
        for (int i = 0; i < history.size(); i++) {
            AiChat.Msg msg = history.get(i);
            msgList.addView(bubble(msg, "user".equals(msg.role), i));
        }
        if (sending) {
            msgList.addView(bubble(new AiChat.Msg("assistant", getString(R.string.ul_thinking)), false, -1));
        }
    }

    private void fillActivity() {
        List<String> lines = AiChats.activity(this);
        if (lines.isEmpty()) {
            msgList.addView(centeredNote(getString(R.string.ul_activity_empty)));
            return;
        }
        for (String line : lines) {
            TextView item = UltronUi.word(this, line, 14f, 0xFFEDE2DF, false);
            item.setBackground(UltronUi.round(this, UltronUi.CARD, UltronUi.CARD_STROKE, 16f));
            item.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Ui.dp(this, 8);
            msgList.addView(item, lp);
        }
    }

    private TextView centeredNote(String text) {
        TextView note = UltronUi.word(this, text, 15f, UltronUi.DIM, false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(Ui.dp(this, 20), Ui.dp(this, 70), Ui.dp(this, 20), Ui.dp(this, 20));
        return note;
    }

    private View bubble(final AiChat.Msg msg, boolean mine, final int index) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(mine ? Gravity.END : Gravity.START);
        row.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        boolean selected = index >= 0 && index == selectedMsg;
        if (selected) {
            box.setBackground(UltronUi.round(this, 0xFF3A1A12, 0xFFFF8E92, 18f));
        } else {
            box.setBackground(mine
                    ? UltronUi.round(this, 0xFF4A1510, 0xFF7A2C21, 18f)
                    : UltronUi.round(this, UltronUi.CARD, UltronUi.CARD_STROKE, 18f));
        }
        box.setPadding(Ui.dp(this, 13), Ui.dp(this, 9), Ui.dp(this, 13), Ui.dp(this, 9));

        int maxWidth = (int) (getResources().getDisplayMetrics().widthPixels * 0.75f);
        if (msg.hasAudio()) {
            LinearLayout voice = new LinearLayout(this);
            voice.setOrientation(LinearLayout.HORIZONTAL);
            voice.setGravity(Gravity.CENTER_VERTICAL);
            voice.addView(UltronUi.word(this, "\uD83C\uDFA4  " + getString(R.string.ul_voice_message),
                    15.5f, UltronUi.TEXT, false));
            final File wav = new File(msg.audio);
            if (wav.isFile()) {
                TextView play = UltronUi.word(this, "\u25B6 " + getString(R.string.ul_voice_play),
                        13f, 0xFFFF8E92, true);
                play.setPadding(Ui.dp(this, 12), Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2));
                play.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        playWav(wav);
                    }
                });
                voice.addView(play);
            }
            box.addView(voice);
        }
        if (msg.hasImage()) {
            File file = new File(msg.image);
            if (file.isFile()) {
                ImageView picture = new ImageView(this);
                picture.setAdjustViewBounds(true);
                picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
                picture.setMaxWidth(maxWidth - Ui.dp(this, 26));
                picture.setMaxHeight(Ui.dp(this, 220));
                picture.setBackground(UltronUi.round(this, 0xFF1A0F0D, UltronUi.CARD_STROKE, 12f));
                picture.setImageBitmap(decodeSmall(file, 640));
                box.addView(picture);
            }
        }
        if (msg.content.length() > 0 && !(msg.hasImage() && "user".equals(msg.role)
                && msg.content.equals(getString(R.string.ul_photo_message)))) {
            TextView view = UltronUi.word(this, msg.content, 15.5f, UltronUi.TEXT, false);
            view.setMaxWidth(maxWidth);
            view.setTextIsSelectable(false);
            if (msg.hasImage()) {
                view.setPadding(0, Ui.dp(this, 6), 0, 0);
            }
            box.addView(view);
        }
        if (msg.react != null && msg.react.length() > 0) {
            TextView badge = UltronUi.word(this, msg.react, 13f, 0xFFF4ECE6, false);
            badge.setPadding(0, Ui.dp(this, 4), 0, 0);
            box.addView(badge);
        }
        if (index >= 0) {
            box.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    selectedMsg = selectedMsg == index ? -1 : index;
                    refreshSheet();
                    return true;
                }
            });
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (selectedMsg >= 0) {
                        selectedMsg = selectedMsg == index ? -1 : index;
                        refreshSheet();
                    }
                }
            });
        }
        row.addView(box, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private Bitmap decodeSmall(File file, int maxSide) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int sample = 1;
            while (bounds.outWidth / sample > maxSide * 2 || bounds.outHeight / sample > maxSide * 2) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        } catch (Exception e) {
            return null;
        }
    }

    private void sendFromSheet() {
        sendText(sheetInput.getText().toString());
    }

    private void sendText(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.length() == 0 && attachImage.length() == 0) {
            return;
        }
        if (sending) {
            return;
        }
        if (replyQuote.length() > 0 && text.length() > 0) {
            text = getString(R.string.ul_reply_prefix, replyQuote) + "\n" + text;
        }
        if (!sheetOpen || sheetTab != 0) {
            showSheet(0);
        }
        sending = true;
        final String image = attachImage;
        attachImage = "";
        replyQuote = "";
        selectedMsg = -1;
        askInput.setText("");
        sheetInput.setText("");
        updateAttachChip();
        AiChat.send(this, text, image, new AiChat.Listener() {
            @Override
            public void onReply(final String reply) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        sending = false;
                        if (!isFinishing()) {
                            refreshSheet();
                            speak(reply);
                        }
                    }
                });
            }
        });
        refreshSheet();
    }
}
