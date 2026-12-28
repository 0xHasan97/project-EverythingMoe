package com.everythingmoe.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.MediaCodec;
import android.media.MediaCrypto;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.concurrent.LinkedBlockingQueue;

/** Writes a recorded video call: the newest picture and both voices, into one MP4. */
final class CallMp4 implements Runnable {

    private static final int WIDTH = 480;
    private static final int HEIGHT = 640;

    private final File file;
    private final LinkedBlockingQueue<byte[]> pcm = new LinkedBlockingQueue<byte[]>(100);
    private volatile boolean active = true;
    private volatile Bitmap frame;
    private Thread worker;
    private long bytes;
    private long videoStart = -1;
    private int videoTrack = -1;
    private int audioTrack = -1;
    private boolean started;

    CallMp4(File file) {
        this.file = file;
    }

    void start() {
        worker = Bg.thread(this, "call-mp4");
        worker.start();
    }

    void put(byte[] data) {
        if (!pcm.offer(data)) {
            pcm.poll();
            pcm.offer(data);
        }
    }

    void setFrame(Bitmap picture) {
        frame = picture;
    }

    @Override
    public void run() {
        Surface input = null;
        MediaCodec video = null;
        MediaCodec audio = null;
        MediaMuxer muxer = null;
        try {
            MediaFormat videoFormat = MediaFormat.createVideoFormat("video/avc", WIDTH, HEIGHT);
            videoFormat.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfoHelper.SURFACE);
            videoFormat.setInteger(MediaFormat.KEY_BIT_RATE, 1200000);
            videoFormat.setInteger(MediaFormat.KEY_FRAME_RATE, 10);
            videoFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
            video = MediaCodec.createEncoderByType("video/avc");
            video.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            input = video.createInputSurface();
            video.start();

            MediaFormat audioFormat = MediaFormat.createAudioFormat("audio/mp4a-latm", 16000, 1);
            audioFormat.setInteger(MediaFormat.KEY_AAC_PROFILE, 2);
            audioFormat.setInteger(MediaFormat.KEY_BIT_RATE, 64000);
            audioFormat.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8192);
            audio = MediaCodec.createEncoderByType("audio/mp4a-latm");
            audio.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            audio.start();

            muxer = new MediaMuxer(file.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            long next = 0;
            while (active) {
                if (System.currentTimeMillis() >= next && input != null) {
                    next = System.currentTimeMillis() + 100;
                    Canvas canvas = input.lockHardwareCanvas();
                    canvas.drawColor(0xFF000000);
                    Bitmap picture = frame;
                    if (picture != null) {
                        float scale = Math.min(WIDTH / (float) picture.getWidth(),
                                HEIGHT / (float) picture.getHeight());
                        float w = picture.getWidth() * scale;
                        float h = picture.getHeight() * scale;
                        canvas.drawBitmap(picture, null, new RectF((WIDTH - w) / 2f,
                                (HEIGHT - h) / 2f, (WIDTH + w) / 2f, (HEIGHT + h) / 2f), new Paint());
                    }
                    input.unlockCanvasAndPost(canvas);
                }
                byte[] samples = pcm.peek();
                if (samples != null && audio != null) {
                    int index = audio.dequeueInputBuffer(10000L);
                    if (index >= 0) {
                        ByteBuffer buffer = audio.getInputBuffer(index);
                        if (buffer != null) {
                            buffer.put(samples);
                            audio.queueInputBuffer(index, 0, samples.length,
                                    (bytes * 1000000L) / 32000L, 0);
                            bytes += samples.length;
                            pcm.poll();
                        }
                    }
                } else {
                    try {
                        Thread.sleep(10L);
                    } catch (InterruptedException stop) {
                        active = false;
                    }
                }
                if (video != null) {
                    drain(video, true, muxer);
                }
                if (audio != null) {
                    drain(audio, false, muxer);
                }
            }
        } catch (Exception e) {
            // The recording stops; the partial file is deleted below.
        }
        boolean complete = started;
        if (muxer != null) {
            try {
                muxer.stop();
            } catch (Exception e) {
                complete = false;
            }
            try {
                muxer.release();
            } catch (Exception e) {
                // The file is already closed by the failed stop.
            }
        }
        if (video != null) {
            try {
                video.release();
            } catch (Exception e) {
                // Codec already released.
            }
        }
        if (audio != null) {
            try {
                audio.release();
            } catch (Exception e) {
                // Codec already released.
            }
        }
        if (input != null) {
            input.release();
        }
        if (!complete) {
            file.delete();
        }
    }

    private void drain(MediaCodec codec, boolean isVideo, MediaMuxer muxer) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (true) {
            int index = codec.dequeueOutputBuffer(info, 0L);
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (isVideo) {
                    videoTrack = muxer.addTrack(codec.getOutputFormat());
                } else {
                    audioTrack = muxer.addTrack(codec.getOutputFormat());
                }
                if (videoTrack >= 0 && audioTrack >= 0) {
                    muxer.start();
                    started = true;
                }
            } else if (index < 0) {
                return;
            } else {
                if (started && info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    ByteBuffer buffer = codec.getOutputBuffer(index);
                    if (buffer != null) {
                        if (isVideo) {
                            if (videoStart < 0) {
                                videoStart = info.presentationTimeUs;
                            }
                            info.presentationTimeUs -= videoStart;
                        }
                        muxer.writeSampleData(isVideo ? videoTrack : audioTrack, buffer, info);
                    }
                }
                codec.releaseOutputBuffer(index, false);
            }
        }
    }

    void finish() {
        active = false;
        if (worker != null) {
            try {
                worker.join(2000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** The surface colour format constant, kept in one place for the encoder. */
    private static final class MediaCodecInfoHelper {
        static final int SURFACE = 0x7F000789;
    }
}
