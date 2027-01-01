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
    static final String PAGE_MODULES = "modules";
    private final android.os.Handler tick = new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.Map<String, TextView> modelStatus = new java.util.HashMap<String, TextView>();
    private final java.util.Map<String, TextView> modelActions = new java.util.HashMap<String, TextView>();
    static final String PAGE_SUPPORT = "support";
    static final String PAGE_ABOUT = "about";

    private static final int REQ_MODEL_PICTURE = 781;
    private LinearLayout content;
    private String page;
    private boolean showPcFields;
    private EditText addSource;
    private TextView addPictureNote;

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

    @Override
    protected void onPause() {
        super.onPause();
        tick.removeCallbacksAndMessages(null);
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
        if (PAGE_MODULES.equals(value)) {
            return getString(R.string.ul_modules);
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
        tick.removeCallbacksAndMessages(null);
        content.removeAllViews();
        if (PAGE_MODULES.equals(page)) {
            buildModules();
        } else if (PAGE_CUSTOM.equals(page)) {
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

    // ---------------------------------------------------------------- modules

    private void buildModules() {
        TextView intro = note(getString(R.string.ul_modules_note), 14.5f, 0xFFC9B8B4);
        intro.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 16));
        content.addView(intro);

        content.addView(UltronUi.caption(this, getString(R.string.ul_modules_caption)));
        LinearLayout modules = UltronUi.card(this);
        for (int i = 0; i < AiModules.SEGMENTS.length; i++) {
            final String segment = AiModules.SEGMENTS[i];
            if (i > 0) {
                UltronUi.divider(modules);
            }
            LinearLayout row = UltronUi.listRow(this, R.drawable.ic_ai,
                    AiModules.segmentName(this, segment), AiModules.summary(this, segment), true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickModule(segment);
                }
            });
            modules.addView(row);
        }
        addCard(modules, 14);

        content.addView(UltronUi.caption(this, getString(R.string.ul_cactus_caption)));
        TextView cactusNote = note(getString(R.string.ul_cactus_note), 13f, UltronUi.DIM);
        cactusNote.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), Ui.dp(this, 8));
        content.addView(cactusNote);
        final LinearLayout models = UltronUi.card(this);
        modelStatus.clear();
        modelActions.clear();
        for (int i = 0; i < Cactus.IDS.length; i++) {
            final String id = Cactus.IDS[i];
            if (i > 0) {
                UltronUi.divider(models);
            }
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            texts.addView(UltronUi.word(this, Cactus.title(this, id), 15f, UltronUi.TEXT, true));
            TextView status = UltronUi.word(this, modelStatusText(id), 12.5f, UltronUi.DIM, false);
            status.setPadding(0, Ui.dp(this, 2), 0, 0);
            texts.addView(status);
            modelStatus.put(id, status);
            row.addView(texts);
            final TextView action = UltronUi.button(this, modelActionLabel(id), !Cactus.downloaded(this, id));
            action.setPadding(Ui.dp(this, 12), Ui.dp(this, 7), Ui.dp(this, 12), Ui.dp(this, 7));
            action.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (Cactus.downloading(id)) {
                        return;
                    }
                    if (Cactus.downloaded(AiSettingsActivity.this, id)) {
                        Cactus.delete(AiSettingsActivity.this, id);
                        build();
                        return;
                    }
                    Cactus.download(AiSettingsActivity.this, id, null, new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing()) {
                                build();
                            }
                        }
                    });
                    startTicker();
                }
            });
            modelActions.put(id, action);
            row.addView(action);
            models.addView(row);
        }
        addCard(models, 8);

        TextView mirageNote = note(getString(R.string.ul_cactus_no_vision_bad), 13f, UltronUi.DIM);
        mirageNote.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), Ui.dp(this, 14));
        content.addView(mirageNote);
        startTicker();
    }

    private String modelStatusText(String id) {
        String size = getString(R.string.ul_cactus_mb, String.valueOf(Math.round(Cactus.size(id) / 1048576.0)));
        if (Cactus.downloaded(this, id)) {
            return getString(R.string.ul_cactus_state_ready, size);
        }
        if (Cactus.downloading(id)) {
            return getString(R.string.ul_cactus_state_busy, size);
        }
        return getString(R.string.ul_cactus_state_none, size);
    }

    private String modelActionLabel(String id) {
        if (Cactus.downloaded(this, id)) {
            return getString(R.string.ul_cactus_delete);
        }
        if (Cactus.downloading(id)) {
            return getString(R.string.ul_cactus_wait);
        }
        return getString(R.string.ul_cactus_download);
    }

    private void startTicker() {
        tick.removeCallbacksAndMessages(null);
        boolean busy = false;
        for (String id : Cactus.IDS) {
            if (Cactus.downloading(id)) {
                busy = true;
            }
        }
        if (!busy || !PAGE_MODULES.equals(page)) {
            return;
        }
        tick.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || !PAGE_MODULES.equals(page)) {
                    return;
                }
                for (String id : Cactus.IDS) {
                    TextView status = modelStatus.get(id);
                    if (status != null) {
                        status.setText(modelStatusText(id));
                    }
                    TextView action = modelActions.get(id);
                    if (action != null) {
                        action.setText(modelActionLabel(id));
                    }
                }
                startTicker();
            }
        }, 500);
    }

    private void pickModule(final String segment) {
        final String[] values = AiModules.options(segment);
        final String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            labels[i] = AiModules.describe(this, values[i]);
        }
        int selected = AiModules.indexOf(segment, AiModules.choice(this, segment));
        Menus.sheet(this, AiModules.segmentName(this, segment), labels, selected, new Menus.Choice() {
            @Override
            public void picked(int index) {
                if (index < 0 || index >= values.length) {
                    return;
                }
                String value = values[index];
                String offline = AiModules.offlineId(value);
                if (offline.length() > 0 && !Cactus.downloaded(AiSettingsActivity.this, offline)) {
                    Toast.makeText(AiSettingsActivity.this, R.string.ul_cactus_download_first,
                            Toast.LENGTH_LONG).show();
                    return;
                }
                if (offline.length() > 0 && !Cactus.engineReady(AiSettingsActivity.this)) {
                    Toast.makeText(AiSettingsActivity.this, R.string.ul_cactus_no_engine,
                            Toast.LENGTH_LONG).show();
                    return;
                }
                if (Cactus.MIRAGE.equals(offline)) {
                    Menus.message(AiSettingsActivity.this, Cactus.title(AiSettingsActivity.this, offline),
                            getString(R.string.ul_cactus_no_vision));
                }
                AiModules.setChoice(AiSettingsActivity.this, segment, value);
                build();
            }
        });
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
        content.addView(UltronUi.caption(this, getString(R.string.ul_models_caption)));
        org.json.JSONArray models = AiConfig.allModels(this);
        String selected = AiConfig.selectedModelId(this);
        LinearLayout list = UltronUi.card(this);
        for (int i = 0; i < models.length(); i++) {
            final org.json.JSONObject item = models.optJSONObject(i);
            if (item == null) {
                continue;
            }
            if (i > 0) {
                UltronUi.divider(list);
            }
            final String id = item.optString("id");
            final boolean builtin = item.optBoolean("builtin", false);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(this, 20), Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14));
            LinearLayout block = new LinearLayout(this);
            block.setOrientation(LinearLayout.VERTICAL);
            block.addView(UltronUi.word(this, item.optString("name"), 18f, UltronUi.TEXT, true));
            TextView sub = UltronUi.word(this, AiConfig.modelKindLabel(this, item) + " \u00B7 "
                    + getString(builtin ? R.string.ul_model_builtin : R.string.ul_model_custom),
                    13f, UltronUi.DIM, false);
            sub.setPadding(0, Ui.dp(this, 2), 0, 0);
            block.addView(sub);
            row.addView(block, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView rename = UltronUi.word(this, "\u270E", 18f, UltronUi.DIM, false);
            rename.setGravity(Gravity.CENTER);
            rename.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
            rename.setContentDescription(getString(R.string.ul_model_rename));
            rename.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showRenameModel(id, item.optString("name"));
                }
            });
            row.addView(rename);
            if (!builtin) {
                TextView remove = UltronUi.word(this, "\u2715", 16f, UltronUi.DIM, false);
                remove.setGravity(Gravity.CENTER);
                remove.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
                remove.setContentDescription(getString(R.string.ul_model_remove));
                remove.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        AiConfig.removeModel(AiSettingsActivity.this, id);
                        build();
                    }
                });
                row.addView(remove);
            }
            View radio = new View(this);
            radio.setBackground(UltronUi.radio(this, id.equals(selected)));
            LinearLayout.LayoutParams radioLp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 24), Ui.dp(this, 24));
            radioLp.leftMargin = Ui.dp(this, 6);
            row.addView(radio, radioLp);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AiConfig.selectModel(AiSettingsActivity.this, id);
                    build();
                }
            });
            list.addView(row);
        }
        addCard(list, 8);

        TextView add = UltronUi.button(this, getString(R.string.ul_model_add), false);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAddModel();
            }
        });
        addCard(add, 10);

        TextView lookNote = note(getString(R.string.ul_models_note), 13f, UltronUi.DIM);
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
            holder.setContentDescription(getString(R.string.ul_colour));
            View dot = new View(this);
            dot.setBackground(UltronUi.circle(AiConfig.COLOR_VALUES[i], 0, false, this));
            int inset = Ui.dp(this, 4);
            holder.addView(dot, new android.widget.FrameLayout.LayoutParams(
                    Ui.dp(this, 42) - inset * 2, Ui.dp(this, 42) - inset * 2, Gravity.CENTER));
            holder.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AiConfig.setColour(AiSettingsActivity.this, index);
                    build();
                }
            });
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 42), Ui.dp(this, 42));
            dotLp.leftMargin = Ui.dp(this, 6);
            colourRow.addView(holder, dotLp);
        }
        addCard(colourRow, 8);
    }

    /** Dialog to add a custom orb model: name, kind and a picture or link. */
    private void showAddModel() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 20);
        box.setPadding(pad, Ui.dp(this, 8), pad, 0);

        final EditText name = input(getString(R.string.ul_model_name_hint), "", false);
        box.addView(name);

        final String[] kinds = {AiConfig.KIND_3D, AiConfig.KIND_2D_LIVE, AiConfig.KIND_2D_STILL};
        final String[] picked = {AiConfig.KIND_3D};
        String[] labels = {getString(R.string.ul_model_kind_3d),
                getString(R.string.ul_model_kind_2dlive),
                getString(R.string.ul_model_kind_2dstill)};
        LinearLayout segmented = UltronUi.segmented(this, labels, 0,
                new UltronUi.Pick() {
                    @Override
                    public void picked(int index) {
                        picked[0] = kinds[index];
                    }
                });
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = Ui.dp(this, 12);
        box.addView(segmented, segLp);

        final EditText source = input(getString(R.string.ul_model_source_hint), "", false);
        LinearLayout.LayoutParams srcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srcLp.topMargin = Ui.dp(this, 12);
        box.addView(source, srcLp);
        addSource = source;

        final TextView pictureNote = note(getString(R.string.ul_model_picture), 13f, UltronUi.DIM);
        pictureNote.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4), 0);
        box.addView(pictureNote);
        addPictureNote = pictureNote;

        TextView pick = UltronUi.button(this, getString(R.string.ul_model_picture), false);
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickModelPicture();
            }
        });
        LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pickLp.topMargin = Ui.dp(this, 8);
        box.addView(pick, pickLp);

        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.ul_model_add_title)
                .setView(box)
                .setPositiveButton(R.string.ul_model_add, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        String link = source.getText().toString().trim();
                        String id = AiConfig.addModel(AiSettingsActivity.this,
                                name.getText().toString(), picked[0], link);
                        if (id.length() == 0) {
                            Toast.makeText(AiSettingsActivity.this,
                                    R.string.ul_model_invalid, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        Toast.makeText(AiSettingsActivity.this,
                                R.string.ul_model_saved, Toast.LENGTH_SHORT).show();
                        build();
                    }
                })
                .setNegativeButton(R.string.ul_cancel, null)
                .show();
    }

    private void showRenameModel(final String id, String currentName) {
        final EditText name = input(getString(R.string.ul_model_name_hint),
                currentName == null ? "" : currentName, false);
        int pad = Ui.dp(this, 20);
        name.setPadding(pad, pad, pad, pad);
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.ul_model_rename_title)
                .setView(name)
                .setPositiveButton(R.string.ul_model_save, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        AiConfig.renameModel(AiSettingsActivity.this, id,
                                name.getText().toString());
                        build();
                    }
                })
                .setNegativeButton(R.string.ul_cancel, null)
                .show();
    }

    private void pickModelPicture() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_MODEL_PICTURE);
        } catch (Exception e) {
            Toast.makeText(this, R.string.ul_model_pic_failed, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_MODEL_PICTURE && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            String encoded = encodeModelPicture(data.getData());
            if (encoded.length() > 0 && addSource != null) {
                addSource.setText(encoded);
                if (addPictureNote != null) {
                    addPictureNote.setText(R.string.ul_model_picture_ready);
                }
            } else {
                Toast.makeText(this, R.string.ul_model_pic_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    /** Reads a picked picture, shrinks it to 256 px and returns a data URL for the orb page. */
    private String encodeModelPicture(android.net.Uri uri) {
        java.io.InputStream in = null;
        try {
            android.graphics.BitmapFactory.Options bounds =
                    new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return "";
            }
            android.graphics.BitmapFactory.decodeStream(in, null, bounds);
            in.close();
            in = null;
            int sample = 1;
            while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) {
                sample *= 2;
            }
            android.graphics.BitmapFactory.Options opts =
                    new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = sample;
            in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return "";
            }
            android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeStream(in, null, opts);
            if (bitmap == null) {
                return "";
            }
            float scale = Math.min(1f, 256f / Math.max(bitmap.getWidth(), bitmap.getHeight()));
            android.graphics.Bitmap small = scale < 1f
                    ? android.graphics.Bitmap.createScaledBitmap(bitmap,
                    Math.max(1, (int) (bitmap.getWidth() * scale)),
                    Math.max(1, (int) (bitmap.getHeight() * scale)), true)
                    : bitmap;
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 84, bytes);
            if (small != bitmap) {
                small.recycle();
            }
            bitmap.recycle();
            String base64 = android.util.Base64.encodeToString(bytes.toByteArray(),
                    android.util.Base64.NO_WRAP);
            return "data:image/jpeg;base64," + base64;
        } catch (Exception e) {
            return "";
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Exception e) {
                // Already closed.
            }
        }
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
