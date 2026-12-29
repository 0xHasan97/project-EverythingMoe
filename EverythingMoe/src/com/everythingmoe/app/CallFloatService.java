package com.everythingmoe.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/** Keeps the floating chat window alive while another app is in front. */
public class CallFloatService extends Service {

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.createNotificationChannel(
                    new NotificationChannel("call_float", "Floating chat", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, CallActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 4, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "call_float")
                : new Notification.Builder(this);
        Notification notification = builder
                .setContentTitle("Offline chat is floating")
                .setContentText("Tap to open the call screen")
                .setSmallIcon(R.drawable.ic_chat)
                .setContentIntent(pending)
                .build();
        startForeground(12, notification);
        CallActivity screen = CallActivity.active;
        if (screen == null || !screen.isFloating()) {
            // Restarted after the system killed the app: there is no floating window left.
            stopForeground(true);
            stopSelf();
        }
        return START_NOT_STICKY;
    }
}
