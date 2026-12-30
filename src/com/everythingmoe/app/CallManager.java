package com.everythingmoe.app;

import android.Manifest;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.YuvImage;
import android.hardware.Camera;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

/**
 * The offline audio and video call: rings the other phone through the encrypted
 * Wi-Fi Direct link, carries two-way voice and camera frames, and records the call
 * into the app's recordings folder. Ported from the Air app's call screen.
 */
final class CallManager {

    private static final int AUDIO_RATE = 16000;
    private static final int AUDIO_CHUNK = 1280;
    private static final int CALL_BG = 0xFF0B0F14;
    private static final int CALL_TEXT = 0xFFFFFFFF;
    private static final int CALL_DIM = 0xB3FFFFFF;
    private static final int CALL_RED = 0xFFE5484D;
    private static final int CALL_GREEN = 0xFF27A664;
    private static final int CALL_ACCENT = 0xFF2E7DFF;

    private final CallActivity host;
    private final CallSession session;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LinkedBlockingDeque<byte[]> play = new LinkedBlockingDeque<byte[]>(12);
    private final LinkedBlockingDeque<byte[]> mix = new LinkedBlockingDeque<byte[]>(6);

    private volatile int state;
    private volatile boolean video;
    private volatile boolean mute;
    private volatile boolean speaker;
    private volatile boolean camOff;
    private volatile boolean busy;
    private volatile boolean remoteBusy;
    private volatile boolean wantAccept;
    private volatile boolean wantDecline;
    private volatile boolean myRec;
    private volatile boolean peerRec;
    private volatile boolean front = true;
    private long began;
    private long recBegan;
    private Dialog dlg;
    private TextView info;
    private TextView badge;
    private ImageView remote;
    private ImageView self;
    private LinearLayout buttons;
    private LinearLayout line;
    private Camera cam;
    private SurfaceTexture surface;
    private RandomAccessFile wav;
    private CallMp4 mp4;
    private int previewWidth = 640;
    private int previewHeight = 480;
    private int notedSecond = -1;

    CallManager(CallActivity host, CallSession session) {
        this.host = host;
        this.session = session;
    }

    boolean active() {
        return state != 0;
    }

    private TextView labelView(String value, float sp, int color, boolean medium) {
        return Ui.label(host, value, sp, color, medium);
    }

    private void send(char control, byte[] data) {
        session.sendCall((byte) control, data);
    }

    private boolean permitted(boolean wantsCamera, int request) {
        boolean audio = host.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
        boolean camera = !wantsCamera
                || host.checkSelfPermission(Manifest.permission.CAMERA)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (audio && camera) {
            return true;
        }
        List<String> ask = new ArrayList<String>();
        if (!audio) {
            ask.add(Manifest.permission.RECORD_AUDIO);
        }
        if (!camera) {
            ask.add(Manifest.permission.CAMERA);
        }
        host.requestPermissions(ask.toArray(new String[0]), request);
        return false;
    }

    void call(boolean wantsVideo) {
        if (!session.ready()) {
            host.say("Connect to this partner first to start an offline call.");
            return;
        }
        if (state != 0) {
            return;
        }
        if (!permitted(wantsVideo, wantsVideo ? 10 : 9)) {
            return;
        }
        if (host.isFloating()) {
            host.front();
            host.dock();
        }
        video = wantsVideo;
        wantAccept = false;
        wantDecline = false;
        state = 1;
        screen();
        CallNotify.ongoingCall(host, host.callDisplayName(), wantsVideo, "Calling\u2026");
        byte[] mode = new byte[1];
        mode[0] = (byte) (wantsVideo ? 1 : 0);
        send('O', mode);
        timeout();
    }

    private void timeout() {
        final Dialog watched = dlg;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (watched == dlg && (state == 1 || state == 2)) {
                    end(true);
                }
            }
        }, 40000L);
    }

    void accept() {
        if (state == 0 || state == 1) {
            // The call screen woke from a notification before the ring signal arrived.
            wantAccept = true;
            wantDecline = false;
            return;
        }
        if (state != 2) {
            return;
        }
        wantAccept = false;
        if (permitted(video, 11)) {
            send('A', new byte[0]);
            connected();
        }
    }

    /** Decline from a notification; the ring signal may still be on its way. */
    void decline() {
        if (state == 0 || state == 1) {
            wantAccept = false;
            wantDecline = true;
            return;
        }
        end(true);
    }

    /** Called from the network reader with the decrypted call payload. */
    void receive(byte[] payload) {
        if (payload == null || payload.length == 0) {
            return;
        }
        final char control = (char) payload[0];
        final byte[] data = Arrays.copyOfRange(payload, 1, payload.length);
        if (control == 'P') {
            if (state != 3 || !play.offerLast(data)) {
                if (state == 3) {
                    play.pollFirst();
                    play.offerLast(data);
                }
            }
            return;
        }
        if (control == 'V') {
            if (state != 3 || data.length <= 1 || remoteBusy) {
                return;
            }
            remoteBusy = true;
            final byte[] copy = data;
            try {
                Bg.image(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            int quarter = copy[0] & 0xFF;
                            Bitmap decoded = BitmapFactory.decodeByteArray(copy, 1, copy.length - 1);
                            final Bitmap turned = turn(decoded, quarter * 90);
                            if (turned == null) {
                                return;
                            }
                            CallMp4 recorder = mp4;
                            if (recorder != null) {
                                recorder.setFrame(turned);
                            }
                            host.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (remote != null) {
                                        remote.setImageBitmap(turned);
                                    }
                                }
                            });
                        } catch (Throwable bad) {
                            // One damaged frame is dropped; the next frame continues.
                        } finally {
                            remoteBusy = false;
                        }
                    }
                });
            } catch (RuntimeException rejected) {
                remoteBusy = false;
            }
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                if (control == 'O') {
                    if (state == 0) {
                        if (wantDecline) {
                            wantDecline = false;
                            wantAccept = false;
                            CallNotify.clearIncoming(host);
                            send('D', new byte[0]);
                            return;
                        }
                        if (host.isFloating()) {
                            host.front();
                            host.dock();
                        }
                        video = data.length > 0 && data[0] == 1;
                        state = 2;
                        screen();
                        CallNotify.incomingCall(host, host.callDisplayName(), video);
                        timeout();
                        if (wantAccept) {
                            accept();
                        }
                    } else {
                        send('D', new byte[0]);
                    }
                } else if (control == 'A' && state == 1) {
                    connected();
                } else if ((control == 'D' || control == 'E') && state != 0) {
                    end(false);
                } else if (control == 'R' && state == 3) {
                    peerRec = data.length > 0 && data[0] == 1;
                    if (peerRec && !myRec) {
                        recBegan = System.currentTimeMillis();
                    }
                }
            }
        });
    }

    private void screen() {
        host.hideKeyboard();
        dlg = new Dialog(host, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dlg.setCancelable(false);
        FrameLayout frame = new FrameLayout(host);
        frame.setBackgroundColor(CALL_BG);
        frame.setKeepScreenOn(true);

        remote = new ImageView(host);
        remote.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(remote, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = new LinearLayout(host);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setGravity(Gravity.CENTER_HORIZONTAL);
        top.setPadding(0, host.dp(56), host.dp(24), 0);
        top.addView(host.face(session.peerPhoto(), host.callDisplayName(), 88));
        TextView name = Ui.label(host, host.callDisplayName(), 22f, CALL_TEXT, true);
        name.setPadding(0, host.dp(10), 0, 0);
        top.addView(name);
        info = labelView("Offline call", 15f, CALL_DIM, false);
        info.setPadding(0, host.dp(4), 0, 0);
        top.addView(info);
        badge = labelView("", 15f, 0xFFFF8FA3, true);
        badge.setPadding(0, host.dp(4), 0, 0);
        top.addView(badge);
        frame.addView(top, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        self = new ImageView(host);
        self.setScaleType(ImageView.ScaleType.CENTER_CROP);
        self.setBackground(Ui.rounded(host, 0xFF1A222E, 0x55FFFFFF, 12f));
        self.setClipToOutline(true);
        self.setVisibility(video ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams selfParams = new FrameLayout.LayoutParams(host.dp(100), host.dp(140),
                Gravity.TOP | Gravity.END);
        selfParams.setMargins(0, host.dp(48), host.dp(16), 0);
        frame.addView(self, selfParams);
        self.setOnTouchListener(new View.OnTouchListener() {
            float startX;
            float startY;
            float baseX;
            float baseY;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    startX = event.getRawX();
                    startY = event.getRawY();
                    baseX = view.getTranslationX();
                    baseY = view.getTranslationY();
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    view.setTranslationX(baseX + event.getRawX() - startX);
                    view.setTranslationY(baseY + event.getRawY() - startY);
                }
                return true;
            }
        });

        buttons = new LinearLayout(host);
        buttons.setOrientation(LinearLayout.VERTICAL);
        buttons.setPadding(host.dp(10), 0, host.dp(10), host.dp(28));
        frame.addView(buttons, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));
        controls();
        dlg.setContentView(frame);
        dlg.show();
        tick(dlg);
    }

    private void addButton(String text, boolean danger, Runnable click) {
        if (line == null || line.getChildCount() == 3) {
            line = new LinearLayout(host);
            buttons.addView(line, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        int fill = danger ? CALL_RED : 0xB31B2532;
        int stroke = danger ? 0xFFFF8E92 : 0x44FFFFFF;
        TextView button = Ui.label(host, text, 13f, CALL_TEXT, true);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setBackground(Ui.rounded(host, fill, stroke, 24f));
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                click.run();
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, host.dp(52), 1f);
        params.setMargins(host.dp(5), host.dp(5), host.dp(5), host.dp(5));
        line.addView(button, params);
    }

    private void controls() {
        if (buttons == null) {
            return;
        }
        buttons.removeAllViews();
        line = null;
        if (state == 2) {
            addButton("Decline", true, new Runnable() {
                @Override
                public void run() {
                    end(true);
                }
            });
            addButton("Accept", false, new Runnable() {
                @Override
                public void run() {
                    accept();
                }
            });
            return;
        }
        if (state == 3) {
            addButton(mute ? "Unmute" : "Mute", false, new Runnable() {
                @Override
                public void run() {
                    mute = !mute;
                    controls();
                }
            });
            addButton(speaker ? "Earpiece" : "Speaker", false, new Runnable() {
                @Override
                public void run() {
                    speaker = !speaker;
                    audio().setSpeakerphoneOn(speaker);
                    controls();
                }
            });
            addButton(myRec ? "\u25A0 Stop rec" : "\u25CF Record", false, new Runnable() {
                @Override
                public void run() {
                    record(!myRec);
                    controls();
                }
            });
            if (video) {
                addButton("Flip", false, new Runnable() {
                    @Override
                    public void run() {
                        front = !front;
                        camera(true);
                    }
                });
                addButton(camOff ? "Camera on" : "Camera off", false, new Runnable() {
                    @Override
                    public void run() {
                        camOff = !camOff;
                        camera(!camOff);
                        controls();
                    }
                });
            }
        }
        addButton("End call", true, new Runnable() {
            @Override
            public void run() {
                end(true);
            }
        });
    }

    private void tick(final Dialog dialog) {
        if (dialog != dlg) {
            return;
        }
        long now = System.currentTimeMillis();
        long seconds = (now - began) / 1000L;
        String mode = video ? "Video" : "Audio";
        String status;
        if (state == 1) {
            status = "Calling\u2026";
        } else if (state == 2) {
            status = "Incoming";
        } else {
            status = String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
            int section = (int) (seconds / 3L);
            if (section != notedSecond) {
                notedSecond = section;
                CallNotify.ongoingCall(host, host.callDisplayName(), video, status);
            }
        }
        info.setText("Offline " + mode + " Call \u00b7 " + status);
        long recSeconds = (now - recBegan) / 1000L;
        if (myRec || peerRec) {
            String dot = (now / 500L) % 2 == 0 ? "\u25CF" : "\u25CB";
            badge.setText(String.format(Locale.US, "%s REC \u00B7 %02d:%02d",
                    dot, recSeconds / 60, recSeconds % 60));
        } else {
            badge.setText("");
        }
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                tick(dialog);
            }
        }, 500L);
    }

    private AudioManager audio() {
        return (AudioManager) host.getSystemService(Context.AUDIO_SERVICE);
    }

    private void connected() {
        state = 3;
        began = System.currentTimeMillis();
        notedSecond = -1;
        CallNotify.clearIncoming(host);
        CallNotify.ongoingCall(host, host.callDisplayName(), video, "Connected");
        peerRec = false;
        myRec = false;
        camOff = false;
        mute = false;
        speaker = video;
        remoteBusy = false;
        busy = false;
        play.clear();
        AudioManager manager = audio();
        if (manager != null) {
            manager.setMode(AudioManager.MODE_IN_COMMUNICATION);
            manager.setSpeakerphoneOn(speaker);
        }
        controls();
        if (video) {
            camera(true);
        }
        Bg.start(new Runnable() {
            @Override
            public void run() {
                AudioRecord recorder = null;
                try {
                    int min = AudioRecord.getMinBufferSize(AUDIO_RATE, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT);
                    recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                            AUDIO_RATE, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, Math.max(4096, min));
                    try {
                        if (AcousticEchoCanceler.isAvailable()) {
                            AcousticEchoCanceler echo = AcousticEchoCanceler.create(
                                    recorder.getAudioSessionId());
                            if (echo != null) {
                                echo.setEnabled(true);
                            }
                        }
                        if (NoiseSuppressor.isAvailable()) {
                            NoiseSuppressor noise = NoiseSuppressor.create(
                                    recorder.getAudioSessionId());
                            if (noise != null) {
                                noise.setEnabled(true);
                            }
                        }
                    } catch (Exception effect) {
                        // The call still works without the optional audio effects.
                    }
                    recorder.startRecording();
                    byte[] buffer = new byte[AUDIO_CHUNK];
                    long started = began;
                    while (state == 3 && started == began) {
                        int read = recorder.read(buffer, 0, buffer.length);
                        if (read > 0) {
                            byte[] out = Arrays.copyOf(buffer, read);
                            if (mute) {
                                Arrays.fill(out, (byte) 0);
                            }
                            send('P', out);
                            writeMix(out);
                        }
                    }
                } catch (Exception e) {
                    // The microphone ended the call audio; the call screen stays up.
                } finally {
                    if (recorder != null) {
                        recorder.release();
                    }
                }
            }
        });
        Bg.start(new Runnable() {
            @Override
            public void run() {
                AudioTrack track = null;
                try {
                    int min = AudioTrack.getMinBufferSize(AUDIO_RATE, AudioFormat.CHANNEL_OUT_MONO,
                            AudioFormat.ENCODING_PCM_16BIT);
                    track = new AudioTrack(AudioManager.STREAM_MUSIC, AUDIO_RATE,
                            AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                            Math.max(2560, min), AudioTrack.MODE_STREAM);
                    track.play();
                    long started = began;
                    while (state == 3 && started == began) {
                        byte[] packet = play.poll(100L, TimeUnit.MILLISECONDS);
                        if (packet != null) {
                            track.write(packet, 0, packet.length);
                            if (!mix.offerLast(packet)) {
                                mix.pollFirst();
                                mix.offerLast(packet);
                            }
                        }
                    }
                } catch (Exception e) {
                    // The speaker stopped; the call can still be ended on screen.
                } finally {
                    if (track != null) {
                        track.release();
                    }
                }
            }
        });
    }

    private static byte[] littleEndian(int value) {
        return new byte[]{(byte) value, (byte) (value >> 8), (byte) (value >> 16), (byte) (value >> 24)};
    }

    private synchronized void writeMix(byte[] local) {
        byte[] remoteAudio = mix.pollFirst();
        if (wav == null && mp4 == null) {
            return;
        }
        byte[] mixed = local.clone();
        if (remoteAudio != null) {
            for (int i = 0; i + 1 < mixed.length && i + 1 < remoteAudio.length; i += 2) {
                short a = (short) ((mixed[i] & 255) | (mixed[i + 1] << 8));
                short b = (short) ((remoteAudio[i] & 255) | (remoteAudio[i + 1] << 8));
                int sum = Math.max(-32768, Math.min(32767, a + b));
                mixed[i] = (byte) sum;
                mixed[i + 1] = (byte) (sum >> 8);
            }
        }
        if (mp4 != null) {
            mp4.put(mixed);
        } else {
            try {
                wav.write(mixed);
            } catch (IOException e) {
                // A failed write stops this recording only.
            }
        }
    }

    private synchronized void record(boolean start) {
        if (start == myRec || state != 3) {
            return;
        }
        try {
            if (start) {
                File folder = session.recordingsDir();
                folder.mkdirs();
                mix.clear();
                String name = "call_" + System.currentTimeMillis();
                if (video) {
                    mp4 = new CallMp4(new File(folder, name + ".mp4"));
                    mp4.start();
                } else {
                    wav = new RandomAccessFile(new File(folder, name + ".wav"), "rw");
                    wav.write(new byte[44]);
                }
                if (!peerRec) {
                    recBegan = System.currentTimeMillis();
                }
            } else if (mp4 != null) {
                mp4.finish();
                mp4 = null;
            } else if (wav != null) {
                int length = ((int) wav.length()) - 44;
                wav.seek(0L);
                wav.writeBytes("RIFF");
                wav.write(littleEndian(length + 36));
                wav.writeBytes("WAVEfmt ");
                wav.write(littleEndian(16));
                wav.write(littleEndian(65537));
                wav.write(littleEndian(AUDIO_RATE));
                wav.write(littleEndian(AUDIO_RATE * 2));
                wav.write(littleEndian(1048578));
                wav.writeBytes("data");
                wav.write(littleEndian(length));
                wav.close();
                wav = null;
            }
            myRec = start;
            byte[] flag = new byte[1];
            flag[0] = (byte) (start ? 1 : 0);
            send('R', flag);
        } catch (IOException e) {
            try {
                if (wav != null) {
                    wav.close();
                }
            } catch (IOException closeError) {
                // The recording is already abandoned.
            }
            wav = null;
            myRec = false;
            host.say("Could not record.");
        }
    }

    private static Bitmap turn(Bitmap bitmap, int degrees) {
        if (bitmap == null) {
            return null;
        }
        Matrix matrix = new Matrix();
        matrix.postRotate(degrees);
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
    }

    private Camera.Size previewSize(Camera.Parameters parameters) {
        List<Camera.Size> sizes = parameters.getSupportedPreviewSizes();
        if (sizes == null) {
            return null;
        }
        Camera.Size best = null;
        for (Camera.Size size : sizes) {
            if (size.width == 640 && size.height == 480) {
                return size;
            }
            if (best == null || Math.abs(size.width - 640) < Math.abs(best.width - 640)) {
                best = size;
            }
        }
        return best;
    }

    private void camera(boolean start) {
        if (cam != null) {
            cam.setPreviewCallback(null);
            cam.stopPreview();
            cam.release();
            cam = null;
        }
        if (self != null) {
            self.setImageBitmap(null);
        }
        if (!start || camOff) {
            return;
        }
        try {
            Camera.CameraInfo cameraInfo = new Camera.CameraInfo();
            int chosen = 0;
            boolean found = false;
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, cameraInfo);
                if (cameraInfo.facing == (front ? Camera.CameraInfo.CAMERA_FACING_FRONT
                        : Camera.CameraInfo.CAMERA_FACING_BACK)) {
                    chosen = i;
                    found = true;
                    break;
                }
            }
            if (!found && Camera.getNumberOfCameras() > 0) {
                chosen = 0;
                Camera.getCameraInfo(0, cameraInfo);
            }
            final int quarter = cameraInfo.orientation / 90;
            cam = Camera.open(chosen);
            Camera.Parameters parameters = cam.getParameters();
            Camera.Size size = previewSize(parameters);
            previewWidth = size != null ? size.width : 640;
            previewHeight = size != null ? size.height : 480;
            parameters.setPreviewSize(previewWidth, previewHeight);
            cam.setParameters(parameters);
            try {
                Camera.Size applied = cam.getParameters().getPreviewSize();
                if (applied != null && applied.width > 0 && applied.height > 0) {
                    previewWidth = applied.width;
                    previewHeight = applied.height;
                }
            } catch (RuntimeException unread) {
                // Keep the requested size when the camera will not report the applied one.
            }
            surface = new SurfaceTexture(7);
            cam.setPreviewTexture(surface);
            cam.setPreviewCallback(new Camera.PreviewCallback() {
                long last;

                @Override
                public void onPreviewFrame(final byte[] frame, Camera camera) {
                    if (busy || state != 3 || System.currentTimeMillis() - last < 100) {
                        return;
                    }
                    last = System.currentTimeMillis();
                    busy = true;
                    final byte[] copy = Arrays.copyOf(frame, frame.length);
                    final int frameWidth = previewWidth;
                    final int frameHeight = previewHeight;
                    try {
                        Bg.compute(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    if (copy.length < frameWidth * frameHeight * 3 / 2) {
                                        return;
                                    }
                                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                                    out.write(quarter);
                                    new YuvImage(copy, ImageFormat.NV21, frameWidth, frameHeight, null)
                                            .compressToJpeg(new Rect(0, 0, frameWidth, frameHeight), 45, out);
                                    final byte[] jpeg = out.toByteArray();
                                    session.sendVideo(jpeg);
                                    final Bitmap turned = turn(
                                            BitmapFactory.decodeByteArray(jpeg, 1, jpeg.length - 1),
                                            quarter * 90);
                                    host.runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (cam != null && self != null && turned != null) {
                                                self.setImageBitmap(turned);
                                            }
                                        }
                                    });
                                } catch (Throwable bad) {
                                    // One frame is dropped; the next preview frame continues.
                                } finally {
                                    busy = false;
                                }
                            }
                        });
                    } catch (RuntimeException rejected) {
                        busy = false;
                    }
                }
            });
            cam.startPreview();
        } catch (Exception e) {
            host.say("Camera could not start.");
        }
    }

    void end(boolean tellPeer) {
        if (state == 0) {
            wantAccept = false;
            wantDecline = false;
            return;
        }
        wantAccept = false;
        wantDecline = false;
        record(false);
        if (tellPeer) {
            send(state == 2 ? 'D' : 'E', new byte[0]);
        }
        long seconds = (System.currentTimeMillis() - began) / 1000L;
        String length = state == 3
                ? (seconds < 60 ? seconds + " sec" : (seconds / 60) + " min")
                : "Missed";
        String event = (video ? "Video" : "Audio") + " call \u2022 " + length;
        if (video && cam != null) {
            camera(false);
        }
        state = 0;
        busy = false;
        remoteBusy = false;
        AudioManager manager = audio();
        if (manager != null) {
            manager.setSpeakerphoneOn(false);
            manager.setMode(AudioManager.MODE_NORMAL);
        }
        if (dlg != null) {
            dlg.dismiss();
        }
        dlg = null;
        info = null;
        badge = null;
        remote = null;
        self = null;
        buttons = null;
        line = null;
        CallNotify.cancelCall(host);
        host.addCallEvent(event);
        host.say(event);
    }
}
