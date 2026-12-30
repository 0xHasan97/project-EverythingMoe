package com.everythingmoe.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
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
import android.widget.Toast;

/** The AI manager: chat, floating bubble, voice, AI engine settings and the agent. */
public class AiManagerActivity extends Activity {

    private LinearLayout content;
    private int paintedTheme;
    private EditText endpoint;
    private EditText model;
    private EditText key;
    private TextView engineStatus;
    private boolean settingSwitch;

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
        root.addView(ManagerUi.header(this, ManagerUi.AI,
                getString(R.string.ai_manager_title),
                getString(R.string.ai_manager_sub), new Runnable() {
                    @Override
                    public void run() {
                        finish();
                    }
                }));

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 28));
        scroll.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        SystemBars.install(this, root);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (paintedTheme != Themes.stamp(this)) {
            recreate();
            return;
        }
        // Refresh the rows that depend on other screens (bubble, agent, engine configured).
        boolean speaking = key != null && key.hasFocus();
        if (!speaking) {
            build();
        }
    }

    private void build() {
        content.removeAllViews();
        addAssistantSection();
        addEngineSection();
        addTrySection();
    }

    private void addAssistantSection() {
        section(getString(R.string.ai_section_assistant));
        LinearLayout card = card();

        LinearLayout chatRow = row(getString(R.string.ai_chat_row),
                getString(R.string.ai_chat_row_sub));
        chatRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(AiManagerActivity.this, AiChatActivity.class));
            }
        });
        chatRow.setClickable(true);
        arrow(chatRow);
        addRow(card, chatRow);

        addRow(card, switchRow(getString(R.string.ai_bubble_row),
                getString(R.string.ai_bubble_row_sub), FloatingAiService.running,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (settingSwitch) {
                            return;
                        }
                        toggleBubble(isChecked);
                    }
                }));

        addRow(card, switchRow(getString(R.string.ai_speak_row),
                getString(R.string.ai_speak_row_sub), AiConfig.speakReplies(this),
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (settingSwitch) {
                            return;
                        }
                        AiConfig.setSpeakReplies(AiManagerActivity.this, isChecked);
                    }
                }));

        LinearLayout pilotRow = row(getString(R.string.ai_pilot_row),
                getString(PilotService.connected() ? R.string.ai_pilot_row_sub_on
                        : R.string.ai_pilot_row_sub_off));
        pilotRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Exception e) {
                    Toast.makeText(AiManagerActivity.this, R.string.ai_pilot_row_sub_off,
                            Toast.LENGTH_SHORT).show();
                }
            }
        });
        pilotRow.setClickable(true);
        arrow(pilotRow);
        addRow(card, pilotRow);

        LinearLayout quickRow = row(getString(R.string.ai_quick_row),
                getString(R.string.ai_quick_row_sub));
        quickRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(AiManagerActivity.this, AssistantActivity.class));
            }
        });
        quickRow.setClickable(true);
        arrow(quickRow);
        addRow(card, quickRow);
    }

    private void addEngineSection() {
        section(getString(R.string.ai_engine_section));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 16f));
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        content.addView(card);

        endpoint = field(getString(R.string.ai_endpoint_hint), InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_NEXT);
        endpoint.setText(AiConfig.endpoint(this));
        card.addView(endpoint);

        model = field(getString(R.string.ai_model_hint), InputType.TYPE_CLASS_TEXT,
                EditorInfo.IME_ACTION_NEXT);
        model.setText(AiConfig.model(this));
        card.addView(model, fieldLp(8));

        key = field(getString(R.string.ai_key_hint),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                EditorInfo.IME_ACTION_DONE);
        key.setText(AiConfig.apiKey(this));
        card.addView(key, fieldLp(8));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 2));
        TextView save = button(getString(R.string.ai_save), true);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveEngine();
            }
        });
        actions.addView(save);
        engineStatus = Ui.label(this, R.string.lbl_sym_blank, 12f, Ui.TEXT_DIM, false);
        engineStatus.setPadding(Ui.dp(this, 12), 0, 0, 0);
        actions.addView(engineStatus);
        card.addView(actions);

        TextView help = Ui.label(this, R.string.ai_engine_help, 11.5f, Ui.TEXT_DIM, false);
        help.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(help);
    }

    private void addTrySection() {
        section(getString(R.string.ai_try_section));
        LinearLayout card = card();
        TextView help = Ui.label(this, R.string.ai_try_help, 12f, Ui.TEXT_DIM, false);
        help.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 10));
        card.addView(help);
        LinearLayout clearRow = row(getString(R.string.ai_clear_row), null);
        clearRow.setClickable(true);
        clearRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AiChat.clear(AiManagerActivity.this);
                Toast.makeText(AiManagerActivity.this, R.string.ai_cleared, Toast.LENGTH_SHORT).show();
            }
        });
        addRow(card, clearRow);
    }

    private void toggleBubble(final boolean on) {
        if (!on) {
            stopService(new Intent(this, FloatingAiService.class));
            FloatingAiService.running = false;
            build();
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            settingSwitch = true;
            build();
            settingSwitch = false;
            Pop.of(this).heading(getString(R.string.ai_overlay_title))
                    .body(getString(R.string.ai_overlay_body))
                    .action(getString(R.string.ai_overlay_open), Ui.ACCENT, new Runnable() {
                        @Override
                        public void run() {
                            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        }
                    })
                    .action(getString(R.string.lbl_cancel), Ui.TEXT_DIM, null)
                    .show();
            return;
        }
        Intent service = new Intent(this, FloatingAiService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(service);
            } else {
                startService(service);
            }
            FloatingAiService.running = true;
            Toast.makeText(this, R.string.ai_floating_on, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            FloatingAiService.running = false;
            Toast.makeText(this, R.string.ai_floating_fail, Toast.LENGTH_SHORT).show();
        }
        build();
    }

    private void saveEngine() {
        AiConfig.setEndpoint(this, endpoint.getText().toString());
        AiConfig.setModel(this, model.getText().toString());
        AiConfig.setApiKey(this, key.getText().toString());
        endpoint.setText(AiConfig.endpoint(this));
        model.setText(AiConfig.model(this));
        if (engineStatus != null) {
            engineStatus.setText(AiConfig.configured(this) ? R.string.ai_saved_ready
                    : R.string.ai_saved);
        }
    }

    // ------------------------------------------------------------------ shared look

    private void section(String title) {
        TextView label = Ui.label(this, title.toUpperCase(java.util.Locale.US), 11f,
                Ui.TEXT_DIM, true);
        label.setLetterSpacing(0.14f);
        label.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4), Ui.dp(this, 8));
        content.addView(label);
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 16f));
        card.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        content.addView(card);
        return card;
    }

    private void addRow(LinearLayout card, View row) {
        if (card.getChildCount() > 0) {
            View line = new View(this);
            line.setBackgroundColor(Ui.STROKE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.leftMargin = Ui.dp(this, 16);
            lp.rightMargin = Ui.dp(this, 16);
            card.addView(line, lp);
        }
        card.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private LinearLayout row(String title, String subtitle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.addView(Ui.label(this, title, 14f, Ui.TEXT, false));
        if (subtitle != null) {
            TextView sub = Ui.label(this, subtitle, 11f, Ui.TEXT_DIM, false);
            sub.setPadding(0, Ui.dp(this, 3), 0, 0);
            block.addView(sub);
        }
        row.addView(block, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void arrow(LinearLayout row) {
        row.addView(Ui.label(this, R.string.lbl_sym_203a, 20f, Ui.TEXT_DIM, false));
    }

    private View switchRow(String title, String subtitle, boolean checked,
                           CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = row(title, subtitle);
        Switch toggle = new Switch(this);
        toggle.setShowText(false);
        Ui.styleSwitch(toggle);
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 8);
        row.addView(toggle, lp);
        final Switch target = toggle;
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                target.setChecked(!target.isChecked());
            }
        });
        row.setClickable(true);
        return row;
    }

    private EditText field(String hint, int inputType, int imeAction) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setHintTextColor(Ui.HINT);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(13.5f);
        input.setSingleLine(true);
        input.setInputType(inputType);
        input.setImeOptions(imeAction);
        input.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 12f));
        input.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        return input;
    }

    private LinearLayout.LayoutParams fieldLp(int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, topMargin);
        return lp;
    }

    private TextView button(String text, boolean primary) {
        TextView view = Ui.label(this, text, 14f, primary ? Ui.ON_ACCENT : Ui.TEXT, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        view.setBackground(primary
                ? Ui.rounded(this, Ui.ACCENT, Ui.ACCENT, 12f)
                : Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 12f));
        view.setClickable(true);
        return view;
    }
}
