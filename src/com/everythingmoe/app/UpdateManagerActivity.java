package com.everythingmoe.app;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;

/** Update manager: automatic installs, one update check and the installer permission. */
public class UpdateManagerActivity extends Activity {

    private LinearLayout content;
    private int paintedTheme;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Themes.apply(this);
        paintedTheme = Themes.stamp(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout[] out = new LinearLayout[1];
        LinearLayout root = ManagerUi.page(this, ManagerUi.UPDATES, "Update manager",
                "Automatic updates, checks and installer access", new Runnable() {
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
        if (content != null) {
            rebuild();
        }
    }

    private void rebuild() {
        content.removeAllViews();
        LinearLayout card = ManagerUi.card(this);
        ManagerUi.addRow(card, ManagerUi.switchRow(this, "Install updates automatically",
                "Downloads the new APK and opens the Android installer",
                AppUpdater.autoUpdate(this), true,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        AppUpdater.setAutoUpdate(UpdateManagerActivity.this, isChecked);
                        if (isChecked) {
                            AppUpdater.check(UpdateManagerActivity.this, false, null);
                        }
                    }
                }));

        ManagerUi.addRow(card, ManagerUi.linkRow(this, "Check for updates",
                AppUpdater.buildName(this) + " \u00b7 " + Brand.appName(this) + " "
                        + AppUpdater.currentVersion(this) + " \u00b7 "
                        + AppUpdater.lastCheckedLabel(this),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        AppUpdater.check(UpdateManagerActivity.this, false,
                                new AppUpdater.Listener() {
                                    @Override
                                    public void onResult(String message) {
                                        rebuild();
                                    }
                                });
                    }
                }));

        ManagerUi.addRow(card, ManagerUi.linkRow(this, "Installs from this app",
                AppUpdater.canInstall(this)
                        ? "Allowed by Android"
                        : "Blocked; tap to allow the update installer",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        AppUpdater.openInstallPermission(UpdateManagerActivity.this);
                    }
                }));

        content.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }
}
