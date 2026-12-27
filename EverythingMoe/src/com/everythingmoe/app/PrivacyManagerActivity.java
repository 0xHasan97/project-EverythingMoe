package com.everythingmoe.app;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebViewDatabase;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.io.File;

/** Privacy manager: screenshots, all files access, site data and the app reset. */
public class PrivacyManagerActivity extends Activity {

    private LinearLayout content;
    private int paintedTheme;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Extras.applySecureScreens(this);
        Themes.apply(this);
        paintedTheme = Themes.stamp(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout[] out = new LinearLayout[1];
        LinearLayout root = ManagerUi.page(this, ManagerUi.PRIVACY, "Privacy manager",
                "Screenshots, file access, cookies and reset", new Runnable() {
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
        ManagerUi.addRow(card, ManagerUi.switchRow(this, "Block screenshots",
                "Browser, players and the toolbox hide their content from screenshots and recent apps",
                Extras.secureScreens(this), true,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        Extras.setSecureScreens(PrivacyManagerActivity.this, isChecked);
                    }
                }));
        ManagerUi.addRow(card, ManagerUi.switchRow(this, "All files access",
                "Opt-in: lets the Files screens browse every folder. Off means Android's system folder picker is used instead",
                Extras.allFilesEnabled(this), true,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        Extras.setAllFilesEnabled(PrivacyManagerActivity.this, isChecked);
                        if (isChecked) {
                            AllFiles.ask(PrivacyManagerActivity.this);
                        }
                    }
                }));
        ManagerUi.addRow(card, ManagerUi.linkRow(this, "Clear cookies and site data",
                "Signs you out everywhere; the directory and its settings stay",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        confirmClearData();
                    }
                }));
        ManagerUi.addRow(card, ManagerUi.linkRow(this, "Reset app settings",
                "Every switch and custom rule goes back to its default",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        confirmReset();
                    }
                }));
        content.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void confirmClearData() {
        Pop.of(this)
                .heading("Clear cookies and site data")
                .body("Every site signs out and forgets its settings. The directory, your "
                        + "NSFW choice and your extensions are not touched.")
                .action("Clear", Ui.RED, new Runnable() {
                    @Override
                    public void run() {
                        clearSiteData();
                    }
                })
                .action("Cancel", Ui.TEXT_DIM, null)
                .show();
    }

    @SuppressWarnings("deprecation")
    private void clearSiteData() {
        CookieManager cookies = CookieManager.getInstance();
        cookies.removeAllCookies(null);
        cookies.flush();
        WebStorage.getInstance().deleteAllData();
        WebViewDatabase database = WebViewDatabase.getInstance(this);
        database.clearFormData();
        database.clearHttpAuthUsernamePassword();
        deleteTree(getCacheDir());
        Toast.makeText(this, "Cookies and site data cleared", Toast.LENGTH_SHORT).show();
    }

    private void confirmReset() {
        Pop.of(this)
                .heading("Reset app settings")
                .body("Userscripts are kept as files; every switch and custom rule goes "
                        + "back to its default.")
                .action("Reset", Ui.RED, new Runnable() {
                    @Override
                    public void run() {
                        WarpVpn.stop(PrivacyManagerActivity.this);
                        DnsVpnService.stop(PrivacyManagerActivity.this);
                        Extras.prefs(PrivacyManagerActivity.this).edit().clear().apply();
                        Blocker.warmUp(getApplicationContext());
                        rebuild();
                        Toast.makeText(PrivacyManagerActivity.this, "Settings reset",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .action("Cancel", Ui.TEXT_DIM, null)
                .show();
    }

    private int deleteTree(File file) {
        if (file == null || !file.exists()) {
            return 0;
        }
        if (file.isFile()) {
            return file.delete() ? 1 : 0;
        }
        File[] children = file.listFiles();
        int removed = 0;
        if (children != null) {
            for (File child : children) {
                removed += deleteTree(child);
            }
        }
        file.delete();
        return removed;
    }
}
