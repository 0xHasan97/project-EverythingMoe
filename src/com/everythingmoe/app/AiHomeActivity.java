package com.everythingmoe.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.RecognizerIntent;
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

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * The Ultron home: a red orb on black, "Tap the core to talk", the greeting, the two
 * quick chips, the Ask Ultron bar and the chat sheet (Chat, Activity, My PC).
 */
public class AiHomeActivity extends Activity {

    private static final int REQ_MIC = 711;
    private static final int REQ_SPEECH = 712;

    private FrameLayout root;
    private LinearLayout homeLayer;
    private FrameLayout sheetLayer;
    private OrbView orb;
    private TextView stateLabel;
    private TextView greeting;
    private TextView hint;
    private LinearLayout chipPilot;
    private EditText askInput;

    private TextView tabChat;
    private TextView tabActivity;
    private TextView tabPc;
    private TextView chatTitle;
    private LinearLayout selectorRow;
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
    }

    @Override
    protected void onDestroy() {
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
        top.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 4));

        LinearLayout brandBlock = new LinearLayout(this);
        brandBlock.setOrientation(LinearLayout.VERTICAL);
        TextView brand = UltronUi.word(this, getString(R.string.ul_brand), 17f, UltronUi.TEXT, true);
        brand.setLetterSpacing(0.22f);
        brandBlock.addView(brand);
        stateLabel = UltronUi.word(this, "", 12f, UltronUi.DIM, false);
        stateLabel.setPadding(0, Ui.dp(this, 4), 0, 0);
        brandBlock.addView(stateLabel);
        top.addView(brandBlock, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView mode = new ImageView(this);
        mode.setImageResource(R.drawable.ic_agent);
        mode.setColorFilter(0xFFF4ECE6);
        mode.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        mode.setContentDescription(getString(R.string.ul_look_theme));
        mode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int base = tempLook < 0 ? AiConfig.look(AiHomeActivity.this) : tempLook;
                tempLook = (base + 1) % 3;
                orb.setLook(tempLook);
                int[] names = {R.string.ul_look_neural, R.string.ul_look_web, R.string.ul_look_humanoid};
                Toast.makeText(AiHomeActivity.this,
                        getString(R.string.ul_look_now, getString(names[tempLook])),
                        Toast.LENGTH_SHORT).show();
            }
        });
        top.addView(mode, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));

        ImageView chats = new ImageView(this);
        chats.setImageResource(R.drawable.ic_chat);
        chats.setColorFilter(0xFFF4ECE6);
        chats.setPadding(Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11));
        chats.setContentDescription(getString(R.string.ul_tab_chat));
        chats.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSheet(0);
            }
        });
        top.addView(chats, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));

        ImageView tune = new ImageView(this);
        tune.setImageResource(R.drawable.ic_tune);
        tune.setColorFilter(0xFFF4ECE6);
        tune.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        tune.setContentDescription(getString(R.string.ul_settings));
        tune.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(AiHomeActivity.this, AiManagerActivity.class));
            }
        });
        top.addView(tune, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));
        homeLayer.addView(top);

        orb = new OrbView(this);
        orb.setContentDescription(getString(R.string.ul_tap_core));
        orb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listen("home");
            }
        });
        homeLayer.addView(orb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView tap = UltronUi.word(this, getString(R.string.ul_tap_core), 13.5f, UltronUi.DIM, false);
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

        // Ask Ultron bar
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable barBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF240D08, 0xFF5A1A0E});
        barBg.setCornerRadius(Ui.dp(this, 30));
        barBg.setStroke(Math.max(1, Ui.dp(this, 1)), 0xFF5A2A1E);
        bar.setBackground(barBg);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));

        ImageView cam = new ImageView(this);
        cam.setImageResource(R.drawable.ic_camera);
        cam.setColorFilter(0xFFF4ECE6);
        cam.setPadding(Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11));
        cam.setContentDescription(getString(R.string.ul_chip_see));
        cam.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openCamera();
            }
        });
        bar.addView(cam, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

        ImageView pilot = new ImageView(this);
        pilot.setImageResource(R.drawable.ic_agent);
        pilot.setColorFilter(0xFFF4ECE6);
        pilot.setPadding(Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11), Ui.dp(this, 11));
        pilot.setContentDescription(getString(R.string.ul_chip_pilot));
        pilot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPilot();
            }
        });
        bar.addView(pilot, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

        askInput = new EditText(this);
        askInput.setHint(R.string.ul_ask);
        askInput.setHintTextColor(0xFFD9B9B2);
        askInput.setTextColor(UltronUi.TEXT);
        askInput.setTextSize(18f);
        askInput.setBackground(null);
        askInput.setSingleLine(true);
        askInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        askInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        askInput.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        askInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEND
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN)) {
                    String text = askInput.getText().toString().trim();
                    askInput.setText("");
                    sendText(text);
                    return true;
                }
                return false;
            }
        });
        bar.addView(askInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout micHolder = new FrameLayout(this);
        ImageView mic = new ImageView(this);
        mic.setImageResource(R.drawable.ic_mic);
        mic.setColorFilter(Color.WHITE);
        mic.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        micHolder.addView(mic, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        micHolder.setBackground(UltronUi.circle(UltronUi.RED, 0, false, this));
        micHolder.setContentDescription(getString(R.string.ul_tap_core));
        micHolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listen("home");
            }
        });
        bar.addView(micHolder, new LinearLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)));

        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.setMargins(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 16));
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
        boolean linked = AiKeys.pcLinked(this);
        stateLabel.setText("\u25CB " + getString(linked ? R.string.ul_linked : R.string.ul_standalone));
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        int res = hour < 12 ? R.string.ul_good_morning
                : hour < 17 ? R.string.ul_good_afternoon : R.string.ul_good_evening;
        greeting.setText(getString(res, AiConfig.callName(this)));
        if (!AiConfig.configured(this)) {
            hint.setText(R.string.ul_hint_no_key);
        } else if (PilotService.connected()) {
            hint.setText(R.string.ul_hint_pilot);
        } else {
            hint.setText(R.string.ul_hint_ready);
        }
        chipPilot.setVisibility(PilotService.connected() ? View.VISIBLE : View.GONE);
        orb.setColour(AiConfig.colourValue(this));
        orb.setLook(tempLook < 0 ? AiConfig.look(this) : tempLook);
    }

    private void openCamera() {
        try {
            startActivity(new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.ul_camera_missing, Toast.LENGTH_SHORT).show();
        }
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

    private void speak(String text) {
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
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        startSpeech();
    }

    private void startSpeech() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.ul_listening));
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, AiConfig.languageTag(this));
        try {
            startActivityForResult(intent, REQ_SPEECH);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.ul_mic_missing, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startSpeech();
            } else {
                Toast.makeText(this, R.string.ul_mic_permission, Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SPEECH && resultCode == RESULT_OK && data != null) {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && results.size() > 0) {
                String text = results.get(0);
                if (text != null && text.trim().length() > 0) {
                    sendText(text.trim());
                }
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
        tabPc = sheetTab(header, tabs, getString(R.string.ul_tab_pc), 2);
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
                refreshSheet();
            }
        });
        selector.addView(add, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        panel.addView(selector);

        msgScroll = new ScrollView(this);
        msgScroll.setVerticalScrollBarEnabled(false);
        msgList = new LinearLayout(this);
        msgList.setOrientation(LinearLayout.VERTICAL);
        msgList.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        msgScroll.addView(msgList, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(msgScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(0, Ui.dp(this, 8), 0, 0);

        sheetInput = new EditText(this);
        sheetInput.setHint(R.string.ul_ask);
        sheetInput.setHintTextColor(0xFF9C827C);
        sheetInput.setTextColor(UltronUi.TEXT);
        sheetInput.setTextSize(16f);
        sheetInput.setBackground(UltronUi.round(this, UltronUi.CARD, UltronUi.CARD_STROKE, 24f));
        sheetInput.setPadding(Ui.dp(this, 18), Ui.dp(this, 13), Ui.dp(this, 18), Ui.dp(this, 13));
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
        ImageView mic = new ImageView(this);
        mic.setImageResource(R.drawable.ic_mic);
        mic.setColorFilter(Color.WHITE);
        mic.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        micHolder.addView(mic, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        micHolder.setBackground(UltronUi.circle(UltronUi.RED, 0, false, this));
        micHolder.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listen("sheet");
            }
        });
        LinearLayout.LayoutParams micLp = new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46));
        micLp.leftMargin = Ui.dp(this, 10);
        inputRow.addView(micHolder, micLp);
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
                        refreshSheet();
                    }
                });
    }

    private void styleTab(TextView tab, boolean on) {
        tab.setTextColor(on ? UltronUi.PILL_TEXT : UltronUi.DIM);
        tab.setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.create("sans-serif", Typeface.NORMAL));
        tab.setBackground(on ? UltronUi.round(this, UltronUi.PILL, UltronUi.PILL, 20f) : null);
    }

    private void refreshSheet() {
        styleTab(tabChat, sheetTab == 0);
        styleTab(tabActivity, sheetTab == 1);
        styleTab(tabPc, sheetTab == 2);
        chatTitle.setText(AiChats.current(this).title + "  \u25BE");
        selectorRow.setVisibility(sheetTab == 0 ? View.VISIBLE : View.GONE);

        msgList.removeAllViews();
        if (sheetTab == 0) {
            fillChat();
        } else if (sheetTab == 1) {
            fillActivity();
        } else {
            fillPc();
        }
        msgScroll.post(new Runnable() {
            @Override
            public void run() {
                msgScroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private void fillChat() {
        List<AiChat.Msg> history = AiChats.currentMessages(this);
        if (history.isEmpty() && !sending) {
            msgList.addView(centeredNote(getString(R.string.ul_chat_empty)));
            return;
        }
        for (AiChat.Msg msg : history) {
            msgList.addView(bubble(msg.content, "user".equals(msg.role)));
        }
        if (sending) {
            msgList.addView(bubble(getString(R.string.ul_thinking), false));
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

    private void fillPc() {
        boolean linked = AiKeys.pcLinked(this);
        LinearLayout card = UltronUi.card(this);
        final LinearLayout row = UltronUi.listRow(this,
                R.drawable.ic_pc, getString(R.string.ul_your_pc),
                getString(linked ? R.string.ul_linked : R.string.ul_pc_not_linked), true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(AiHomeActivity.this, AiSettingsActivity.class)
                        .putExtra(AiSettingsActivity.EXTRA_PAGE, AiSettingsActivity.PAGE_PC));
            }
        });
        card.addView(row);
        msgList.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        msgList.addView(centeredNote(getString(R.string.ul_pc_off_note)));
    }

    private TextView centeredNote(String text) {
        TextView note = UltronUi.word(this, text, 15f, UltronUi.DIM, false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(Ui.dp(this, 20), Ui.dp(this, 70), Ui.dp(this, 20), Ui.dp(this, 20));
        return note;
    }

    private View bubble(String text, boolean mine) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(mine ? Gravity.END : Gravity.START);
        TextView view = UltronUi.word(this, text, 15.5f, UltronUi.TEXT, false);
        view.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.78f));
        view.setBackground(mine
                ? UltronUi.round(this, 0xFF4A1510, 0xFF7A2C21, 18f)
                : UltronUi.round(this, UltronUi.CARD, UltronUi.CARD_STROKE, 18f));
        view.setPadding(Ui.dp(this, 15), Ui.dp(this, 11), Ui.dp(this, 15), Ui.dp(this, 11));
        view.setTextIsSelectable(true);
        row.addView(view);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 4);
        lp.bottomMargin = Ui.dp(this, 4);
        row.setLayoutParams(lp);
        return row;
    }

    private void sendFromSheet() {
        String text = sheetInput.getText().toString().trim();
        sheetInput.setText("");
        sendText(text);
    }

    private void sendText(String raw) {
        final String text = raw == null ? "" : raw.trim();
        if (text.length() == 0 || sending) {
            return;
        }
        if (!sheetOpen || sheetTab != 0) {
            showSheet(0);
        }
        sending = true;
        askInput.setText("");
        sheetInput.setText("");
        AiChat.send(this, text, new AiChat.Listener() {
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

    // ---------------------------------------------------------------- orb

    /** Draws the chosen look (neural orb, web orb or humanoid) in the chosen colour. */
    private static final class OrbView extends View {

        private int colour = UltronUi.RED;
        private int look = 0;
        private float phase;
        private boolean animating;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] angles = new float[150];
        private final float[] rads = new float[150];
        private final float[] sizes = new float[150];
        private final float[] speeds = new float[150];

        OrbView(Activity context) {
            super(context);
            Random random = new Random(7);
            for (int i = 0; i < angles.length; i++) {
                angles[i] = random.nextFloat() * 6.2832f;
                rads[i] = random.nextFloat();
                sizes[i] = 1.1f + random.nextFloat() * 2.6f;
                speeds[i] = 0.4f + random.nextFloat() * 1.8f;
            }
        }

        void setColour(int value) {
            colour = value;
            invalidate();
        }

        void setLook(int value) {
            look = value;
            invalidate();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            animating = true;
            postInvalidateOnAnimation();
        }

        @Override
        protected void onDetachedFromWindow() {
            animating = false;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w == 0 || h == 0) {
                return;
            }
            float cx = w / 2f;
            float cy = h / 2f + Ui.dp(getContext(), 6);
            float ring = Math.min(w, h) * 0.43f;
            float centreR = ring * 0.58f;

            // Soft halo behind everything.
            paint.setShader(new RadialGradient(cx, cy, centreR * 1.35f,
                    new int[]{withAlpha(colour, 0.22f), withAlpha(colour, 0.05f), Color.TRANSPARENT},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(cx, cy, centreR * 1.35f, paint);
            paint.setShader(null);

            // Dashed ring.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, Ui.dp(getContext(), 2)));
            paint.setColor(withAlpha(colour, 0.62f));
            int dashes = 64;
            for (int i = 0; i < dashes; i++) {
                double a = Math.toRadians(i * (360.0 / dashes) + phase * 5);
                float ca = (float) Math.cos(a);
                float sa = (float) Math.sin(a);
                canvas.drawLine(cx + ca * ring * 0.985f, cy + sa * ring * 0.985f,
                        cx + ca * ring * 1.02f, cy + sa * ring * 1.02f, paint);
            }

            if (look == 1) {
                drawWeb(canvas, cx, cy, centreR);
            } else if (look == 2) {
                drawHumanoid(canvas, cx, cy, centreR);
            } else {
                drawNeural(canvas, cx, cy, centreR);
            }
            if (animating && isShown()) {
                phase += 0.022f;
                postInvalidateOnAnimation();
            }
        }

        private void drawNeural(Canvas canvas, float cx, float cy, float r) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(cx, cy, r * 0.82f,
                    new int[]{withAlpha(colour, 0.95f), withAlpha(colour, 0.55f),
                            withAlpha(colour, 0.0f)},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r * 0.82f, paint);
            paint.setShader(null);

            float scale = Ui.dp(getContext(), 1);
            for (int i = 0; i < angles.length; i++) {
                float wobble = (float) Math.sin(phase * speeds[i] + angles[i]);
                float dist = r * (0.12f + 0.78f * rads[i] * (0.86f + 0.14f * wobble));
                double a = angles[i] + 0.16f * Math.sin(phase * 0.7f * speeds[i] + angles[i] * 2f);
                float x = cx + (float) Math.cos(a) * dist;
                float y = cy + (float) Math.sin(a) * dist * 0.94f;
                paint.setColor(withAlpha(colour, 0.35f + 0.5f * rads[i] * (0.5f + 0.5f * wobble)));
                canvas.drawCircle(x, y, sizes[i] * scale * 0.72f, paint);
            }
            // Bright core.
            paint.setColor(Color.argb(210, 255, 190, 180));
            canvas.drawCircle(cx, cy, r * 0.07f, paint);
        }

        private void drawWeb(Canvas canvas, float cx, float cy, float r) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, Ui.dp(getContext(), 1.4f)));
            paint.setColor(withAlpha(colour, 0.8f));
            canvas.drawCircle(cx, cy, r * 0.42f, paint);
            paint.setColor(withAlpha(colour, 0.5f));
            canvas.drawCircle(cx, cy, r * 0.68f, paint);
            canvas.drawCircle(cx, cy, r * 0.88f, paint);
            for (int i = 0; i < 12; i++) {
                double a = Math.toRadians(i * 30 + phase * 6);
                float ca = (float) Math.cos(a);
                float sa = (float) Math.sin(a);
                paint.setColor(withAlpha(colour, 0.38f));
                canvas.drawLine(cx, cy, cx + ca * r * 0.88f, cy + sa * r * 0.88f, paint);
                paint.setColor(withAlpha(colour, 0.55f));
                canvas.drawLine(cx + ca * r * 0.42f, cy + sa * r * 0.42f,
                        cx + ca * r * 0.88f, cy + sa * r * 0.88f, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(colour, 0.95f));
            canvas.drawCircle(cx, cy, r * 0.12f, paint);
        }

        private void drawHumanoid(Canvas canvas, float cx, float cy, float r) {
            float head = r * 0.17f;
            float headY = cy - r * 0.5f;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(cx, headY, head * 1.8f,
                    new int[]{withAlpha(colour, 0.95f), withAlpha(colour, 0.3f), Color.TRANSPARENT},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, headY, head * 1.8f, paint);
            paint.setShader(null);
            paint.setColor(withAlpha(colour, 0.92f));
            canvas.drawCircle(cx, headY, head, paint);

            Path body = new Path();
            body.moveTo(cx - r * 0.08f, headY + head * 0.9f);
            body.lineTo(cx - r * 0.52f, headY + head * 2.1f);
            body.lineTo(cx - r * 0.62f, cy + r * 0.68f);
            body.lineTo(cx + r * 0.62f, cy + r * 0.68f);
            body.lineTo(cx + r * 0.52f, headY + head * 2.1f);
            body.lineTo(cx + r * 0.08f, headY + head * 0.9f);
            body.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(colour, 0.34f));
            canvas.drawPath(body, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, Ui.dp(getContext(), 1.6f)));
            paint.setColor(withAlpha(colour, 0.85f));
            canvas.drawPath(body, paint);
            for (int i = 1; i < 7; i++) {
                float y = headY + head * 2.1f + (cy + r * 0.68f - headY - head * 2.1f) * i / 7f;
                paint.setColor(withAlpha(colour, 0.28f));
                canvas.drawLine(cx - r * 0.5f, y, cx + r * 0.5f, y, paint);
            }
        }

        private int withAlpha(int value, float alpha) {
            return Color.argb(Math.round(Math.max(0f, Math.min(1f, alpha)) * 255f),
                    Color.red(value), Color.green(value), Color.blue(value));
        }
    }
}
