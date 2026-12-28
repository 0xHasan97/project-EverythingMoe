package com.everythingmoe.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Notifications for offline messages, incoming calls and active calls. */
final class CallNotify {

    static final String EXTRA_PEER = "em_call_peer";
    static final String EXTRA_ACTION = "em_call_action";

    private static final String CH_MESSAGE = "call_messages";
    private static final String CH_CALL = "call_calls";
    private static final String CH_ACTIVE = "call_active";
    private static final int ID_INCOMING = 21;
    private static final int ID_ACTIVE = 22;
    private static final int FLAGS = PendingIntent.FLAG_UPDATE_CURRENT
            | PendingIntent.FLAG_IMMUTABLE;

    private CallNotify() {
    }

    private static NotificationManager manager(Context context) {
        return (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    private static void channels(Context context) {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationManager manager = manager(context);
        if (manager == null) {
            return;
        }
        NotificationChannel message = new NotificationChannel(
                CH_MESSAGE, "Offline messages", NotificationManager.IMPORTANCE_HIGH);
        message.enableVibration(true);
        manager.createNotificationChannel(message);
        NotificationChannel call = new NotificationChannel(
                CH_CALL, "Offline calls", NotificationManager.IMPORTANCE_HIGH);
        call.enableVibration(true);
        manager.createNotificationChannel(call);
        manager.createNotificationChannel(new NotificationChannel(
                CH_ACTIVE, "Active offline call", NotificationManager.IMPORTANCE_LOW));
    }

    private static int messageId(String peerId) {
        return 1000 + (Math.abs(peerId == null ? 0 : peerId.hashCode()) % 5000);
    }

    private static PendingIntent openCall(Context context, int request, String extra, String value) {
        Intent open = new Intent(context, CallActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (extra != null && value != null) {
            open.putExtra(extra, value);
        }
        return PendingIntent.getActivity(context, request, open, FLAGS);
    }

    private static Notification.Builder builder(Context context, String channel) {
        return Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, channel)
                : new Notification.Builder(context);
    }

    /** New message from a saved or connected phone. */
    static void message(Context context, String peerId, String name, String text) {
        if (!Extras.notificationsAllowed(context) || peerId == null || peerId.length() == 0) {
            return;
        }
        channels(context);
        NotificationManager manager = manager(context);
        if (manager == null) {
            return;
        }
        int id = messageId(peerId);
        String safeName = name == null || name.length() == 0 ? "Friend" : name;
        String safeText = text == null || text.length() == 0 ? "New message" : text;
        PendingIntent open = openCall(context, 3000 + (id % 1000), EXTRA_PEER, peerId);
        Notification notification = builder(context, CH_MESSAGE)
                .setContentTitle(safeName)
                .setContentText(safeText)
                .setStyle(new Notification.BigTextStyle().bigText(safeText))
                .setSmallIcon(R.drawable.ic_chat)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setPriority(Notification.PRIORITY_HIGH)
                .build();
        manager.notify(id, notification);
    }

    static void cancelMessage(Context context, String peerId) {
        if (peerId == null || peerId.length() == 0) {
            return;
        }
        NotificationManager manager = manager(context);
        if (manager != null) {
            manager.cancel(messageId(peerId));
        }
    }

    /** Incoming audio or video call with Accept and Decline actions. */
    static void incomingCall(Context context, String name, boolean video) {
        if (!Extras.notificationsAllowed(context)) {
            return;
        }
        channels(context);
        NotificationManager manager = manager(context);
        if (manager == null) {
            return;
        }
        String safeName = name == null || name.length() == 0 ? "Friend" : name;
        PendingIntent open = openCall(context, 3101, null, null);
        PendingIntent accept = openCall(context, 3102, EXTRA_ACTION, "accept");
        PendingIntent decline = openCall(context, 3103, EXTRA_ACTION, "decline");
        Notification notification = builder(context, CH_CALL)
                .setContentTitle(video ? "Incoming video call" : "Incoming audio call")
                .setContentText(safeName + " \u00b7 Offline")
                .setSmallIcon(video ? R.drawable.ic_vc : R.drawable.ic_call)
                .setContentIntent(open)
                .setAutoCancel(false)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_CALL)
                .setPriority(Notification.PRIORITY_HIGH)
                .addAction(R.drawable.ic_call, "Accept", accept)
                .addAction(R.drawable.ic_cm, "Decline", decline)
                .build();
        manager.notify(ID_INCOMING, notification);
    }

    static void clearIncoming(Context context) {
        NotificationManager manager = manager(context);
        if (manager != null) {
            manager.cancel(ID_INCOMING);
        }
    }

    /** Active or outgoing call with the live time as the text. */
    static void ongoingCall(Context context, String name, boolean video, String status) {
        if (!Extras.notificationsAllowed(context)) {
            return;
        }
        channels(context);
        NotificationManager manager = manager(context);
        if (manager == null) {
            return;
        }
        String safeName = name == null || name.length() == 0 ? "Friend" : name;
        String safeStatus = status == null ? "" : status;
        PendingIntent open = openCall(context, 3104, null, null);
        Notification notification = builder(context, CH_ACTIVE)
                .setContentTitle((video ? "Video call" : "Audio call") + " with " + safeName)
                .setContentText(safeStatus.length() == 0 ? "Offline call" : safeStatus)
                .setSmallIcon(video ? R.drawable.ic_vc : R.drawable.ic_call)
                .setContentIntent(open)
                .setAutoCancel(false)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_CALL)
                .setPriority(Notification.PRIORITY_LOW)
                .build();
        manager.notify(ID_ACTIVE, notification);
    }

    static void cancelCall(Context context) {
        NotificationManager manager = manager(context);
        if (manager != null) {
            manager.cancel(ID_INCOMING);
            manager.cancel(ID_ACTIVE);
        }
    }
}
