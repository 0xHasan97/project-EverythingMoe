package com.everythingmoe.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;

/**
 * Takes one picture of the screen for the AI screen share attach. It runs as a short
 * foreground service (Android needs one for screen capture), saves a JPEG and stops.
 */
public class ScreenShotService extends Service {

    static final String EXTRA_CODE = "code";
    static final String EXTRA_DATA = "data";
    static final String EXTRA_OUT = "out";

    static volatile String lastPath = "";
    static volatile Runnable callback;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(final Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.createNotificationChannel(new NotificationChannel("ai_screen",
                    getString(R.string.ai_notify_channel), NotificationManager.IMPORTANCE_LOW));
        }
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "ai_screen")
                : new Notification.Builder(this);
        Notification notification = builder
                .setContentTitle(getString(R.string.ul_screen_share))
                .setContentText(getString(R.string.ul_screen_capturing))
                .setSmallIcon(R.drawable.ic_screen_share)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(14, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(14, notification);
        }
        final int code = intent.getIntExtra(EXTRA_CODE, 0);
        final Intent data = intent.getParcelableExtra(EXTRA_DATA);
        final String out = intent.getStringExtra(EXTRA_OUT);
        Bg.io(new Runnable() {
            @Override
            public void run() {
                final boolean ok = capture(code, data, out);
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        lastPath = ok ? out : "";
                        Runnable done = callback;
                        callback = null;
                        if (done != null) {
                            done.run();
                        }
                        stopSelf();
                    }
                });
            }
        });
        return START_NOT_STICKY;
    }

    private boolean capture(int code, Intent data, String out) {
        MediaProjection projection = null;
        VirtualDisplay display = null;
        ImageReader reader = null;
        try {
            MediaProjectionManager manager =
                    (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            if (manager == null || data == null || out == null) {
                return false;
            }
            projection = manager.getMediaProjection(code, data);
            if (projection == null) {
                return false;
            }
            projection.registerCallback(new MediaProjection.Callback() {
                // The one picture is taken at once; no long-lived session to clean up.
            }, new Handler(Looper.getMainLooper()));
            DisplayMetrics metrics = getResources().getDisplayMetrics();
            final int width = metrics.widthPixels;
            final int height = metrics.heightPixels;
            reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
            display = projection.createVirtualDisplay("em-shot", width, height,
                    metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.getSurface(), null, null);
            Image image = null;
            for (int i = 0; i < 40 && image == null; i++) {
                image = reader.acquireLatestImage();
                if (image == null) {
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
            }
            if (image == null) {
                return false;
            }
            try {
                Image.Plane plane = image.getPlanes()[0];
                ByteBuffer buffer = plane.getBuffer();
                int pixelStride = plane.getPixelStride();
                int rowStride = plane.getRowStride();
                int rawWidth = rowStride / Math.max(1, pixelStride);
                Bitmap raw = Bitmap.createBitmap(rawWidth, height, Bitmap.Config.ARGB_8888);
                raw.copyPixelsFromBuffer(buffer);
                Bitmap shot = rawWidth == width ? raw : Bitmap.createBitmap(raw, 0, 0, width, height);
                if (shot != raw) {
                    raw.recycle();
                }
                float scale = Math.min(1f, 1024f / Math.max(shot.getWidth(), shot.getHeight()));
                Bitmap small = scale < 1f
                        ? Bitmap.createScaledBitmap(shot,
                                Math.max(1, (int) (shot.getWidth() * scale)),
                                Math.max(1, (int) (shot.getHeight() * scale)), true)
                        : shot;
                if (small != shot) {
                    shot.recycle();
                }
                File file = new File(out);
                File parent = file.getParentFile();
                if (parent != null) {
                    parent.mkdirs();
                }
                FileOutputStream stream = new FileOutputStream(file);
                boolean saved;
                try {
                    saved = small.compress(Bitmap.CompressFormat.JPEG, 82, stream);
                } finally {
                    stream.close();
                }
                small.recycle();
                return saved && file.length() > 0;
            } finally {
                image.close();
            }
        } catch (Exception e) {
            return false;
        } finally {
            if (display != null) {
                display.release();
            }
            if (reader != null) {
                reader.close();
            }
            if (projection != null) {
                projection.stop();
            }
        }
    }
}
