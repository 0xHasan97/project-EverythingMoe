package com.everythingmoe.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.Locale;

/** App security manager: what lock is on, its methods and the lock settings window. */
public class SecurityManagerActivity extends Activity {

    private LinearLayout content;
    private int paintedTheme;
    private boolean resumedOnce;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Themes.apply(this);
        paintedTheme = Themes.stamp(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout[] out = new LinearLayout[1];
        LinearLayout root = ManagerUi.page(this, ManagerUi.SECURITY, "App security manager",
                "App lock, pattern, PIN and fingerprint", new Runnable() {
                    @Override
                    public void run() {
                        finish();
                    }
                }, out);
        content = out[0];
        setContentView(root);
        SystemBars.install(this, root);
        rebuild();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (paintedTheme != Themes.stamp(this)) {
            recreate();
            return;
        }
        if (resumedOnce && content != null) {
            rebuild();
        } else {
            resumedOnce = true;
        }
    }

    private void rebuild() {
        content.removeAllViews();
        LinearLayout card = ManagerUi.card(this);
        boolean locked = Security.enabled(this);
        ManagerUi.addRow(card, lockRow("App lock",
                locked ? Security.methodName(this) + ", asked again after "
                        + Security.delayName(this).toLowerCase(Locale.US)
                        : "Off - the app opens straight to the directory",
                locked));
        // The two ways in are only ever made while the lock is being turned on, so a
        // line with no method behind it is not a lock at all: the pill stays "Off".
        boolean pinInUse = locked && (Security.method(this) == Security.PIN
                || Security.method(this) == Security.FINGERPRINT_PIN);
        boolean patternInUse = locked && (Security.method(this) == Security.PATTERN
                || Security.method(this) == Security.FINGERPRINT_PATTERN);
        ManagerUi.addRow(card, securityRow("Pattern lock",
                Security.hasPattern(this)
                        ? (patternInUse ? "Drawn when the app opens"
                                : "Saved, not the lock in use")
                        : "Off - a pattern is made when the lock is turned on",
                patternInUse));
        ManagerUi.addRow(card, securityRow("PIN protection",
                Security.hasPin(this)
                        ? (pinInUse ? "Asked, " + Security.pinLength(this) + " digits"
                                : "Saved, not the lock in use")
                        : "Off - a PIN is made when the lock is turned on",
                pinInUse));
        ManagerUi.addRow(card, securityRow("Fingerprint",
                Biometrics.supported(this)
                        ? (Biometrics.inUse(this)
                                ? "The phone's own sheet, with "
                                        + (Security.hasPattern(this) ? "the pattern"
                                                : "the PIN") + " as the way back"
                                : "Available, not in use")
                        : Biometrics.reason(this),
                Security.usesFingerprint(this)));
        ManagerUi.addRow(card, ManagerUi.linkRow(this, "Lock settings",
                "Turning it on, the wait before the lock, the recovery code",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SecurityManagerActivity.this,
                                AppLockActivity.class));
                    }
                }));
        content.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** One switch row; it opens the lock screen and the switch shows what is true now. */
    private View lockRow(String title, String subtitle, boolean on) {
        LinearLayout line = ManagerUi.textRow(this, title, subtitle);
        Switch toggle = new Switch(this);
        toggle.setShowText(false);
        Ui.styleSwitch(toggle);
        toggle.setChecked(on);
        toggle.setClickable(false);
        toggle.setFocusable(false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.leftMargin = Ui.dp(this, 10);
        line.addView(toggle, params);
        line.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SecurityManagerActivity.this, AppLockActivity.class));
            }
        });
        return line;
    }

    /** A row whose state sits on the right as a pill, and that opens the lock screen. */
    private View securityRow(String title, String subtitle, boolean on) {
        LinearLayout line = ManagerUi.textRow(this, title, subtitle);
        TextView pill = Ui.label(this, on ? "On" : "Off", 10.5f,
                on ? Ui.ON_ACCENT : Ui.TEXT_DIM, true);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        pill.setBackground(Ui.rounded(this, on ? Ui.ACCENT : Ui.SURFACE_ALT,
                on ? Ui.ACCENT : Ui.STROKE, 9f));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.leftMargin = Ui.dp(this, 10);
        params.rightMargin = Ui.dp(this, 4);
        line.addView(pill, params);
        line.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SecurityManagerActivity.this, AppLockActivity.class));
            }
        });
        return line;
    }
}
