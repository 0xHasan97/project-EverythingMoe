package com.everythingmoe.app;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;

/**
 * Records the system microphone straight into a WAV file (16 kHz, mono, 16-bit).
 * No Android speech recognition is used: the sound goes to the app as a file.
 */
final class MicRec {

    interface Done {
        /** Called on the main thread with the WAV path, or an empty string on failure. */
        void onDone(String path);
    }

    static final int RATE = 16000;
    private static final long MAX_MS = 60000;

    private AudioRecord record;
    private volatile boolean running;

    boolean recording() {
        return running;
    }

    /** Starts recording. The result goes to out when stop() is called. */
    boolean start(final File out, final Done done) {
        if (running) {
            return true;
        }
        int min = AudioRecord.getMinBufferSize(RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) {
            min = 4096;
        }
        final AudioRecord rec;
        try {
            rec = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(min, 8192));
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                release(rec);
                return false;
            }
            rec.startRecording();
        } catch (Exception e) {
            return false;
        }
        record = rec;
        running = true;
        final Handler main = new Handler(Looper.getMainLooper());
        Bg.io(new Runnable() {
            @Override
            public void run() {
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                long started = SystemClock.elapsedRealtime();
                try {
                    while (running && SystemClock.elapsedRealtime() - started < MAX_MS) {
                        int got = rec.read(buf, 0, buf.length);
                        if (got > 0) {
                            data.write(buf, 0, got);
                        } else if (got < 0) {
                            break;
                        }
                    }
                } catch (Exception e) {
                    // The recorder was stopped from the screen.
                } finally {
                    release(rec);
                }
                String path = data.size() > 0 ? writeWav(data.toByteArray(), out) : "";
                running = false;
                if (done != null) {
                    final String result = path;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            done.onDone(result);
                        }
                    });
                }
            }
        });
        return true;
    }

    /** Stops recording; the capture thread then saves the WAV and calls Done. */
    void stop() {
        running = false;
        if (record != null) {
            try {
                record.stop();
            } catch (Exception e) {
                // The recorder had already stopped.
            }
        }
    }

    /** Stops and drops the current sound without saving it. */
    void cancel() {
        running = false;
        if (record != null) {
            release(record);
            record = null;
        }
    }

    private static void release(AudioRecord rec) {
        try {
            rec.stop();
        } catch (Exception e) {
            // Already stopped.
        }
        try {
            rec.release();
        } catch (Exception e) {
            // Already released.
        }
    }

    /** Writes a PCM buffer as a 16 kHz mono WAV file. Returns the path or an empty string. */
    static String writeWav(byte[] pcm, File out) {
        FileOutputStream stream = null;
        try {
            File parent = out.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            stream = new FileOutputStream(out);
            stream.write(wav(pcm));
            stream.close();
            stream = null;
            return out.length() > 44 ? out.getAbsolutePath() : "";
        } catch (Exception e) {
            return "";
        } finally {
            if (stream != null) {
                try {
                    stream.close();
                } catch (Exception e) {
                    // Already closed.
                }
            }
        }
    }

    /** RIFF header plus the PCM bytes for a 16 kHz mono 16-bit WAV. */
    static byte[] wav(byte[] pcm) {
        int size = pcm.length;
        byte[] out = new byte[44 + size];
        put(out, 0, "RIFF");
        le(out, 4, 36 + size);
        put(out, 8, "WAVE");
        put(out, 12, "fmt ");
        le(out, 16, 16);
        le(out, 20, 1);
        le(out, 22, 1);
        le(out, 24, RATE);
        le(out, 28, RATE * 2);
        le(out, 32, 2);
        le(out, 34, 16);
        put(out, 36, "data");
        le(out, 40, size);
        System.arraycopy(pcm, 0, out, 44, size);
        return out;
    }

    private static void put(byte[] out, int at, String text) {
        for (int i = 0; i < text.length(); i++) {
            out[at + i] = (byte) text.charAt(i);
        }
    }

    private static void le(byte[] out, int at, int value) {
        out[at] = (byte) (value & 0xFF);
        out[at + 1] = (byte) ((value >> 8) & 0xFF);
        out[at + 2] = (byte) ((value >> 16) & 0xFF);
        out[at + 3] = (byte) ((value >> 24) & 0xFF);
    }
}
