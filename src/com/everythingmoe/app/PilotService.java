package com.everythingmoe.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.graphics.Path;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Optional accessibility agent (off until the user turns it on in Android settings).
 * The AI can ask it to tap, swipe, scroll, type, go back/home or open recents.
 */
public class PilotService extends AccessibilityService {

    private static volatile PilotService instance;

    static boolean connected() {
        return instance != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // The agent works on request only; it does not watch the screen.
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    /** Runs one agent command. Returns false when the service is off or the target is missing. */
    static boolean run(Context context, Commands.Command cmd) {
        final PilotService service = instance;
        if (service == null) {
            return false;
        }
        switch (cmd.kind) {
            case PILOT_BACK:
                return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            case PILOT_HOME:
                return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
            case PILOT_RECENTS:
                return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS);
            case PILOT_TAP: {
                Path path = new Path();
                path.moveTo(cmd.value, cmd.value2);
                return service.gesture(path, 60L);
            }
            case PILOT_SWIPE: {
                String[] parts = cmd.text.split(" ");
                if (parts.length != 4) {
                    return false;
                }
                try {
                    Path path = new Path();
                    path.moveTo(Float.parseFloat(parts[0]), Float.parseFloat(parts[1]));
                    path.lineTo(Float.parseFloat(parts[2]), Float.parseFloat(parts[3]));
                    return service.gesture(path, 320L);
                } catch (NumberFormatException e) {
                    return false;
                }
            }
            case PILOT_SCROLL: {
                DisplayMetrics metrics = service.getResources().getDisplayMetrics();
                float x = metrics.widthPixels / 2f;
                float high = metrics.heightPixels * 0.30f;
                float low = metrics.heightPixels * 0.70f;
                Path path = new Path();
                boolean up = "up".equals(cmd.text);
                path.moveTo(x, up ? high : low);
                path.lineTo(x, up ? low : high);
                return service.gesture(path, 320L);
            }
            case PILOT_TYPE: {
                AccessibilityNodeInfo node = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (node == null) {
                    return false;
                }
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        cmd.text);
                boolean done = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
                node.recycle();
                return done;
            }
            case PILOT_WAIT: {
                try {
                    Thread.sleep(Math.max(1, Math.min(cmd.value, 30000)));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return true;
            }
            default:
                return false;
        }
    }

    private boolean gesture(final Path path, final long durationMs) {
        try {
            GestureDescription description = new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(path, 0L, durationMs))
                    .build();
            return dispatchGesture(description, null, null);
        } catch (Exception e) {
            return false;
        }
    }
}
