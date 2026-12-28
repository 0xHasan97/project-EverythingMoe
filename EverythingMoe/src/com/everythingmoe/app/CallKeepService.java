package com.everythingmoe.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/** Keeps the offline call link alive while the app is in the background. */
public class CallKeepService extends Service {

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.createNotificationChannel(
                    new NotificationChannel("call_keep", "Offline call link", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, CallActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 5, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "call_keep")
                : new Notification.Builder(this);
        Notification notification = builder
                .setContentTitle("Offline call link is running")
                .setContentText("Tap to open chats and calls")
                .setSmallIcon(R.drawable.ic_chat)
                .setContentIntent(pending)
                .build();
        startForeground(13, notification);
        return START_NOT_STICKY;
    }
}
