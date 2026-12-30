package com.everythingmoe.app;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Shared look for the manager windows: each manager has its own icon, a title the user
 * can rename (kept in the same preferences as the other switches) and the same cards
 * and rows as Settings.
 */
final class ManagerUi {

    static final String THEME = "theme";
    static final String TOOLS = "tools";
    static final String PLAYBACK = "playback";
    static final String UPDATES = "updates";
    static final String PRIVACY = "privacy";
    static final String SECURITY = "security";
    static final String DOWNLOADS = "downloads";
    static final String WIFI = "wifi";
    static final String STORAGE = "storage";
    static final String BACKUP = "backup";
    static final String CALL = "call";
    static final String AI = "ai";

    private ManagerUi() {
    }

    /** A distinct symbol for each manager, shown before its name in Settings and its window. */
    static String icon(String id) {
        if (THEME.equals(id)) {
            return "\uD83C\uDFA8";
        }
        if (TOOLS.equals(id)) {
            return "\u2699\uFE0F";
        }
        if (PLAYBACK.equals(id)) {
            return "\u25B6\uFE0F";
        }
        if (UPDATES.equals(id)) {
            return "\u2B06\uFE0F";
        }
        if (PRIVACY.equals(id)) {
            return "\uD83D\uDEE1\uFE0F";
        }
        if (SECURITY.equals(id)) {
            return "\uD83D\uDD12";
        }
        if (DOWNLOADS.equals(id)) {
            return "\u2B07\uFE0F";
        }
        if (WIFI.equals(id)) {
            return "\uD83D\uDCF6";
        }
        if (STORAGE.equals(id)) {
            return "\uD83D\uDCBE";
        }
        if (BACKUP.equals(id)) {
            return "\u2601\uFE0F";
        }
        if (CALL.equals(id)) {
            return "\uD83D\uDCDE";
        }
        if (AI.equals(id)) {
            return "\uD83E\uDD16";
        }
        return "\u25CF";
    }

    static String title(Context context, String id, String fallback) {
        String saved = Extras.prefs(context).getString("managerName_" + id, "");
        if (saved == null) {
            return fallback;
        }
        saved = saved.trim();
        return saved.length() == 0 ? fallback : saved;
    }

    static void setTitle(Context context, String id, String value) {
        String clean = value == null ? "" : value.trim();
        if (clean.length() > 120) {
            clean = clean.substring(0, 120);
        }
        if (clean.length() == 0) {
            Extras.prefs(context).edit().remove("managerName_" + id).apply();
        } else {
            Extras.prefs(context).edit().putString("managerName_" + id, clean).apply();
        }
    }

    static void rename(final Activity activity, final String id, final String fallback,
                       final Runnable after) {
        Menus.prompt(activity, "Rename manager", "Manager name",
                title(activity, id, fallback), "Save", new Menus.Text() {
                    @Override
                    public void done(String value) {
                        setTitle(activity, id, value);
                        if (after != null) {
                            after.run();
                        }
                    }
                });
    }

    private static TextView badge(Context context, String id, int sizeDp) {
        TextView badge = Ui.label(context, icon(id), sizeDp >= 40 ? 19f : 17f, Ui.TEXT, false);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(Ui.rounded(context, Ui.SURFACE_ALT, Ui.STROKE, 12f));
        return badge;
    }

    /** The top bar of a manager window: back, icon, editable name, subtitle and rename pencil. */
    static View header(final Activity activity, final String id, final String fallbackTitle,
                       String subtitle, final Runnable back) {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(activity, 8), Ui.dp(activity, 8), Ui.dp(activity, 16), Ui.dp(activity, 8));

        TextView arrow = Ui.label(activity, R.string.lbl_sym_2190, 22f, Ui.TEXT, false);
        arrow.setPadding(Ui.dp(activity, 10), Ui.dp(activity, 4), Ui.dp(activity, 10), Ui.dp(activity, 4));
        arrow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (back != null) {
                    back.run();
                } else {
                    activity.finish();
                }
            }
        });
        bar.addView(arrow);

        int badgeSize = Ui.dp(activity, 38);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(badgeSize, badgeSize);
        badgeLp.rightMargin = Ui.dp(activity, 10);
        bar.addView(badge(activity, id, 38), badgeLp);

        LinearLayout titles = new LinearLayout(activity);
        titles.setOrientation(LinearLayout.VERTICAL);
        final TextView name = Ui.label(activity, title(activity, id, fallbackTitle),
                20f, Ui.TEXT, true);
        titles.addView(name);
        String sub = subtitle == null ? "" : subtitle;
        titles.addView(Ui.label(activity, sub, 11f, Ui.TEXT_DIM, false));
        bar.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView rename = editIcon(activity, 36, 8);
        rename.setContentDescription("Rename manager");
        rename.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rename(activity, id, fallbackTitle, new Runnable() {
                    @Override
                    public void run() {
                        name.setText(title(activity, id, fallbackTitle));
                    }
                });
            }
        });
        bar.addView(rename);
        return bar;
    }

    /** One manager row in Settings: icon, editable name, status line and chevron. */
    static View managerRow(final Activity activity, final String id, final String fallbackTitle,
                           String subtitle, final View.OnClickListener open) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(activity, 14), Ui.dp(activity, 12), Ui.dp(activity, 12), Ui.dp(activity, 12));

        int badgeSize = Ui.dp(activity, 40);
        row.addView(badge(activity, id, 40), new LinearLayout.LayoutParams(badgeSize, badgeSize));

        LinearLayout block = new LinearLayout(activity);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPadding(Ui.dp(activity, 12), 0, 0, 0);
        final TextView nameView = Ui.label(activity, title(activity, id, fallbackTitle),
                14.5f, Ui.TEXT, false);
        block.addView(nameView);
        if (subtitle != null) {
            TextView sub = Ui.label(activity, subtitle, 11f, Ui.TEXT_DIM, false);
            sub.setPadding(0, Ui.dp(activity, 3), 0, 0);
            block.addView(sub);
        }
        row.addView(block, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView edit = editIcon(activity, 34, 8);
        edit.setContentDescription("Rename manager");
        edit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rename(activity, id, fallbackTitle, new Runnable() {
                    @Override
                    public void run() {
                        nameView.setText(title(activity, id, fallbackTitle));
                    }
                });
            }
        });
        row.addView(edit);
        row.addView(Ui.label(activity, R.string.lbl_sym_203a, 20f, Ui.TEXT_DIM, false));
        row.setOnClickListener(open);
        row.setClickable(true);
        return row;
    }

    /** The pencil every manager row and header uses to rename its title. */
    private static ImageView editIcon(Context context, int sizeDp, int padDp) {
        ImageView view = new ImageView(context);
        view.setImageResource(R.drawable.ic_edit);
        view.setColorFilter(Ui.ACCENT);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setPadding(Ui.dp(context, padDp), Ui.dp(context, padDp),
                Ui.dp(context, padDp), Ui.dp(context, padDp));
        view.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(context, sizeDp),
                Ui.dp(context, sizeDp)));
        view.setBackground(Ui.rounded(context, Ui.SURFACE_ALT, Ui.STROKE, 10f));
        return view;
    }

    static LinearLayout card(Context context) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(context, Ui.SURFACE, Ui.STROKE, 16f));
        card.setPadding(0, Ui.dp(context, 4), 0, Ui.dp(context, 4));
        return card;
    }

    /** Adds one row to a card with the hairline above it, like Settings. */
    static void addRow(LinearLayout card, View row) {
        if (card.getChildCount() > 0) {
            View line = new View(card.getContext());
            line.setBackgroundColor(Ui.STROKE);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.leftMargin = Ui.dp(card.getContext(), 16);
            lp.rightMargin = Ui.dp(card.getContext(), 16);
            card.addView(line, lp);
        }
        card.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    static View switchRow(final Activity host, String title, String subtitle, boolean checked,
                          boolean enabled, CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(host, 16), Ui.dp(host, 11), Ui.dp(host, 10), Ui.dp(host, 11));

        LinearLayout block = new LinearLayout(host);
        block.setOrientation(LinearLayout.VERTICAL);
        block.addView(Ui.label(host, title, 14f, Ui.TEXT, false));
        if (subtitle != null) {
            TextView sub = Ui.label(host, subtitle, 11f, Ui.TEXT_DIM, false);
            sub.setPadding(0, Ui.dp(host, 3), 0, 0);
            block.addView(sub);
        }
        row.addView(block, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Switch toggle = new Switch(host);
        toggle.setShowText(false);
        Ui.styleSwitch(toggle);
        toggle.setChecked(checked);
        toggle.setEnabled(enabled);
        toggle.setOnCheckedChangeListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(host, 8);
        row.addView(toggle, lp);

        if (!enabled) {
            block.setAlpha(0.45f);
            toggle.setAlpha(0.35f);
            return row;
        }
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggle.setChecked(!toggle.isChecked());
            }
        });
        row.setClickable(true);
        return row;
    }

    static LinearLayout textRow(Activity host, String title, String subtitle) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(host, 16), Ui.dp(host, 12), Ui.dp(host, 14), Ui.dp(host, 12));

        LinearLayout block = new LinearLayout(host);
        block.setOrientation(LinearLayout.VERTICAL);
        block.addView(Ui.label(host, title, 14f, Ui.TEXT, false));
        if (subtitle != null) {
            TextView sub = Ui.label(host, subtitle, 11f, Ui.TEXT_DIM, false);
            sub.setPadding(0, Ui.dp(host, 3), 0, 0);
            block.addView(sub);
        }
        row.addView(block, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    static View linkRow(Activity host, String title, String subtitle,
                        View.OnClickListener listener) {
        LinearLayout row = textRow(host, title, subtitle);
        row.addView(Ui.label(host, R.string.lbl_sym_203a, 20f, Ui.TEXT_DIM, false));
        row.setOnClickListener(listener);
        row.setClickable(true);
        return row;
    }

    /** Standard manager window body: header plus a scrolling page padded like Settings. */
    static LinearLayout page(Activity activity, String id, String fallbackTitle, String subtitle,
                             final Runnable back, LinearLayout[] contentOut) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background(activity));
        root.addView(header(activity, id, fallbackTitle, subtitle, back));

        ScrollView scroll = new ScrollView(activity);
        scroll.setClipToPadding(false);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(activity, 16), Ui.dp(activity, 4), Ui.dp(activity, 16), Ui.dp(activity, 28));
        scroll.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (contentOut != null && contentOut.length > 0) {
            contentOut[0] = content;
        }
        return root;
    }
}
