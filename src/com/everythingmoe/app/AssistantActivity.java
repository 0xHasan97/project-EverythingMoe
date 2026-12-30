package com.everythingmoe.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.hardware.camera2.CameraManager;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;

/** Quick phone actions, a small voice/text assistant and LAN tools (Wake on LAN, scan). */
public class AssistantActivity extends Activity {

    private static final int REQ_SPEECH = 41;

    private LinearLayout content;
    private int paintedTheme;

    private Switch torchSwitch;
    private boolean settingTorch;
    private CameraManager.TorchCallback torchCallback;
    private TextView batteryValue;
    private TextView volumeValue;
    private EditText minutes;
    private EditText alarmTime;
    private TextView timerStatus;
    private EditText command;
    private TextView commandStatus;
    private EditText mac;
    private TextView ipValue;
    private TextView wakeStatus;
    private TextView scanStatus;
    private TextView scanResults;

    private TextToSpeech tts;
    private boolean ttsReady;
    private boolean scanning;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Themes.apply(this);
        paintedTheme = Themes.stamp(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background(this));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 8));
        TextView back = Ui.label(this, R.string.lbl_sym_2190, 22f, Ui.TEXT, false);
        back.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(Ui.label(this, R.string.assistant_title, 20f, Ui.TEXT, true));
        titles.addView(Ui.label(this, R.string.assistant_sub, 11f, Ui.TEXT_DIM, false));
        bar.addView(titles);
        root.addView(bar);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 16), Ui.dp(this, 0), Ui.dp(this, 16), Ui.dp(this, 28));
        scroll.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        SystemBars.install(this, root);
        build();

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
    protected void onResume() {
        super.onResume();
        if (paintedTheme != Themes.stamp(this)) {
            recreate();
            return;
        }
        refreshState();
        watchTorch(true);
    }

    @Override
    protected void onPause() {
        super.onPause();
        watchTorch(false);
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
            tts = null;
            ttsReady = false;
        }
        super.onDestroy();
    }

    private void refreshState() {
        if (torchSwitch != null) {
            settingTorch = true;
            torchSwitch.setEnabled(QuickActions.hasTorch(this));
            settingTorch = false;
        }
        int percent = QuickActions.batteryPercent(this);
        if (batteryValue != null) {
            if (percent < 0) {
                batteryValue.setText(R.string.assistant_unknown);
            } else {
                batteryValue.setText(getString(QuickActions.charging(this)
                        ? R.string.assistant_battery_charging
                        : R.string.assistant_battery_on, percent));
            }
        }
        updateVolume();
        String ip = NetTools.localIpv4();
        if (ipValue != null) {
            ipValue.setText(ip == null ? getString(R.string.assistant_ip_unknown) : ip);
        }
    }

    private void updateVolume() {
        if (volumeValue != null) {
            volumeValue.setText(getString(R.string.assistant_volume_now,
                    QuickActions.mediaVolume(this), QuickActions.mediaMax(this)));
        }
    }

    private void watchTorch(boolean on) {
        CameraManager manager = (CameraManager) getSystemService(CAMERA_SERVICE);
        if (manager == null) {
            return;
        }
        if (on) {
            if (torchCallback != null) {
                return;
            }
            torchCallback = new CameraManager.TorchCallback() {
                @Override
                public void onTorchModeChanged(String cameraId, boolean enabled) {
                    if (torchSwitch == null) {
                        return;
                    }
                    settingTorch = true;
                    torchSwitch.setChecked(enabled);
                    settingTorch = false;
                }
            };
            try {
                manager.registerTorchCallback(torchCallback, null);
            } catch (Exception e) {
                torchCallback = null;
            }
        } else if (torchCallback != null) {
            try {
                manager.unregisterTorchCallback(torchCallback);
            } catch (Exception e) {
                // Already unregistered.
            }
            torchCallback = null;
        }
    }

    private void build() {
        addActions();
        addTimers();
        addAssistant();
        addNetwork();
    }

    private void addActions() {
        section(getString(R.string.assistant_actions_section));
        LinearLayout card = card();

        LinearLayout torchRow = row(getString(R.string.assistant_torch));
        torchSwitch = new Switch(this);
        torchSwitch.setShowText(false);
        Ui.styleSwitch(torchSwitch);
        torchSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (settingTorch) {
                    return;
                }
                if (isChecked && !QuickActions.hasTorch(AssistantActivity.this)) {
                    settingTorch = true;
                    buttonView.setChecked(false);
                    settingTorch = false;
                    return;
                }
                QuickActions.setTorch(AssistantActivity.this, isChecked);
            }
        });
        torchRow.addView(torchSwitch);
        card.addView(torchRow);

        LinearLayout batteryRow = row(getString(R.string.assistant_battery));
        batteryValue = value("");
        batteryRow.addView(batteryValue);
        card.addView(batteryRow);

        LinearLayout volumeRow = row(getString(R.string.assistant_volume));
        volumeValue = value("");
        volumeRow.addView(volumeValue);
        TextView minus = button(getString(R.string.assistant_minus), false);
        minus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                QuickActions.stepVolume(AssistantActivity.this, -1);
                updateVolume();
            }
        });
        TextView plus = button(getString(R.string.assistant_plus), false);
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                QuickActions.stepVolume(AssistantActivity.this, 1);
                updateVolume();
            }
        });
        volumeRow.addView(minus, slot(6));
        volumeRow.addView(plus, slot(6));
        card.addView(volumeRow);
    }

    private void addTimers() {
        section(getString(R.string.assistant_timers_section));
        LinearLayout card = card();

        LinearLayout timerRow = new LinearLayout(this);
        timerRow.setOrientation(LinearLayout.HORIZONTAL);
        timerRow.setGravity(Gravity.CENTER_VERTICAL);
        timerRow.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        minutes = field(getString(R.string.assistant_minutes_hint),
                InputType.TYPE_CLASS_NUMBER, EditorInfo.IME_ACTION_DONE);
        minutes.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                    setTimerFromField();
                    return true;
                }
                return false;
            }
        });
        timerRow.addView(minutes, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView timerButton = button(getString(R.string.assistant_set_timer), true);
        timerButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTimerFromField();
            }
        });
        timerRow.addView(timerButton, slot(10));
        card.addView(timerRow);

        LinearLayout alarmRow = new LinearLayout(this);
        alarmRow.setOrientation(LinearLayout.HORIZONTAL);
        alarmRow.setGravity(Gravity.CENTER_VERTICAL);
        alarmRow.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        alarmTime = field(getString(R.string.assistant_alarm_hint),
                InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_GO);
        alarmTime.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    setAlarmFromField();
                    return true;
                }
                return false;
            }
        });
        alarmRow.addView(alarmTime, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView alarmButton = button(getString(R.string.assistant_set_alarm), true);
        alarmButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setAlarmFromField();
            }
        });
        alarmRow.addView(alarmButton, slot(10));
        card.addView(alarmRow);

        timerStatus = Ui.label(this, R.string.lbl_sym_blank, 12f, Ui.TEXT_DIM, false);
        timerStatus.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        card.addView(timerStatus);
    }

    private void addAssistant() {
        section(getString(R.string.assistant_assistant_section));
        LinearLayout card = card();
        command = field(getString(R.string.assistant_command_hint),
                InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_GO);
        command.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    runCommandFromField();
                    return true;
                }
                return false;
            }
        });
        LinearLayout.LayoutParams fieldLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fieldLp.topMargin = Ui.dp(this, 8);
        card.addView(command, fieldLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        TextView run = button(getString(R.string.assistant_run), true);
        run.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runCommandFromField();
            }
        });
        TextView speak = button(getString(R.string.assistant_speak), false);
        speak.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listen();
            }
        });
        LinearLayout.LayoutParams runLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        runLp.rightMargin = Ui.dp(this, 8);
        actions.addView(run, runLp);
        actions.addView(speak, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(actions);

        commandStatus = Ui.label(this, R.string.lbl_sym_blank, 13f, Ui.TEXT, false);
        commandStatus.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 4));
        commandStatus.setVisibility(View.GONE);
        card.addView(commandStatus);
    }

    private void addNetwork() {
        section(getString(R.string.assistant_network_section));
        LinearLayout card = card();

        LinearLayout ipRow = row(getString(R.string.assistant_ip));
        ipValue = value("");
        ipRow.addView(ipValue);
        card.addView(ipRow);

        LinearLayout macRow = new LinearLayout(this);
        macRow.setOrientation(LinearLayout.HORIZONTAL);
        macRow.setGravity(Gravity.CENTER_VERTICAL);
        macRow.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        mac = field(getString(R.string.assistant_mac_hint),
                InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_DONE);
        macRow.addView(mac, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView wake = button(getString(R.string.assistant_wake), true);
        wake.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                wakeFromField();
            }
        });
        macRow.addView(wake, slot(10));
        card.addView(macRow);

        wakeStatus = Ui.label(this, R.string.lbl_sym_blank, 12f, Ui.TEXT_DIM, false);
        wakeStatus.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 6));
        card.addView(wakeStatus);

        TextView scan = button(getString(R.string.assistant_scan), false);
        scan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startScan();
            }
        });
        card.addView(scan, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scanStatus = Ui.label(this, R.string.lbl_sym_blank, 12f, Ui.TEXT_DIM, false);
        scanStatus.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 2));
        scanStatus.setVisibility(View.GONE);
        card.addView(scanStatus);
        scanResults = Ui.label(this, R.string.lbl_sym_blank, 13f, Ui.TEXT, false);
        scanResults.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 6));
        scanResults.setVisibility(View.GONE);
        card.addView(scanResults);
    }

    private void setTimerFromField() {
        int mins = parsePositive(minutes.getText().toString());
        if (mins <= 0) {
            timerStatus.setText(R.string.assistant_timer_bad);
            return;
        }
        boolean ok = QuickActions.setTimer(this, mins * 60);
        timerStatus.setText(ok ? getString(R.string.assistant_reply_timer_min, mins)
                : getString(R.string.assistant_timer_fail));
    }

    private void setAlarmFromField() {
        String text = alarmTime.getText().toString().trim();
        Commands.Command parsed = Commands.parse("alarm " + text);
        if (parsed.kind != Commands.Kind.ALARM) {
            timerStatus.setText(R.string.assistant_alarm_bad);
            return;
        }
        int hour = parsed.value / 60;
        int minute = parsed.value % 60;
        boolean ok = QuickActions.setAlarm(this, hour, minute);
        timerStatus.setText(ok ? getString(R.string.assistant_reply_alarm, hour, minute)
                : getString(R.string.assistant_alarm_fail));
    }

    private void wakeFromField() {
        final String clean = Commands.normalizeMac(mac.getText().toString());
        if (clean == null) {
            wakeStatus.setText(R.string.assistant_wake_fail);
            return;
        }
        wakeStatus.setText(R.string.assistant_wake_sending);
        Bg.io(new Runnable() {
            @Override
            public void run() {
                final boolean ok = NetTools.wakeOnLan(AssistantActivity.this, clean);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || wakeStatus == null) {
                            return;
                        }
                        wakeStatus.setText(ok ? getString(R.string.assistant_reply_wake_ok, clean)
                                : getString(R.string.assistant_wake_fail));
                    }
                });
            }
        });
    }

    private void runCommandFromField() {
        runCommand(command.getText().toString());
    }

    private void runCommand(String text) {
        Commands.Command parsed = Commands.parse(text);
        String reply;
        switch (parsed.kind) {
            case TORCH_ON:
            case TORCH_OFF:
            case TORCH_TOGGLE: {
                if (!QuickActions.hasTorch(this)) {
                    reply = getString(R.string.assistant_reply_no_torch);
                    break;
                }
                boolean want = parsed.kind == Commands.Kind.TORCH_ON
                        || (parsed.kind == Commands.Kind.TORCH_TOGGLE
                        && (torchSwitch == null || !torchSwitch.isChecked()));
                QuickActions.setTorch(this, want);
                reply = getString(want ? R.string.assistant_reply_torch_on
                        : R.string.assistant_reply_torch_off);
                break;
            }
            case VOLUME_UP:
            case VOLUME_DOWN: {
                QuickActions.stepVolume(this, parsed.kind == Commands.Kind.VOLUME_UP ? 1 : -1);
                updateVolume();
                reply = getString(R.string.assistant_volume_line,
                        QuickActions.mediaVolume(this), QuickActions.mediaMax(this));
                break;
            }
            case VOLUME_SET: {
                QuickActions.setVolumePercent(this, parsed.value);
                updateVolume();
                reply = getString(R.string.assistant_volume_line,
                        QuickActions.mediaVolume(this), QuickActions.mediaMax(this));
                break;
            }
            case BATTERY: {
                int percent = QuickActions.batteryPercent(this);
                reply = percent < 0 ? getString(R.string.assistant_unknown)
                        : getString(R.string.assistant_reply_battery, percent,
                        getString(QuickActions.charging(this) ? R.string.assistant_charging
                                : R.string.assistant_on_battery));
                break;
            }
            case TIMER: {
                boolean ok = QuickActions.setTimer(this, parsed.value);
                if (!ok) {
                    reply = getString(R.string.assistant_timer_fail);
                } else if (parsed.value < 60) {
                    reply = getString(R.string.assistant_reply_timer_sec, parsed.value);
                } else {
                    int mins = Math.max(1, Math.round(parsed.value / 60f));
                    reply = getString(R.string.assistant_reply_timer_min, mins);
                }
                break;
            }
            case ALARM: {
                int hour = parsed.value / 60;
                int minute = parsed.value % 60;
                boolean ok = QuickActions.setAlarm(this, hour, minute);
                reply = ok ? getString(R.string.assistant_reply_alarm, hour, minute)
                        : getString(R.string.assistant_alarm_fail);
                break;
            }
            case OPEN_APP: {
                String opened = QuickActions.openApp(this, parsed.text);
                reply = opened != null ? getString(R.string.assistant_reply_opened, opened)
                        : getString(R.string.assistant_reply_no_app, parsed.text);
                break;
            }
            case WAKE: {
                final String target = parsed.text;
                if (commandStatus != null) {
                    commandStatus.setText(R.string.assistant_wake_sending);
                    commandStatus.setVisibility(View.VISIBLE);
                }
                Bg.io(new Runnable() {
                    @Override
                    public void run() {
                        final boolean ok = NetTools.wakeOnLan(AssistantActivity.this, target);
                        final String text = ok ? getString(R.string.assistant_reply_wake_ok, target)
                                : getString(R.string.assistant_wake_fail);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (isFinishing()) {
                                    return;
                                }
                                if (wakeStatus != null) {
                                    wakeStatus.setText(text);
                                }
                                showReply(text);
                            }
                        });
                    }
                });
                return;
            }
            case SCAN: {
                startScan();
                reply = getString(R.string.assistant_reply_scan_started);
                break;
            }
            case HELP: {
                reply = Commands.help();
                break;
            }
            default: {
                reply = getString(R.string.assistant_reply_unknown);
                break;
            }
        }
        showReply(reply);
    }

    private void showReply(String reply) {
        if (commandStatus != null) {
            commandStatus.setText(reply);
            commandStatus.setVisibility(View.VISIBLE);
        }
        speak(reply);
    }

    private void speak(String text) {
        if (tts == null || !ttsReady || text == null || text.length() == 0) {
            return;
        }
        try {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "em-assistant");
        } catch (Exception e) {
            // Speech engine stopped between the ready check and the call.
        }
    }

    private void listen() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.assistant_listening));
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
        try {
            startActivityForResult(intent, REQ_SPEECH);
        } catch (ActivityNotFoundException e) {
            showReply(getString(R.string.assistant_no_voice));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_SPEECH || resultCode != RESULT_OK || data == null) {
            return;
        }
        ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (results == null || results.isEmpty()) {
            return;
        }
        String spoken = results.get(0);
        command.setText(spoken);
        runCommand(spoken);
    }

    private void startScan() {
        if (scanning) {
            return;
        }
        scanning = true;
        if (scanStatus != null) {
            scanStatus.setVisibility(View.VISIBLE);
            scanStatus.setText(R.string.assistant_scanning);
        }
        if (scanResults != null) {
            scanResults.setVisibility(View.VISIBLE);
            scanResults.setText("");
        }
        NetTools.scan(new NetTools.ScanListener() {
            @Override
            public void found(final String ip, final int port) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || scanResults == null) {
                            return;
                        }
                        scanResults.setVisibility(View.VISIBLE);
                        if (scanResults.getText().length() > 0) {
                            scanResults.append("\n");
                        }
                        scanResults.append(getString(R.string.assistant_device_row, ip, port));
                    }
                });
            }

            @Override
            public void done(final int count) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        scanning = false;
                        if (isFinishing() || scanStatus == null) {
                            return;
                        }
                        scanStatus.setVisibility(View.VISIBLE);
                        if (count < 0) {
                            scanStatus.setText(R.string.assistant_scan_fail);
                        } else if (count == 0) {
                            scanStatus.setText(R.string.assistant_scan_empty);
                        } else if (count == 1) {
                            scanStatus.setText(R.string.assistant_reply_scan_done_one);
                        } else {
                            scanStatus.setText(getString(R.string.assistant_reply_scan_done, count));
                        }
                    }
                });
            }
        });
    }

    private int parsePositive(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void section(String title) {
        TextView label = Ui.label(this, title.toUpperCase(Locale.US), 11f, Ui.TEXT_DIM, true);
        label.setLetterSpacing(0.14f);
        label.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4), Ui.dp(this, 8));
        content.addView(label);
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 16f));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 10));
        content.addView(card);
        return card;
    }

    private LinearLayout row(String title) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        row.addView(Ui.label(this, title, 14f, Ui.TEXT, false), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private TextView value(String text) {
        return Ui.label(this, text, 13f, Ui.TEXT_DIM, false);
    }

    private TextView button(String text, boolean primary) {
        TextView view = Ui.label(this, text, 14f, primary ? Ui.ON_ACCENT : Ui.TEXT, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(Ui.dp(this, 14), Ui.dp(this, 11), Ui.dp(this, 14), Ui.dp(this, 11));
        view.setBackground(primary
                ? Ui.rounded(this, Ui.ACCENT, Ui.ACCENT, 12f)
                : Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 12f));
        view.setClickable(true);
        return view;
    }

    private LinearLayout.LayoutParams slot(int leftMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, leftMargin);
        return lp;
    }

    private EditText field(String hint, int inputType, int imeAction) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setHintTextColor(Ui.HINT);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(14f);
        input.setSingleLine(true);
        input.setInputType(inputType);
        input.setImeOptions(imeAction);
        input.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 12f));
        input.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        return input;
    }
}
