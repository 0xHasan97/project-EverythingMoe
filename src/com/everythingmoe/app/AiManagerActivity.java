package com.everythingmoe.app;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * The AI manager, laid out like Ultron's Settings page: AI and keys, Your PC, Voice and
 * language, Conversation, Look and theme, Support Ultron, About and help.
 */
public class AiManagerActivity extends Activity {

    private LinearLayout content;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UltronUi.BG);
        getWindow().setNavigationBarColor(UltronUi.BG);

        LinearLayout root = UltronUi.screen(this);
        TextView title = UltronUi.title(this, getString(R.string.ul_settings), 32f);
        title.setPadding(Ui.dp(this, 22), Ui.dp(this, 20), Ui.dp(this, 22), Ui.dp(this, 12));
        root.addView(title);

        content = UltronUi.column(this, 16, 4, 16, 28);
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

    private String versionName() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? "" : info.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private void open(String page) {
        startActivity(new Intent(this, AiSettingsActivity.class)
                .putExtra(AiSettingsActivity.EXTRA_PAGE, page));
    }

    private void build() {
        content.removeAllViews();

        LinearLayout card1 = UltronUi.card(this);
        card1.addView(UltronUi.listRow(this, R.drawable.ic_key,
                getString(R.string.ul_ai_keys), AiKeys.summary(this), true));
        card1.getChildAt(0).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(AiSettingsActivity.PAGE_KEYS);
            }
        });
        UltronUi.divider(card1);
        card1.addView(UltronUi.listRow(this, R.drawable.ic_pc, getString(R.string.ul_your_pc),
                getString(AiKeys.pcLinked(this) ? R.string.ul_linked : R.string.ul_pc_not_linked), true));
        card1.getChildAt(card1.getChildCount() - 1).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(AiSettingsActivity.PAGE_PC);
            }
        });
        addCard(card1);

        LinearLayout card2 = UltronUi.card(this);
        card2.addView(UltronUi.listRow(this, R.drawable.ic_voice,
                getString(R.string.ul_voice_language), AiConfig.languageLabel(this), true));
        card2.getChildAt(0).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(AiSettingsActivity.PAGE_VOICE);
            }
        });
        UltronUi.divider(card2);
        card2.addView(UltronUi.listRow(this, R.drawable.ic_chat,
                getString(R.string.ul_conversation), AiConfig.replyLabel(this), true));
        card2.getChildAt(card2.getChildCount() - 1).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(AiSettingsActivity.PAGE_CONV);
            }
        });
        UltronUi.divider(card2);
        card2.addView(UltronUi.listRow(this, R.drawable.ic_palette,
                getString(R.string.ul_look_theme), AiConfig.lookLabel(this), true));
        card2.getChildAt(card2.getChildCount() - 1).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(AiSettingsActivity.PAGE_LOOK);
            }
        });
        addCard(card2);

        LinearLayout card3 = UltronUi.card(this);
        card3.addView(UltronUi.listRow(this, R.drawable.ic_heart,
                getString(R.string.ul_support), getString(R.string.ul_support_sub), true));
        card3.getChildAt(0).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(AiSettingsActivity.PAGE_SUPPORT);
            }
        });
        UltronUi.divider(card3);
        card3.addView(UltronUi.listRow(this, R.drawable.ic_help, getString(R.string.ul_about),
                getString(R.string.ul_version, versionName()), true));
        card3.getChildAt(card3.getChildCount() - 1).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(AiSettingsActivity.PAGE_ABOUT);
            }
        });
        addCard(card3);
    }

    private void addCard(LinearLayout card) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 14);
        content.addView(card, lp);
    }
}
