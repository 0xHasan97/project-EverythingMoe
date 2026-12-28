package com.everythingmoe.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Keeps a screen share alive while the call screen is behind another app. */
public class CallCastService extends Service {

    static final String EXTRA_DATA = "data";

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.createNotificationChannel(
                    new NotificationChannel("call_cast", "Screen share", NotificationManager.IMPORTANCE_LOW));
        }
        Intent open = new Intent(this, CallActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 3, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "call_cast")
                : new Notification.Builder(this);
        Notification notification = builder
                .setContentTitle("Screen share is on")
                .setContentText("Tap to open the call and stop sharing")
                .setSmallIcon(R.drawable.ic_call)
                .setContentIntent(pending)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(11, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(11, notification);
        }
        Intent data = intent == null ? null : intent.getParcelableExtra(EXTRA_DATA);
        int result = intent == null ? 0 : intent.getIntExtra("result", 0);
        CallActivity host = CallActivity.active;
        if (host != null && data != null) {
            host.startCapture(result, data);
        } else {
            stopSelf();
        }
        return START_NOT_STICKY;
    }
}
