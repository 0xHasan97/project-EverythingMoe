package com.everythingmoe.app;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** App level switches, grouped into the sections they belong to. */
public class SettingsActivity extends Activity {

    private LinearLayout content;
    /** The theme this screen was drawn with, so a change can rebuild it. */
    private int paintedTheme;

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
        GooglePhoto.refresh(this, new Runnable() {
            @Override
            public void run() {
                if (!isFinishing()) {
                    rebuild();
                }
            }
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Extras.applySecureScreens(this);
        Themes.apply(this);
        paintedTheme = Themes.stamp(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background(this));

        root.addView(titleBar());

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 16), Ui.dp(this, 0), Ui.dp(this, 16), Ui.dp(this, 28));
        scroll.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        SystemBars.install(this, root);
        Blocker.warmUp(getApplicationContext());
        rebuild();
    }

    private View titleBar() {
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
        titles.addView(Ui.label(this, R.string.lbl_settings, 20f, Ui.TEXT, true));
        titles.addView(Ui.label(this, R.string.lbl_every_switch_in_the, 11f,
                Ui.TEXT_DIM, false));
        bar.addView(titles);
        return bar;
    }

    private void rebuild() {
        content.removeAllViews();
        addProfileSection();
        addAppearanceSection();
        addToolsSection();
        addPlaybackSection();
        addSecuritySection();
        addBackupSection();
        addDownloadsSection();
        addStorageSection();
        addUpdatesSection();
        addPrivacySection();
        addAboutSection();
    }

    private void section(String title) {
        TextView label = Ui.label(this, title.toUpperCase(), 11f, Ui.TEXT_DIM, true);
        label.setLetterSpacing(0.14f);
        label.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4), Ui.dp(this, 8));
        content.addView(label);
    }

    /** One box per section: rows inside it, a hairline between them. */
    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(this, Ui.SURFACE, Ui.STROKE, 16f));
        card.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        card.setLayoutParams(lp);
        content.addView(card);
        return card;
    }

    private void row(LinearLayout card, View row) {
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

    private View linkRow(String title, String subtitle, View.OnClickListener listener) {
        LinearLayout row = rowWithText(title, subtitle);
        TextView arrow = Ui.label(this, R.string.lbl_sym_203a, 20f, Ui.TEXT_DIM, false);
        row.addView(arrow);
        row.setOnClickListener(listener);
        row.setClickable(true);
        return row;
    }

    private View textRow(String title, String subtitle) {
        return rowWithText(title, subtitle);
    }

    private LinearLayout rowWithText(String title, String subtitle) {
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

    @Override
    protected void onStop() {
        super.onStop();
        Sync.autosave(this);
        DriveSync.autosave(this);
    }

    private void addProfileSection() {
        section("Profile");
        LinearLayout card = card();
        row(card, profileRow());
        row(card, googlePasswordsRow());
    }

    /**
     * The passwords are Google's, so the row says where they are rather than implying
     * this app holds a copy. Without an account it already says what the screen will.
     */
    private View googlePasswordsRow() {
        boolean connected = Profiles.googleConnected(this);
        return linkRow("Google Password Manager",
                connected
                        ? "Saved in " + Profiles.googleEmail(this) + " \u00b7 shown by Google"
                        : "No passwords here \u00b7 connect a Google account",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                GooglePasswordsActivity.class));
                    }
                });
    }

    /**
     * The profile as the row that opens it: the same circle the screen inside shows,
     * the name, and the two things that can be done from here.
     */
    private View profileRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));

        int size = Ui.dp(this, 46);
        ImageView photo = new ImageView(this);
        photo.setImageBitmap(Profiles.avatar(this, size));
        photo.setScaleType(ImageView.ScaleType.FIT_XY);
        row.addView(photo, new LinearLayout.LayoutParams(size, size));

        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPadding(Ui.dp(this, 14), 0, 0, 0);
        block.addView(Ui.label(this, Profiles.name(this), 16f, Ui.TEXT, true));

        boolean connected = Profiles.googleConnected(this);
        TextView kind = Ui.label(this, connected
                ? "Google account \u00b7 " + Profiles.googleEmail(this)
                : "Personal profile", 11.5f, Ui.TEXT_DIM, false);
        kind.setPadding(0, Ui.dp(this, 3), 0, 0);
        block.addView(kind);

        TextView hint = Ui.label(this, connected
                ? "Edit profile \u00b7 Google connected"
                : "Edit profile \u00b7 Connect Google", 11f, Ui.HINT, false);
        hint.setPadding(0, Ui.dp(this, 3), 0, 0);
        block.addView(hint);

        row.addView(block, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(Ui.label(this, R.string.lbl_sym_203a, 20f, Ui.TEXT_DIM, false));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SettingsActivity.this, ProfileActivity.class));
            }
        });
        row.setClickable(true);
        return row;
    }

    private void addAppearanceSection() {
        section("Appearance");
        LinearLayout card = card();
        row(card, ManagerUi.managerRow(this, ManagerUi.THEME, "Theme manager",
                Themes.name(Themes.current(this)) + " is in use",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this, ThemesActivity.class));
                    }
                }));
    }

    /**
     * Tools: the settings row is only the door. Blocking, the lists, extensions and
     * userscripts all live inside the tool manager now.
     */
    private void addToolsSection() {
        section("Tools");
        LinearLayout card = card();
        row(card, ManagerUi.managerRow(this, ManagerUi.TOOLS, "Tool manager",
                "Private DNS & VPN, ads & trackers, extensions, userscripts, tools and the offline toolbox",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                ToolManagerActivity.class));
                    }
                }));
        row(card, ManagerUi.managerRow(this, ManagerUi.AI, getString(R.string.ai_manager_title),
                getString(R.string.ai_manager_row_sub),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                AiManagerActivity.class));
                    }
                }));
    }

    private void addPlaybackSection() {
        section("Playback");
        LinearLayout card = card();
        row(card, ManagerUi.managerRow(this, ManagerUi.PLAYBACK, "Playback manager",
                "Picture-in-picture, notifications, PiP settings and full screen status bar",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                PlaybackManagerActivity.class));
                    }
                }));
    }

    private void addBackupSection() {
        section("Backup");
        LinearLayout card = card();
        row(card, ManagerUi.managerRow(this, ManagerUi.BACKUP,
                getString(R.string.lbl_backup_sync),
                Sync.linked(this)
                        ? "Automatic to " + Sync.name(this)
                        : "Encrypted file with settings and offline chats",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this, BackupActivity.class));
                    }
                }));
    }

    private void addDownloadsSection() {
        section("Downloads");
        LinearLayout card = card();
        int active = Downloads.activeCount();
        String subtitle = active > 0
                ? active + (active == 1 ? " file downloading" : " files downloading")
                : "Saved to " + Downloads.folderLabel(this);
        row(card, ManagerUi.managerRow(this, ManagerUi.DOWNLOADS, "Download manager",
                subtitle,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                DownloadsActivity.class));
                    }
                }));
        row(card, ManagerUi.managerRow(this, ManagerUi.WIFI, "Wi-Fi file transfer",
                "Encrypted transfer on this Wi-Fi; off by default, turn it on inside",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                WifiShareActivity.class));
                    }
                }));
    }

    private void addStorageSection() {
        section("Storage");
        LinearLayout card = card();
        row(card, ManagerUi.managerRow(this, ManagerUi.STORAGE,
                getString(R.string.lbl_storage_and_cache),
                "Space used by logos, account photos, the Offline Toolbox and temporary files",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this, StorageActivity.class));
                    }
                }));
    }

    private void addUpdatesSection() {
        section("Updates");
        LinearLayout card = card();
        final String newer = AppUpdater.availableVersion(this);
        row(card, ManagerUi.managerRow(this, ManagerUi.UPDATES, "Update manager",
                Brand.appName(this) + " " + AppUpdater.currentVersion(this) + " \u00b7 "
                        + AppUpdater.buildName(this) + (newer.length() > 0
                                ? " \u00b7 New version " + newer + " is available"
                                : " \u00b7 Up to date"),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                UpdateManagerActivity.class));
                    }
                }));
    }

    private void addSecuritySection() {
        section("App security");
        LinearLayout card = card();
        boolean locked = Security.enabled(this);
        row(card, ManagerUi.managerRow(this, ManagerUi.SECURITY, "App security manager",
                locked ? Security.methodName(this) + ", asked again after "
                        + Security.delayName(this).toLowerCase(java.util.Locale.US)
                        : "Off - app lock, PIN, pattern and fingerprint",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                SecurityManagerActivity.class));
                    }
                }));
    }

    private void addPrivacySection() {
        section("Privacy");
        LinearLayout card = card();
        row(card, ManagerUi.managerRow(this, ManagerUi.PRIVACY, "Privacy manager",
                "Block screenshots, all files access, clear cookies and reset app settings",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                PrivacyManagerActivity.class));
                    }
                }));
    }

    private void addAboutSection() {
        section("About");
        LinearLayout card = card();

        String version = "1.15";
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (info.versionName != null) {
                version = info.versionName;
            }
        } catch (Exception e) {
            // Keep the fallback label when the package manager cannot answer.
        }

        row(card, textRow(Brand.appName(this) + " " + version,
                Catalog.totalSites(this, Extras.nsfwEnabled(this)) + " sites in "
                        + Catalog.sections(this, Extras.nsfwEnabled(this)).size()
                        + " categories"));

        row(card, linkRow("Source code and releases",
                "github.com/0xHasan97/project-EverythingMoe",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openUrl("https://github.com/0xHasan97/project-EverythingMoe");
                    }
                }));
        row(card, linkRow("Share last crash report",
                "Sends the details of the last unexpected crash to an app of your choice",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        CrashLog.share(SettingsActivity.this);
                    }
                }));
    }

    private void openUrl(String url) {
        Intent intent = new Intent(this, BrowserActivity.class);
        intent.putExtra(BrowserActivity.EXTRA_URL, url);
        startActivity(intent);
    }
}
