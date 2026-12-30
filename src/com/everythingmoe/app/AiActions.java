package com.everythingmoe.app;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Runs one parsed command and returns the reply text. Safe to call from a worker thread. */
final class AiActions {

    private AiActions() {
    }

    static String runText(Context context, String text) {
        return run(context, Commands.parse(text));
    }

    @SuppressWarnings("EnumSwitchStatementWhichMissesCases")
    static String run(Context context, Commands.Command cmd) {
        switch (cmd.kind) {
            case TORCH_ON:
                return torch(context, true);
            case TORCH_OFF:
                return torch(context, false);
            case TORCH_TOGGLE:
                return torch(context, true);
            case VOLUME_UP:
                QuickActions.stepVolume(context, 1);
                return volume(context);
            case VOLUME_DOWN:
                QuickActions.stepVolume(context, -1);
                return volume(context);
            case VOLUME_SET:
                QuickActions.setVolumePercent(context, cmd.value);
                return volume(context);
            case BATTERY: {
                int percent = QuickActions.batteryPercent(context);
                if (percent < 0) {
                    return context.getString(R.string.assistant_unknown);
                }
                return context.getString(R.string.assistant_reply_battery, percent,
                        context.getString(QuickActions.charging(context)
                                ? R.string.assistant_charging : R.string.assistant_on_battery));
            }
            case TIMER: {
                boolean ok = QuickActions.setTimer(context, cmd.value);
                if (!ok) {
                    return context.getString(R.string.assistant_timer_fail);
                }
                if (cmd.value < 60) {
                    return context.getString(R.string.assistant_reply_timer_sec, cmd.value);
                }
                return context.getString(R.string.assistant_reply_timer_min,
                        Math.max(1, Math.round(cmd.value / 60f)));
            }
            case ALARM: {
                int hour = cmd.value / 60;
                int minute = cmd.value % 60;
                boolean ok = QuickActions.setAlarm(context, hour, minute);
                return ok ? context.getString(R.string.assistant_reply_alarm, hour, minute)
                        : context.getString(R.string.assistant_alarm_fail);
            }
            case OPEN_APP: {
                String opened = QuickActions.openApp(context, cmd.text);
                return opened != null ? context.getString(R.string.assistant_reply_opened, opened)
                        : context.getString(R.string.assistant_reply_no_app, cmd.text);
            }
            case WAKE: {
                boolean ok = NetTools.wakeOnLan(context, cmd.text);
                return ok ? context.getString(R.string.assistant_reply_wake_ok, cmd.text)
                        : context.getString(R.string.assistant_wake_fail);
            }
            case SCAN:
                return scan(context);
            case HELP:
                return Commands.help();
            case PILOT_TAP:
                return PilotService.run(context, cmd) ? context.getString(R.string.ai_pilot_tap,
                        cmd.value, cmd.value2) : context.getString(R.string.ai_pilot_off);
            case PILOT_SWIPE:
                return PilotService.run(context, cmd) ? context.getString(R.string.ai_pilot_swipe)
                        : context.getString(R.string.ai_pilot_off);
            case PILOT_SCROLL:
                return PilotService.run(context, cmd)
                        ? context.getString("up".equals(cmd.text) ? R.string.ai_pilot_scroll_up
                        : R.string.ai_pilot_scroll_down) : context.getString(R.string.ai_pilot_off);
            case PILOT_BACK:
                return PilotService.run(context, cmd) ? context.getString(R.string.ai_pilot_back)
                        : context.getString(R.string.ai_pilot_off);
            case PILOT_HOME:
                return PilotService.run(context, cmd) ? context.getString(R.string.ai_pilot_home)
                        : context.getString(R.string.ai_pilot_off);
            case PILOT_RECENTS:
                return PilotService.run(context, cmd) ? context.getString(R.string.ai_pilot_recents)
                        : context.getString(R.string.ai_pilot_off);
            case PILOT_TYPE:
                return PilotService.run(context, cmd) ? context.getString(R.string.ai_pilot_typed)
                        : context.getString(R.string.ai_pilot_off);
            case PILOT_WAIT:
                return PilotService.run(context, cmd)
                        ? context.getString(R.string.ai_pilot_waited, cmd.value / 1000) : "";
            default:
                return context.getString(R.string.assistant_reply_unknown);
        }
    }

    private static String torch(Context context, boolean on) {
        if (!QuickActions.hasTorch(context)) {
            return context.getString(R.string.assistant_reply_no_torch);
        }
        QuickActions.setTorch(context, on);
        return context.getString(on ? R.string.assistant_reply_torch_on
                : R.string.assistant_reply_torch_off);
    }

    private static String volume(Context context) {
        return context.getString(R.string.assistant_volume_line,
                QuickActions.mediaVolume(context), QuickActions.mediaMax(context));
    }

    private static String scan(final Context context) {
        final CountDownLatch latch = new CountDownLatch(1);
        final List<String> hits = Collections.synchronizedList(new ArrayList<String>());
        final int[] count = new int[]{-1};
        NetTools.scan(new NetTools.ScanListener() {
            @Override
            public void found(String ip, int port) {
                hits.add(ip + ":" + port);
            }

            @Override
            public void done(int found) {
                count[0] = found;
                latch.countDown();
            }
        });
        try {
            if (!latch.await(35, TimeUnit.SECONDS)) {
                return context.getString(R.string.ai_scan_timeout);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return context.getString(R.string.ai_scan_timeout);
        }
        if (count[0] < 0) {
            return context.getString(R.string.assistant_scan_fail);
        }
        if (hits.isEmpty()) {
            return context.getString(R.string.assistant_scan_empty);
        }
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < hits.size() && i < 30; i++) {
            if (i > 0) {
                list.append(", ");
            }
            list.append(hits.get(i));
        }
        return context.getString(R.string.ai_scan_found, hits.size(), list.toString());
    }
}
