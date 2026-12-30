package com.everythingmoe.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Full-screen assistant chat: text, voice input and spoken replies. */
public class AiChatActivity extends Activity {

    private static final int REQ_SPEECH = 42;
    private static final int REQ_MIC = 43;

    private int paintedTheme;
    private LinearLayout messages;
    private ScrollView scroll;
    private EditText input;
    private TextView sendButton;
    private TextView micButton;
    private LinearLayout hintCard;
    private boolean busy;
    private boolean listening;
    private TextToSpeech tts;
    private boolean ttsReady;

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
        titles.addView(Ui.label(this, R.string.ai_chat_title, 20f, Ui.TEXT, true));
        titles.addView(Ui.label(this, R.string.ai_chat_sub, 11f, Ui.TEXT_DIM, false));
        bar.addView(titles);
        root.addView(bar);

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 16));
        scroll.addView(messages, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        hintCard = new LinearLayout(this);
        hintCard.setOrientation(LinearLayout.VERTICAL);
        hintCard.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 14f));
        hintCard.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        hintCard.addView(Ui.label(this, R.string.ai_chat_hint, 12f, Ui.TEXT_DIM, false));
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.setMargins(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 8));
        root.addView(hintCard, hintLp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 14));
        input = new EditText(this);
        input.setHint(R.string.ai_input_hint);
        input.setHintTextColor(Ui.HINT);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(14f);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setBackground(Ui.rounded(this, Ui.SURFACE_ALT, Ui.STROKE, 12f));
        input.setPadding(Ui.dp(this, 12), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11));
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
        sendButton = button(getString(R.string.ai_send), true);
        sendButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendFromInput();
            }
        });
        row.addView(sendButton, slot(8));
        micButton = button(getString(R.string.ai_mic), false);
        micButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                listen();
            }
        });
        row.addView(micButton, slot(8));
        root.addView(row);

        setContentView(root);
        SystemBars.install(this, root);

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
        if (!busy) {
            rebuildMessages();
        }
        hintCard.setVisibility(AiConfig.configured(this) ? View.GONE : View.VISIBLE);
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

    private void rebuildMessages() {
        messages.removeAllViews();
        List<AiChat.Msg> history = AiChat.history(this);
        if (history.isEmpty()) {
            addBubble("assistant", getString(R.string.ai_welcome));
            return;
        }
        for (AiChat.Msg msg : history) {
            addBubble(msg.role, msg.content);
        }
    }

    private TextView addBubble(String role, String text) {
        boolean user = "user".equals(role);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setPadding(0, Ui.dp(this, 5), 0, 0);
        TextView view = Ui.label(this, text, 14f, user ? Ui.ON_ACCENT : Ui.TEXT, false);
        view.setBackground(Ui.rounded(this, user ? Ui.ACCENT : Ui.SURFACE_ALT,
                user ? Ui.ACCENT : Ui.STROKE, 14f));
        view.setPadding(Ui.dp(this, 12), Ui.dp(this, 9), Ui.dp(this, 12), Ui.dp(this, 9));
        view.setTextIsSelectable(true);
        int max = Math.min(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 100),
                Ui.dp(this, 320));
        view.setMaxWidth(max);
        wrap.addView(view);
        wrap.setGravity(user ? Gravity.END : Gravity.START);
        messages.addView(wrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final ScrollView target = scroll;
        target.post(new Runnable() {
            @Override
            public void run() {
                target.fullScroll(View.FOCUS_DOWN);
            }
        });
        return view;
    }

    private void scrollDown() {
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private void sendFromInput() {
        if (busy) {
            return;
        }
        final String text = input.getText().toString().trim();
        if (text.length() == 0) {
            return;
        }
        busy = true;
        sendButton.setEnabled(false);
        sendButton.setAlpha(0.5f);
        input.setText("");
        addBubble("user", text);
        final TextView pending = addBubble("assistant", getString(R.string.ai_thinking));
        AiChat.send(getApplicationContext(), text, new AiChat.Listener() {
            @Override
            public void onReply(final String reply) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) {
                            return;
                        }
                        busy = false;
                        sendButton.setEnabled(true);
                        sendButton.setAlpha(1f);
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

    private void speak(String text) {
        if (!AiConfig.speakReplies(this) || tts == null || !ttsReady
                || text == null || text.length() == 0) {
            return;
        }
        try {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "em-ai");
        } catch (Exception e) {
            // Speech engine stopped between the ready check and the call.
        }
    }

    private void listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (listening) {
            return;
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.assistant_listening));
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
        try {
            startActivityForResult(intent, REQ_SPEECH);
        } catch (ActivityNotFoundException e) {
            addBubble("assistant", getString(R.string.assistant_no_voice));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                listen();
            } else {
                addBubble("assistant", getString(R.string.ai_mic_needed));
            }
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
        input.setText(results.get(0));
        sendFromInput();
    }

    private TextView button(String text, boolean primary) {
        TextView view = Ui.label(this, text, 14f, primary ? Ui.ON_ACCENT : Ui.TEXT, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(Ui.dp(this, 13), Ui.dp(this, 11), Ui.dp(this, 13), Ui.dp(this, 11));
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
}
