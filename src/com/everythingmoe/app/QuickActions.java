package com.everythingmoe.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.provider.AlarmClock;

import java.util.List;
import java.util.Locale;

/** Native phone actions: torch, battery, media volume, timer, alarm and opening an app. */
final class QuickActions {

    private QuickActions() {
    }

    static boolean hasTorch(Context context) {
        return torchCamera(context) != null;
    }

    static void setTorch(Context context, boolean on) {
        String id = torchCamera(context);
        if (id == null) {
            return;
        }
        CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) {
            return;
        }
        try {
            manager.setTorchMode(id, on);
        } catch (Exception e) {
            // Camera is busy or not allowed right now: leave the light as it is.
        }
    }

    private static String torchCamera(Context context) {
        CameraManager manager = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) {
            return null;
        }
        String fallback = null;
        try {
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics info = manager.getCameraCharacteristics(id);
                Boolean flash = info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (!Boolean.TRUE.equals(flash)) {
                    continue;
                }
                Integer facing = info.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    return id;
                }
                if (fallback == null) {
                    fallback = id;
                }
            }
        } catch (Exception e) {
            return null;
        }
        return fallback;
    }

    /** Battery percent 0..100, or -1 when the phone does not report it. */
    static int batteryPercent(Context context) {
        BatteryManager manager = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
        if (manager == null) {
            return -1;
        }
        try {
            int value = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            return value < 0 || value > 100 ? -1 : value;
        } catch (Exception e) {
            return -1;
        }
    }

    static boolean charging(Context context) {
        BatteryManager manager = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
        if (manager == null) {
            return false;
        }
        try {
            return manager.isCharging();
        } catch (Exception e) {
            return false;
        }
    }

    static int mediaVolume(Context context) {
        AudioManager manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        return manager == null ? 0 : manager.getStreamVolume(AudioManager.STREAM_MUSIC);
    }

    static int mediaMax(Context context) {
        AudioManager manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        return manager == null ? 0 : manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
    }

    /** Moves media volume by one step and returns the new level. */
    static int stepVolume(Context context, int delta) {
        AudioManager manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (manager == null) {
            return 0;
        }
        int max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int next = Math.max(0, Math.min(max, manager.getStreamVolume(AudioManager.STREAM_MUSIC) + delta));
        try {
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, next, AudioManager.FLAG_SHOW_UI);
        } catch (Exception e) {
            // Do Not Disturb or a device policy can block the change.
        }
        return next;
    }

    /** Sets media volume as a percent of the maximum and returns the new level. */
    static int setVolumePercent(Context context, int percent) {
        AudioManager manager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (manager == null) {
            return 0;
        }
        int max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int next = Math.round(max * Math.max(0, Math.min(100, percent)) / 100f);
        try {
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, next,
                    AudioManager.FLAG_SHOW_UI);
        } catch (Exception e) {
            // Do Not Disturb or a device policy can block the change.
        }
        return next;
    }

    static boolean setTimer(Context context, int seconds) {
        if (seconds <= 0) {
            return false;
        }
        Intent intent = new Intent(AlarmClock.ACTION_SET_TIMER);
        intent.putExtra(AlarmClock.EXTRA_LENGTH, seconds);
        intent.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        intent.putExtra(AlarmClock.EXTRA_MESSAGE, "EverythingMoe");
        return launchClock(context, intent);
    }

    static boolean setAlarm(Context context, int hour, int minute) {
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
            return false;
        }
        Intent intent = new Intent(AlarmClock.ACTION_SET_ALARM);
        intent.putExtra(AlarmClock.EXTRA_HOUR, hour);
        intent.putExtra(AlarmClock.EXTRA_MINUTES, minute);
        intent.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        intent.putExtra(AlarmClock.EXTRA_MESSAGE, "EverythingMoe");
        return launchClock(context, intent);
    }

    private static boolean launchClock(Context context, Intent intent) {
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        try {
            context.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        } catch (SecurityException e) {
            return false;
        }
    }

    /**
     * Opens the installed app whose label or package matches the query best. Returns the
     * launcher label that was opened, or null when nothing matches.
     */
    static String openApp(Context context, String query) {
        if (query == null) {
            return null;
        }
        String want = query.trim().toLowerCase(Locale.US);
        if (want.length() == 0) {
            return null;
        }
        PackageManager pm = context.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps;
        try {
            apps = pm.queryIntentActivities(main, 0);
        } catch (Exception e) {
            return null;
        }
        String own = context.getPackageName();
        ResolveInfo best = null;
        String bestLabel = null;
        int bestScore = 0;
        for (ResolveInfo info : apps) {
            if (info.activityInfo == null || own.equals(info.activityInfo.packageName)) {
                continue;
            }
            String label = String.valueOf(info.loadLabel(pm));
            String lower = label.toLowerCase(Locale.US);
            String pkg = info.activityInfo.packageName.toLowerCase(Locale.US);
            int score = 0;
            if (lower.equals(want)) {
                score = 5;
            } else if (lower.startsWith(want)) {
                score = 4;
            } else if (lower.contains(want)) {
                score = 3;
            } else if (want.contains(lower)) {
                score = 2;
            } else if (pkg.equals(want) || pkg.endsWith("." + want) || pkg.contains(want)) {
                score = 1;
            }
            if (score > bestScore) {
                bestScore = score;
                best = info;
                bestLabel = label;
            }
        }
        if (best == null) {
            return null;
        }
        Intent launch = new Intent(Intent.ACTION_MAIN);
        launch.addCategory(Intent.CATEGORY_LAUNCHER);
        launch.setClassName(best.activityInfo.packageName, best.activityInfo.name);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            context.startActivity(launch);
            return bestLabel;
        } catch (Exception e) {
            return null;
        }
    }
}
