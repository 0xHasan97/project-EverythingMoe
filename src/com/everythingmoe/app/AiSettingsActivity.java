package com.everythingmoe.app;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * The Ultron settings pages: AI and keys, Another AI, Your PC, Voice and language,
 * Conversation, Look and theme, Support Ultron, About and help.
 */
public class AiSettingsActivity extends Activity {

    static final String EXTRA_PAGE = "page";
    static final String PAGE_KEYS = "keys";
    static final String PAGE_CUSTOM = "custom";
    static final String PAGE_PC = "pc";
    static final String PAGE_VOICE = "voice";
    static final String PAGE_CONV = "conv";
    static final String PAGE_LOOK = "look";
    static final String PAGE_SUPPORT = "support";
    static final String PAGE_ABOUT = "about";

    private LinearLayout content;
    private String page;
    private boolean showPcFields;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        page = getIntent().getStringExtra(EXTRA_PAGE);
        if (page == null) {
            page = PAGE_KEYS;
        }
        getWindow().setStatusBarColor(UltronUi.BG);
        getWindow().setNavigationBarColor(UltronUi.BG);

        LinearLayout root = UltronUi.screen(this);
        root.addView(UltronUi.topBar(this, titleFor(page), new Runnable() {
            @Override
            public void run() {
                finish();
            }
        }));
        content = UltronUi.column(this, 18, 4, 18, 30);
        ScrollView scroll = UltronUi.scroll(this, content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        SystemBars.install(this, root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    private String titleFor(String value) {
        if (PAGE_CUSTOM.equals(value)) {
            return getString(R.string.ul_custom_title);
        }
        if (PAGE_VOICE.equals(value)) {
            return getString(R.string.ul_voice_language);
        }
        if (PAGE_CONV.equals(value)) {
            return getString(R.string.ul_conversation);
        }
        if (PAGE_LOOK.equals(value)) {
            return getString(R.string.ul_look_theme);
        }
        if (PAGE_SUPPORT.equals(value)) {
            return getString(R.string.ul_support);
        }
        if (PAGE_ABOUT.equals(value)) {
            return getString(R.string.ul_about);
        }
        return getString(R.string.ul_ai_keys);
    }

    private void build() {
        content.removeAllViews();
        if (PAGE_CUSTOM.equals(page)) {
            buildCustom();
        } else if (PAGE_VOICE.equals(page)) {
            buildVoice();
        } else if (PAGE_CONV.equals(page)) {
            buildConv();
        } else if (PAGE_LOOK.equals(page)) {
            buildLook();
        } else if (PAGE_SUPPORT.equals(page)) {
            buildSupport();
        } else if (PAGE_ABOUT.equals(page)) {
            buildAbout();
        } else {
            buildKeys();
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private TextView note(String text, float sp, int colour) {
        TextView view = UltronUi.word(this, text, sp, colour, false);
        view.setLineSpacing(Ui.dp(this, 3), 1f);
        return view;
    }

    private EditText input(String hint, String value, boolean password) {
        EditText box = new EditText(this);
        box.setHint(hint);
        box.setHintTextColor(0xFF8A7B77);
        box.setText(value == null ? "" : value);
        box.setTextColor(UltronUi.TEXT);
        box.setTextSize(16f);
        box.setSingleLine(true);
        box.setBackground(UltronUi.round(this, UltronUi.CARD, UltronUi.CARD_STROKE, 16f));
        box.setPadding(Ui.dp(this, 18), Ui.dp(this, 15), Ui.dp(this, 18), Ui.dp(this, 15));
        if (password) {
            box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        } else {
            box.setInputType(InputType.TYPE_CLASS_TEXT);
        }
        return box;
    }

    private void gap(int dp) {
        content.addView(new View(this), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, dp)));
    }

    private void addCard(View view, int bottomMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, bottomMargin);
        content.addView(view, lp);
    }

    private Switch redSwitch(boolean checked, final Switch.OnCheckedChangeListener listener) {
        final Switch toggle = new Switch(this);
        toggle.setChecked(checked);
        toggle.setThumbTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{UltronUi.PILL, 0xFF9C8E8B}));
        toggle.setTrackTintList(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{UltronUi.RED, 0xFF3A1C17}));
        toggle.setOnCheckedChangeListener(new Switch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                if (listener != null) {
                    listener.onCheckedChanged(buttonView, isChecked);
                }
            }
        });
        return toggle;
    }

    // ---------------------------------------------------------------- AI and keys

    private void buildKeys() {
        TextView intro = note(getString(R.string.ul_keys_note), 14.5f, 0xFFC9B8B4);
        intro.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 16));
        content.addView(intro);

        LinearLayout providers = UltronUi.card(this);
        for (int i = 0; i < AiKeys.ALL.length; i++) {
            final String id = AiKeys.ALL[i];
            if (i > 0) {
                UltronUi.divider(providers);
            }
            String kind = getString(AiKeys.paid(id) ? R.string.ul_paid : R.string.ul_free);
            String state = getString(AiKeys.key(this, id).length() > 0
                    ? R.string.ul_key_saved : R.string.ul_add_a_key);
            String subtitle = getString(R.string.ul_provider_state, kind, state);
            LinearLayout row = UltronUi.listRow(this, R.drawable.ic_key,
                    AiKeys.name(this, id), subtitle, !AiKeys.paid(id));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    editKey(id);
                }
            });
            if (AiKeys.paid(id)) {
                final Switch toggle = redSwitch(AiKeys.enabled(this, id),
                        new Switch.OnCheckedChangeListener() {
                            @Override
                            public void onCheckedChanged(android.widget.CompoundButton buttonView,
                                                         boolean isChecked) {
                                AiKeys.setEnabled(AiSettingsActivity.this, id, isChecked);
                            }
                        });
                row.addView(toggle);
            }
            providers.addView(row);
        }
        addCard(providers, 14);

        LinearLayout more = UltronUi.card(this);
        String gemmaSub;
        if (AiKeys.gemmaModelReady(this)) {
            gemmaSub = getString(AiKeys.gemmaReady(this)
                    ? R.string.gm_state_ready_short : R.string.gm_model_ready_short);
        } else {
            gemmaSub = getString(R.string.ul_gemma_sub);
        }
        LinearLayout gemma = UltronUi.listRow(this, R.drawable.ic_ai,
                getString(R.string.ul_gemma), gemmaSub, true);
        gemma.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(AiSettingsActivity.this, GemmaActivity.class));
            }
        });
        more.addView(gemma);
        UltronUi.divider(more);
        LinearLayout custom = UltronUi.listRow(this, R.drawable.ic_ai,
                getString(R.string.ul_another_ai), getString(R.string.ul_another_ai_sub), true);
        custom.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                page = PAGE_CUSTOM;
                build();
            }
        });
        more.addView(custom);
        addCard(more, 0);

        LinearLayout hintRow = UltronUi.listRow(this, 0, "", "", false);
        hintRow.setVisibility(View.GONE);
        content.addView(hintRow);
    }

    private void editKey(final String id) {
        Menus.prompt(this, getString(R.string.ul_key_dialog, AiKeys.name(this, id)),
                getString(R.string.ul_paste_key), AiKeys.key(this, id),
                getString(R.string.ul_save), new Menus.Text() {
                    @Override
                    public void done(String value) {
                        AiKeys.setKey(AiSettingsActivity.this, id, value);
                        build();
                    }
                });
    }

    // ---------------------------------------------------------------- Another AI

    private void buildCustom() {
        TextView intro = note(getString(R.string.ul_custom_note), 14.5f, 0xFFC9B8B4);
        intro.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 16));
        content.addView(intro);

        content.addView(UltronUi.caption(this, getString(R.string.ul_custom_name)));
        final EditText name = input(getString(R.string.ul_custom_name_hint),
                AiKeys.customName(this), false);
        content.addView(name);

        content.addView(UltronUi.caption(this, getString(R.string.ul_custom_address)));
        final EditText address = input(getString(R.string.ul_custom_address_hint),
                AiKeys.endpoint(this, AiKeys.CUSTOM), false);
        content.addView(address);

        content.addView(UltronUi.caption(this, getString(R.string.ul_custom_model_label)));
        final EditText model = input(getString(R.string.ul_model_hint),
                AiKeys.model(this, AiKeys.CUSTOM), false);
        content.addView(model);

        content.addView(UltronUi.caption(this, getString(R.string.ul_custom_key)));
        final EditText key = input(getString(R.string.ul_custom_key_hint),
                AiKeys.key(this, AiKeys.CUSTOM), true);
        content.addView(key);

        gap(18);
        TextView save = UltronUi.button(this, getString(R.string.ul_save), true);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String host = address.getText().toString().trim();
                if (host.length() == 0) {
                    Toast.makeText(AiSettingsActivity.this, R.string.ul_custom_missing,
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                AiKeys.setCustom(AiSettingsActivity.this, name.getText().toString(), host,
                        model.getText().toString(), key.getText().toString());
                Toast.makeText(AiSettingsActivity.this, R.string.ul_custom_saved,
                        Toast.LENGTH_SHORT).show();
                finish();
            }
        });
        content.addView(save);
    }

    // ---------------------------------------------------------------- Your PC

    private void buildPc() {
        final boolean linked = AiKeys.pcLinked(this);
        String[] tabs = {getString(R.string.ul_standalone), getString(R.string.ul_linked)};
        LinearLayout segmented = UltronUi.segmented(this, tabs, linked ? 1 : 0, new UltronUi.Pick() {
            @Override
            public void picked(int index) {
                if (index == 0) {
                    AiKeys.unlinkPc(AiSettingsActivity.this);
                    showPcFields = false;
                    build();
                } else {
                    if (AiKeys.pcHost(AiSettingsActivity.this).length() > 0) {
                        AiKeys.linkPc(AiSettingsActivity.this,
                                AiKeys.pcHost(AiSettingsActivity.this),
                                AiKeys.pcCode(AiSettingsActivity.this));
                    } else {
                        showPcFields = true;
                    }
                    build();
                }
            }
        });
        addCard(segmented, 16);

        LinearLayout card = UltronUi.card(this);
        card.setPadding(Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20));
        card.addView(note(getString(R.string.ul_pc_how), 15f, 0xFFE8DEDA));

        if (linked) {
            TextView host = note(AiKeys.pcHost(this), 14f, UltronUi.DIM);
            host.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 12));
            card.addView(host);
            TextView unlink = UltronUi.button(this, getString(R.string.ul_pc_unlink), false);
            unlink.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AiKeys.unlinkPc(AiSettingsActivity.this);
                    showPcFields = false;
                    build();
                }
            });
            card.addView(unlink);
        } else {
            gap(0);
            TextView scan = UltronUi.button(this, getString(R.string.ul_pc_scan), false);
            scan.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(AiSettingsActivity.this, QrScanActivity.class));
                }
            });
            LinearLayout.LayoutParams scanLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            scanLp.topMargin = Ui.dp(this, 18);
            card.addView(scan, scanLp);

            TextView typeIn = UltronUi.word(this,
                    getString(R.string.ul_pc_type_in) + (showPcFields ? "  \u2212" : "  +"),
                    15f, 0xFFE8DEDA, true);
            typeIn.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 4));
            typeIn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showPcFields = !showPcFields;
                    build();
                }
            });
            card.addView(typeIn);

            if (showPcFields) {
                card.addView(UltronUi.caption(this, getString(R.string.ul_pc_address)));
                final EditText host = input(getString(R.string.ul_pc_address_hint),
                        AiKeys.pcHost(this), false);
                card.addView(host);
                card.addView(UltronUi.caption(this, getString(R.string.ul_pc_code)));
                final EditText code = input(getString(R.string.ul_pc_code_hint),
                        AiKeys.pcCode(this), false);
                card.addView(code);
                TextView link = UltronUi.button(this, getString(R.string.ul_pc_link), false);
                LinearLayout.LayoutParams linkLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                linkLp.topMargin = Ui.dp(this, 16);
                link.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String address = host.getText().toString().trim();
                        if (address.length() == 0) {
                            Toast.makeText(AiSettingsActivity.this, R.string.ul_pc_missing,
                                    Toast.LENGTH_SHORT).show();
                            return;
                        }
                        AiKeys.linkPc(AiSettingsActivity.this, address,
                                code.getText().toString());
                        showPcFields = false;
                        build();
                    }
                });
                card.addView(link, linkLp);
            }
        }
        addCard(card, 16);

        TextView footer = note(getString(R.string.ul_pc_off_note), 13.5f, UltronUi.DIM);
        footer.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        content.addView(footer);
    }

    // ---------------------------------------------------------------- Voice and language

    private void buildVoice() {
        content.addView(UltronUi.caption(this, getString(R.string.ul_lang_speak)));
        final int[] langNames = {R.string.ul_lang_en_in, R.string.ul_lang_en_us, R.string.ul_lang_en_gb,
                R.string.ul_lang_bn, R.string.ul_lang_hi};
        TextView langValue = UltronUi.field(this, AiConfig.languageName(this), "", false);
        langValue.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String[] labels = new String[langNames.length];
                for (int i = 0; i < langNames.length; i++) {
                    labels[i] = getString(langNames[i]);
                }
                Menus.sheet(AiSettingsActivity.this, getString(R.string.ul_lang_speak), labels,
                        AiConfig.language(AiSettingsActivity.this), new Menus.Choice() {
                            @Override
                            public void picked(int index) {
                                AiConfig.setLanguage(AiSettingsActivity.this, index);
                                build();
                            }
                        });
            }
        });
        content.addView(langValue);

        content.addView(UltronUi.caption(this, getString(R.string.ul_voice)));
        String[] voices = {getString(R.string.ul_male), getString(R.string.ul_female)};
        addCard(UltronUi.segmented(this, voices, AiConfig.femaleVoice(this) ? 1 : 0,
                new UltronUi.Pick() {
                    @Override
                    public void picked(int index) {
                        AiConfig.setFemaleVoice(AiSettingsActivity.this, index == 1);
                        build();
                    }
                }), 10);

        content.addView(UltronUi.caption(this, getString(R.string.ul_speed)));
        final TextView speedValue = UltronUi.word(this,
                speedText(AiConfig.voiceSpeedPercent(this)), 16f, UltronUi.TEXT, true);
        content.addView(speedValue);
        SeekBar speed = new SeekBar(this);
        speed.setMax(150);
        speed.setProgress(AiConfig.voiceSpeedPercent(this) - 50);
        speed.setProgressTintList(ColorStateList.valueOf(UltronUi.RED));
        speed.setThumbTintList(ColorStateList.valueOf(UltronUi.PILL));
        speed.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF3A1C17));
        speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    int percent = progress + 50;
                    AiConfig.setVoiceSpeedPercent(AiSettingsActivity.this, percent);
                    speedValue.setText(speedText(percent));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        content.addView(speed);

        content.addView(UltronUi.caption(this, getString(R.string.ul_tts_engine)));
        String[] engines = {getString(R.string.ul_tts_phone), getString(R.string.ul_tts_model)};
        addCard(UltronUi.segmented(this, engines, AiConfig.voiceModel(this) ? 1 : 0,
                new UltronUi.Pick() {
                    @Override
                    public void picked(int index) {
                        AiConfig.setVoiceModel(AiSettingsActivity.this, index == 1);
                        build();
                    }
                }), 8);
        TextView ttsNote = note(getString(R.string.ul_tts_note), 13f, UltronUi.DIM);
        ttsNote.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), Ui.dp(this, 14));
        content.addView(ttsNote);

        gap(10);
        LinearLayout card = UltronUi.card(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.addView(UltronUi.word(this, getString(R.string.ul_wake), 18f, UltronUi.TEXT, true));
        TextView sub = UltronUi.word(this, getString(R.string.ul_wake_sub), 13f, UltronUi.DIM, false);
        sub.setPadding(0, Ui.dp(this, 2), 0, 0);
        block.addView(sub);
        row.addView(block, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch wake = redSwitch(AiConfig.wakeWord(this), new Switch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                AiConfig.setWakeWord(AiSettingsActivity.this, isChecked);
                if (isChecked) {
                    Menus.message(AiSettingsActivity.this, getString(R.string.ul_wake),
                            getString(R.string.ul_wake_info));
                }
            }
        });
        row.addView(wake);
        card.addView(row);
        addCard(card, 0);
    }

    private String speedText(int percent) {
        return String.format(Locale.US, "%.2f\u00D7", percent / 100f);
    }

    // ---------------------------------------------------------------- Conversation

    private void buildConv() {
        content.addView(UltronUi.caption(this, getString(R.string.ul_assistant_name)));
        final EditText assistant = input(getString(R.string.ul_assistant_name_hint),
                AiConfig.assistantName(this), false);
        assistant.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                AiConfig.setAssistantName(AiSettingsActivity.this, s.toString());
            }
        });
        content.addView(assistant);

        content.addView(UltronUi.caption(this, getString(R.string.ul_replies)));
        String[] replies = {getString(R.string.ul_short), getString(R.string.ul_detailed)};
        addCard(UltronUi.segmented(this, replies, AiConfig.detailed(this) ? 1 : 0,
                new UltronUi.Pick() {
                    @Override
                    public void picked(int index) {
                        AiConfig.setDetailed(AiSettingsActivity.this, index == 1);
                        build();
                    }
                }), 10);

        content.addView(UltronUi.caption(this, getString(R.string.ul_calls_you)));
        final EditText call = input(getString(R.string.ul_calls_you_hint),
                AiConfig.callName(this), false);
        call.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                AiConfig.setCallName(AiSettingsActivity.this, s.toString());
            }
        });
        content.addView(call);

        content.addView(UltronUi.caption(this, getString(R.string.ul_who_made)));
        final EditText maker = input(getString(R.string.ul_who_made_hint),
                AiConfig.userName(this), false);
        maker.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                AiConfig.setUserName(AiSettingsActivity.this, s.toString());
            }
        });
        content.addView(maker);

        TextView local = note(getString(R.string.ul_local_note), 13.5f, UltronUi.DIM);
        local.setPadding(Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4), 0);
        content.addView(local);
    }

    // ---------------------------------------------------------------- Look and theme

    private void buildLook() {
        content.addView(UltronUi.caption(this, getString(R.string.ul_default_look)));
        int[] titles = {R.string.ul_look_neural, R.string.ul_look_web, R.string.ul_look_humanoid};
        int[] subs = {R.string.ul_look_neural_sub, R.string.ul_look_web_sub,
                R.string.ul_look_humanoid_sub};
        LinearLayout looks = UltronUi.card(this);
        int selected = AiConfig.look(this);
        for (int i = 0; i < titles.length; i++) {
            if (i > 0) {
                UltronUi.divider(looks);
            }
            final int index = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16));
            LinearLayout block = new LinearLayout(this);
            block.setOrientation(LinearLayout.VERTICAL);
            block.addView(UltronUi.word(this, getString(titles[i]), 18f, UltronUi.TEXT, true));
            TextView sub = UltronUi.word(this, getString(subs[i]), 13f, UltronUi.DIM, false);
            sub.setPadding(0, Ui.dp(this, 2), 0, 0);
            block.addView(sub);
            row.addView(block, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            View radio = new View(this);
            radio.setBackground(UltronUi.radio(this, i == selected));
            row.addView(radio, new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AiConfig.setLook(AiSettingsActivity.this, index);
                    build();
                }
            });
            looks.addView(row);
        }
        addCard(looks, 8);

        TextView lookNote = note(getString(R.string.ul_look_note), 13f, UltronUi.DIM);
        lookNote.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), 0);
        content.addView(lookNote);

        content.addView(UltronUi.caption(this, getString(R.string.ul_colour)));
        LinearLayout colourRow = new LinearLayout(this);
        colourRow.setOrientation(LinearLayout.HORIZONTAL);
        colourRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView colourName = UltronUi.word(this, AiConfig.colourName(this), 16f,
                UltronUi.TEXT, false);
        colourRow.addView(colourName, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int current = AiConfig.colour(this);
        for (int i = 0; i < AiConfig.COLOR_VALUES.length; i++) {
            final int index = i;
            android.widget.FrameLayout holder = new android.widget.FrameLayout(this);
            holder.setBackground(UltronUi.circle(0, 0xFFFFFFFF, i == current, this));
            View dot = new View(this);
            dot.setBackground(UltronUi.circle(AiConfig.COLOR_VALUES[i], 0, false, this));
            int dotSize = Ui.dp(this, 26);
            android.widget.FrameLayout.LayoutParams dotLp = new android.widget.FrameLayout.LayoutParams(
                    dotSize, dotSize, Gravity.CENTER);
            holder.addView(dot, dotLp);
            LinearLayout.LayoutParams holderLp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 38), Ui.dp(this, 38));
            holderLp.leftMargin = Ui.dp(this, 4);
            holder.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AiConfig.setColour(AiSettingsActivity.this, index);
                    build();
                }
            });
            colourRow.addView(holder, holderLp);
        }
        addCard(colourRow, 0);
    }

    // ---------------------------------------------------------------- Support

    private void buildSupport() {
        LinearLayout card = UltronUi.card(this);
        card.setPadding(Ui.dp(this, 22), Ui.dp(this, 24), Ui.dp(this, 22), Ui.dp(this, 24));
        TextView heading = UltronUi.title(this, getString(R.string.ul_support_heading), 23f);
        card.addView(heading);
        TextView body = note(getString(R.string.ul_support_body), 15f, 0xFFD8CBC8);
        body.setPadding(0, Ui.dp(this, 12), 0, 0);
        card.addView(body);
        TextView footer = note(getString(R.string.ul_support_note), 13.5f, UltronUi.DIM);
        footer.setPadding(0, Ui.dp(this, 16), 0, 0);
        card.addView(footer);
        addCard(card, 0);
    }

    // ---------------------------------------------------------------- About

    private void buildAbout() {
        LinearLayout card = UltronUi.card(this);
        block(card, getString(R.string.ul_version, versionName()), "");
        UltronUi.divider(card);
        block(card, getString(R.string.ul_about_what_title), getString(R.string.ul_about_what));
        UltronUi.divider(card);
        block(card, getString(R.string.ul_about_help_title), getString(R.string.ul_about_help));
        UltronUi.divider(card);
        block(card, getString(R.string.ul_about_agent_title), getString(R.string.ul_about_agent));
        UltronUi.divider(card);
        block(card, getString(R.string.ul_about_privacy_title), getString(R.string.ul_about_privacy));
        addCard(card, 0);
    }

    private void block(LinearLayout card, String heading, String body) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 16));
        wrap.addView(UltronUi.word(this, heading, 17f, UltronUi.TEXT, true));
        if (body.length() > 0) {
            TextView text = note(body, 14.5f, 0xFFD8CBC8);
            text.setPadding(0, Ui.dp(this, 6), 0, 0);
            wrap.addView(text);
        }
        card.addView(wrap);
    }
}
