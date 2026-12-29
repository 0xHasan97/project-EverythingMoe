package com.everythingmoe.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Messenger-style chat heads owned by the keep service. They stay on screen after the
 * call screen is closed or swiped away. A tap opens that chat in the app; a drag moves
 * the head, a drop low on the screen removes it.
 */
final class CallHeads {

    static final class Head {
        String peerId = "";
        FrameLayout view;
        TextView badge;
        WindowManager.LayoutParams params;
        int unread;
    }

    private final Context app;
    private final WindowManager wm;
    private final List<Head> heads = new ArrayList<Head>();

    CallHeads(Context context) {
        app = context.getApplicationContext();
        wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
    }

    boolean hasHeads() {
        return !heads.isEmpty();
    }

    /** Redraws every bubble after the sender changes their name or picture. */
    void refresh(CallSession session) {
        for (Head head : heads) {
            fill(head, session);
        }
    }

    /** Recreates the heads that were on screen when the call screen closed. */
    void restore(CallSession session, Map<String, Integer> unreadByPeer) {
        if (unreadByPeer == null) {
            return;
        }
        for (Map.Entry<String, Integer> entry : unreadByPeer.entrySet()) {
            Integer unread = entry.getValue();
            add(session, entry.getKey(), unread == null ? 0 : unread.intValue());
        }
    }

    Head add(final CallSession session, String rawId, int unread) {
        if (session == null || wm == null) {
            return null;
        }
        final String id = CallUtil.safeId(rawId);
        if (id.length() == 0 || !Settings.canDrawOverlays(app)) {
            return null;
        }
        Head existing = find(id);
        if (existing != null) {
            if (unread > 0) {
                existing.unread += unread;
                fill(existing, session);
            }
            return existing;
        }
        final Head head = new Head();
        head.peerId = id;
        head.unread = Math.max(0, unread);
        final int size = dp(60);
        head.view = new FrameLayout(app);
        fill(head, session);
        DisplayMetrics metrics = app.getResources().getDisplayMetrics();
        final int screenWidth = metrics.widthPixels;
        final int screenHeight = metrics.heightPixels;
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        head.params = new WindowManager.LayoutParams(size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        head.params.gravity = Gravity.TOP | Gravity.START;
        int index = heads.size();
        head.params.x = Math.max(0, screenWidth - size - dp(8));
        head.params.y = Math.max(dp(60), Math.min(screenHeight - size - dp(20),
                (int) (screenHeight * 0.45d) + index * dp(70)));
        head.view.setOnTouchListener(new View.OnTouchListener() {
            float downX;
            float downY;
            int baseX;
            int baseY;
            long downAt;
            boolean moved;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (head.view == null || head.params == null || wm == null) {
                    return false;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = event.getRawX();
                    downY = event.getRawY();
                    baseX = head.params.x;
                    baseY = head.params.y;
                    downAt = System.currentTimeMillis();
                    moved = false;
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    int dx = (int) (event.getRawX() - downX);
                    int dy = (int) (event.getRawY() - downY);
                    if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) {
                        moved = true;
                    }
                    if (moved) {
                        head.params.x = Math.max(0, Math.min(screenWidth - size, baseX + dx));
                        head.params.y = Math.max(0, Math.min(screenHeight - size, baseY + dy));
                        wm.updateViewLayout(head.view, head.params);
                    }
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                    if (moved) {
                        if (head.params.y > screenHeight - dp(180)) {
                            remove(head);
                            return true;
                        }
                        head.params.x = head.params.x + size / 2 < screenWidth / 2
                                ? 0 : Math.max(0, screenWidth - size);
                        wm.updateViewLayout(head.view, head.params);
                        return true;
                    }
                    open(head.peerId);
                    return true;
                }
                return false;
            }
        });
        try {
            wm.addView(head.view, head.params);
        } catch (RuntimeException bad) {
            head.view = null;
            return null;
        }
        heads.add(head);
        return head;
    }

    void remove(Head head) {
        if (head == null) {
            return;
        }
        if (head.view != null && head.view.getParent() != null && wm != null) {
            try {
                wm.removeView(head.view);
            } catch (IllegalArgumentException e) {
                // The chat head was already removed.
            }
        }
        head.view = null;
        heads.remove(head);
    }

    void removeAll() {
        for (Head head : new ArrayList<Head>(heads)) {
            remove(head);
        }
        heads.clear();
    }

    private Head find(String id) {
        for (Head head : heads) {
            if (head.peerId.equals(id)) {
                return head;
            }
        }
        return null;
    }

    private void open(String peerId) {
        CallNotify.cancelMessage(app, peerId);
        Intent open = new Intent(app, CallActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        open.putExtra(CallNotify.EXTRA_PEER, peerId);
        try {
            app.startActivity(open);
        } catch (RuntimeException bad) {
            // The overlay permission is still on, so the next tap opens the chat.
        }
    }

    /** Draws the sender photo and unread badge inside one chat-head bubble. */
    private void fill(Head head, CallSession session) {
        if (head == null || head.view == null || session == null) {
            return;
        }
        head.view.removeAllViews();
        final String name = session.displayName(head.peerId);
        head.view.setContentDescription("Chat head " + name
                + (head.unread > 0 ? ", " + head.unread + " new message" : ""));
        head.view.setBackground(Ui.circle(Ui.ACCENT, 30f));
        Bitmap bitmap = null;
        byte[] photo = session.storedPhoto(head.peerId);
        if (photo != null && photo.length > 0) {
            bitmap = BitmapFactory.decodeByteArray(photo, 0, photo.length);
        }
        if (bitmap != null) {
            ImageView image = new ImageView(app);
            image.setImageBitmap(bitmap);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setClipToOutline(true);
            image.setBackground(Ui.circle(0xFF2A3442, 27f));
            head.view.addView(image, new FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER));
        } else {
            String initial = name == null || name.trim().length() == 0 ? "?"
                    : name.trim().substring(0, 1).toUpperCase(Locale.US);
            TextView letter = Ui.label(app, initial, 22f, 0xFFFFFFFF, true);
            letter.setGravity(Gravity.CENTER);
            letter.setBackground(Ui.circle(Ui.paletteColor(name == null ? "Float User" : name), 27f));
            head.view.addView(letter, new FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER));
        }
        head.badge = Ui.label(app, head.unread > 99 ? "99+" : String.valueOf(head.unread),
                10f, 0xFFFFFFFF, true);
        head.badge.setGravity(Gravity.CENTER);
        head.badge.setSingleLine(true);
        head.badge.setBackground(Ui.circle(Ui.RED, 11f));
        head.badge.setPadding(dp(2), 0, dp(2), 0);
        head.badge.setVisibility(head.unread > 0 ? View.VISIBLE : View.GONE);
        head.view.addView(head.badge, new FrameLayout.LayoutParams(
                dp(24), dp(24), Gravity.TOP | Gravity.END));
    }

    private int dp(int value) {
        return Ui.dp(app, value);
    }
}
