package com.everythingmoe.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The black and red Ultron look: cards, rows, pills, buttons and top bars. */
final class UltronUi {

    static final int BG = 0xFF060303;
    static final int CARD = 0xFF1A0A07;
    static final int CARD_STROKE = 0xFF2E1A15;
    static final int CHIP = 0xFF2B140F;
    static final int CHIP_STROKE = 0xFF4A2118;
    static final int TRACK = 0xFF21110D;
    static final int TEXT = 0xFFFFFFFF;
    static final int DIM = 0xFFB8A8A4;
    static final int RED = 0xFFF0382A;
    static final int RED_DARK = 0xFF421410;
    static final int RED_STROKE = 0xFF8A3324;
    static final int PILL = 0xFFF6EDEA;
    static final int PILL_TEXT = 0xFF140807;

    interface Pick {
        void picked(int index);
    }

    private UltronUi() {
    }

    static Drawable round(Context context, int fill, int stroke, float radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.RECTANGLE);
        shape.setColor(fill);
        shape.setCornerRadius(Ui.dp(context, radiusDp));
        if (stroke != 0) {
            shape.setStroke(Math.max(1, Ui.dp(context, 1)), stroke);
        }
        return shape;
    }

    static Drawable circle(int fill, int stroke, boolean withStroke, Context context) {
        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        shape.setColor(fill);
        if (withStroke) {
            shape.setStroke(Math.max(1, Ui.dp(context, 1)), stroke);
        }
        return shape;
    }

    static Drawable radio(Context context, boolean checked) {
        GradientDrawable outer = new GradientDrawable();
        outer.setShape(GradientDrawable.OVAL);
        if (checked) {
            outer.setColor(PILL);
            outer.setStroke(Ui.dp(context, 2), PILL);
        } else {
            outer.setColor(0xFF2A2320);
            outer.setStroke(Ui.dp(context, 1), 0xFF5A4A46);
        }
        if (!checked) {
            return outer;
        }
        GradientDrawable inner = new GradientDrawable();
        inner.setShape(GradientDrawable.OVAL);
        inner.setColor(RED);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{outer, inner});
        int inset = Ui.dp(context, 5);
        layers.setLayerInset(1, inset, inset, inset, inset);
        return layers;
    }

    static TextView word(Context context, CharSequence text, float sp, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setLineSpacing(0f, 1.12f);
        view.setTypeface(bold ? Typeface.DEFAULT_BOLD
                : Typeface.create("sans-serif", Typeface.NORMAL));
        return view;
    }

    static TextView title(Context context, CharSequence text, float sp) {
        TextView view = word(context, text, sp, TEXT, false);
        view.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        return view;
    }

    static LinearLayout screen(Activity activity) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        return root;
    }

    /** Back arrow and the large page title, like the Ultron pages. */
    static LinearLayout topBar(Activity activity, String title, final Runnable back) {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(activity, 12), Ui.dp(activity, 12), Ui.dp(activity, 20), Ui.dp(activity, 10));
        TextView arrow = word(activity, "\u2190", 24f, TEXT, false);
        arrow.setPadding(Ui.dp(activity, 10), Ui.dp(activity, 4), Ui.dp(activity, 16), Ui.dp(activity, 4));
        arrow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (back != null) {
                    back.run();
                }
            }
        });
        bar.addView(arrow);
        bar.addView(title(activity, title, 26f), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return bar;
    }

    static ScrollView scroll(Activity activity, LinearLayout content) {
        ScrollView scroll = new ScrollView(activity);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    static LinearLayout column(Context context, int left, int top, int right, int bottom) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(Ui.dp(context, left), Ui.dp(context, top),
                Ui.dp(context, right), Ui.dp(context, bottom));
        return column;
    }

    static LinearLayout card(Context context) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(context, CARD, CARD_STROKE, 22f));
        card.setClipToOutline(true);
        return card;
    }

    static void divider(LinearLayout card) {
        View line = new View(card.getContext());
        line.setBackgroundColor(CARD_STROKE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(card.getContext(), 1)));
        lp.leftMargin = Ui.dp(card.getContext(), 22);
        lp.rightMargin = Ui.dp(card.getContext(), 22);
        card.addView(line, lp);
    }

    /** One card row: red line icon, title, subtitle and a chevron. */
    static LinearLayout listRow(Context context, int iconRes, String titleText, String subtitle,
                                boolean chevron) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(context, 20), Ui.dp(context, 18), Ui.dp(context, 18), Ui.dp(context, 18));
        if (iconRes != 0) {
            ImageView icon = new ImageView(context);
            icon.setImageResource(iconRes);
            icon.setColorFilter(RED);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                    Ui.dp(context, 26), Ui.dp(context, 26));
            iconLp.rightMargin = Ui.dp(context, 16);
            row.addView(icon, iconLp);
        }
        LinearLayout block = new LinearLayout(context);
        block.setOrientation(LinearLayout.VERTICAL);
        block.addView(word(context, titleText, 19f, TEXT, true));
        if (subtitle != null && subtitle.length() > 0) {
            TextView sub = word(context, subtitle, 13.5f, DIM, false);
            sub.setPadding(0, Ui.dp(context, 2), 0, 0);
            block.addView(sub);
        }
        row.addView(block, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (chevron) {
            TextView arrow = word(context, "\u203A", 24f, 0xFFD8CBC8, false);
            arrow.setPadding(Ui.dp(context, 8), 0, 0, 0);
            row.addView(arrow);
        }
        return row;
    }

    /** A white rounded pill button (primary) or a dark outlined one. */
    static TextView button(Context context, String text, boolean primary) {
        TextView view = word(context, text, 16f, primary ? PILL_TEXT : TEXT, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(Ui.dp(context, 22), Ui.dp(context, 15), Ui.dp(context, 22), Ui.dp(context, 15));
        view.setBackground(primary
                ? round(context, RED_DARK, RED, 28f)
                : round(context, CARD, CARD_STROKE, 28f));
        view.setClickable(true);
        return view;
    }

    /** Segmented pill control: the picked half is off-white with dark text. */
    static LinearLayout segmented(Context context, String[] labels, int selected, final Pick pick) {
        LinearLayout track = new LinearLayout(context);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(round(context, TRACK, CARD_STROKE, 26f));
        track.setPadding(Ui.dp(context, 5), Ui.dp(context, 5), Ui.dp(context, 5), Ui.dp(context, 5));
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean on = i == selected;
            TextView item = word(context, labels[i], 15.5f, on ? PILL_TEXT : DIM, on);
            item.setGravity(Gravity.CENTER);
            item.setPadding(Ui.dp(context, 10), Ui.dp(context, 13), Ui.dp(context, 10), Ui.dp(context, 13));
            item.setBackground(on ? round(context, PILL, PILL, 22f) : null);
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (pick != null && index != selected) {
                        pick.picked(index);
                    }
                }
            });
            track.addView(item, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return track;
    }

    /** A small label above a field or control, like "Language you speak". */
    static TextView caption(Context context, String text) {
        TextView view = word(context, text, 16f, DIM, false);
        view.setPadding(Ui.dp(context, 4), Ui.dp(context, 14), Ui.dp(context, 4), Ui.dp(context, 8));
        return view;
    }

    static TextView field(Context context, String value, String hint, boolean password) {
        TextView view = word(context, value == null || value.length() == 0 ? hint : value,
                17f, value == null || value.length() == 0 ? 0xFF8A7B77 : TEXT, false);
        view.setPadding(Ui.dp(context, 18), Ui.dp(context, 16), Ui.dp(context, 18), Ui.dp(context, 16));
        view.setBackground(round(context, CARD, CARD_STROKE, 16f));
        view.setSingleLine(true);
        view.setInputType(password
                ? android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                : android.text.InputType.TYPE_CLASS_TEXT);
        return view;
    }
}
