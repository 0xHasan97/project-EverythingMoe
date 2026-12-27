package com.everythingmoe.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.Toast;

/** Playback manager: picture-in-picture, notifications, the system PiP screen and full screen. */
public class PlaybackManagerActivity extends Activity {

    private LinearLayout content;
    private int paintedTheme;
    private boolean notifBlockedShown;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Themes.apply(this);
        paintedTheme = Themes.stamp(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout[] out = new LinearLayout[1];
        LinearLayout root = ManagerUi.page(this, ManagerUi.PLAYBACK, "Playback manager",
                "Picture-in-picture, notifications and full screen", new Runnable() {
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
        boolean pipAvailable = Build.VERSION.SDK_INT >= 26;
        ManagerUi.addRow(card, ManagerUi.switchRow(this, "Picture-in-picture",
                pipAvailable
                        ? "Leaving the app shrinks the playing video into a floating window"
                        : "Needs Android 8 or newer",
                Extras.pipEnabled(this), pipAvailable,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        Extras.setPipEnabled(PlaybackManagerActivity.this, isChecked);
                    }
                }));

        ManagerUi.addRow(card, ManagerUi.switchRow(this, "Allow notifications",
                "Keeps the page playing off screen, with play and pause in the shade",
                Extras.backgroundPlayback(this), true,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (!isChecked) {
                            // Only Android can revoke a permission, so off hands over to it.
                            Extras.setBackgroundPlayback(PlaybackManagerActivity.this, false);
                            openNotificationSettings();
                        } else if (Extras.notificationsAllowed(PlaybackManagerActivity.this)) {
                            Extras.setBackgroundPlayback(PlaybackManagerActivity.this, true);
                        } else {
                            requestPermissions(
                                    new String[]{"android.permission.POST_NOTIFICATIONS"},
                                    2001);
                        }
                        rebuild();
                    }
                }));
        notifBlockedShown = notificationsBlocked();

        ManagerUi.addRow(card, ManagerUi.linkRow(this, "Player settings",
                "Default speed, seek step, subtitles and background sound",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(PlaybackManagerActivity.this,
                                PlayerSettingsActivity.class));
                    }
                }));

        if (pipAvailable) {
            ManagerUi.addRow(card, ManagerUi.linkRow(this, "Picture-in-picture settings",
                    "The system screen, if floating video is blocked for this app",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            try {
                                startActivity(new Intent(
                                        "android.settings.PICTURE_IN_PICTURE_SETTINGS",
                                        Uri.parse("package:" + getPackageName())));
                            } catch (Exception ignored) {
                            }
                        }
                    }));
        }

        ManagerUi.addRow(card, ManagerUi.switchRow(this, "Full screen status bar",
                "No band over the page, which runs to the very top",
                Extras.fullScreenBar(this), true,
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        Extras.setFullScreenBar(PlaybackManagerActivity.this, isChecked);
                    }
                }));

        content.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private boolean notificationsBlocked() {
        return Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void openNotificationSettings() {
        try {
            Intent intent = new Intent("android.settings.APP_NOTIFICATION_SETTINGS");
            intent.putExtra("android.provider.extra.APP_PACKAGE", getPackageName());
            startActivity(intent);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != 2001) {
            return;
        }
        if (notificationsBlocked()) {
            Extras.setBackgroundPlayback(this, false);
            Toast.makeText(this, "Notifications stay off; the system switch opens next",
                    Toast.LENGTH_LONG).show();
            openNotificationSettings();
        } else {
            Extras.setBackgroundPlayback(this, true);
            Toast.makeText(this, "Notifications are allowed", Toast.LENGTH_SHORT).show();
        }
        rebuild();
    }
}
