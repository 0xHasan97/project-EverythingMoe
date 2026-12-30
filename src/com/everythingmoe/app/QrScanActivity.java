package com.everythingmoe.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Camera QR scanner for PC pairing. Live preview with a scan frame, plus "Choose image"
 * to decode a QR code from a picture. A decoded link is confirmed and saved as the PC.
 */
public class QrScanActivity extends Activity {

    private static final int REQ_CAMERA = 731;
    private static final int REQ_PICK = 732;

    private TextureView preview;
    private ScanOverlay overlay;
    private TextView status;
    private CameraManager manager;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private ImageReader reader;
    private HandlerThread cameraThread;
    private Handler cameraHandler;
    private int frameW;
    private int frameH;
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private volatile boolean running;
    private boolean resumed;
    private boolean linkShown;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UltronUi.BG);
        getWindow().setNavigationBarColor(UltronUi.BG);
        manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);

        LinearLayout root = UltronUi.screen(this);
        root.addView(UltronUi.topBar(this, getString(R.string.qr_title), new Runnable() {
            @Override
            public void run() {
                finish();
            }
        }));

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(0xFF0B0504);
        preview = new TextureView(this);
        frame.addView(preview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay = new ScanOverlay(this);
        frame.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(frame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        status = UltronUi.word(this, getString(R.string.qr_hint), 14f, UltronUi.DIM, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(Ui.dp(this, 22), Ui.dp(this, 16), Ui.dp(this, 22), Ui.dp(this, 10));
        root.addView(status, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView pick = UltronUi.button(this, getString(R.string.qr_pick), false);
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickImage();
            }
        });
        LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pickLp.setMargins(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 18));
        root.addView(pick, pickLp);

        setContentView(root);
        SystemBars.install(this, root);

        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture surface, int width, int height) {
                ensureCamera();
            }

            @Override
            public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture surface, int width, int height) {
            }

            @Override
            public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture surface) {
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture surface) {
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        ensureCamera();
    }

    @Override
    protected void onPause() {
        resumed = false;
        stopCamera();
        super.onPause();
    }

    // ---------------------------------------------------------------- camera

    private void ensureCamera() {
        if (!resumed || linkShown || camera != null || preview == null || !preview.isAvailable()) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        openCamera();
    }

    private void openCamera() {
        try {
            if (cameraThread == null) {
                cameraThread = new HandlerThread("qr-scan");
                cameraThread.start();
                cameraHandler = new Handler(cameraThread.getLooper());
            }
            String back = null;
            String first = null;
            for (String id : manager.getCameraIdList()) {
                if (first == null) {
                    first = id;
                }
                Integer facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    back = id;
                    break;
                }
            }
            String id = back != null ? back : first;
            if (id == null) {
                status.setText(R.string.qr_no_camera);
                return;
            }
            manager.openCamera(id, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice device) {
                    camera = device;
                    startPreview();
                }

                @Override
                public void onDisconnected(CameraDevice device) {
                    device.close();
                    camera = null;
                }

                @Override
                public void onError(CameraDevice device, int error) {
                    device.close();
                    camera = null;
                    status.setText(R.string.qr_no_camera);
                }
            }, cameraHandler);
        } catch (Exception e) {
            status.setText(R.string.qr_no_camera);
        }
    }

    private void startPreview() {
        try {
            final CameraDevice device = camera;
            if (device == null) {
                return;
            }
            CameraCharacteristics chars = manager.getCameraCharacteristics(device.getId());
            StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) {
                status.setText(R.string.qr_no_camera);
                return;
            }
            Size size = pickSize(map.getOutputSizes(android.graphics.ImageFormat.YUV_420_888), 1280, 720);
            Size previewSize = pickSize(map.getOutputSizes(android.graphics.SurfaceTexture.class), 1280, 720);
            if (size == null) {
                status.setText(R.string.qr_no_camera);
                return;
            }
            frameW = size.getWidth();
            frameH = size.getHeight();
            if (previewSize != null) {
                preview.getSurfaceTexture().setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            }
            final Surface surface = new Surface(preview.getSurfaceTexture());
            reader = ImageReader.newInstance(frameW, frameH,
                    android.graphics.ImageFormat.YUV_420_888, 2);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader r) {
                    onFrame(r);
                }
            }, cameraHandler);

            List<Surface> targets = new ArrayList<Surface>(Arrays.asList(surface, reader.getSurface()));
            device.createCaptureSession(targets, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession newSession) {
                    session = newSession;
                    try {
                        CaptureRequest.Builder builder =
                                device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        builder.addTarget(surface);
                        builder.addTarget(reader.getSurface());
                        builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                        builder.set(CaptureRequest.CONTROL_AF_MODE,
                                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                        session.setRepeatingRequest(builder.build(), null, cameraHandler);
                        running = true;
                    } catch (Exception e) {
                        running = false;
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession failed) {
                    running = false;
                    status.setText(R.string.qr_no_camera);
                }
            }, cameraHandler);
        } catch (Exception e) {
            status.setText(R.string.qr_no_camera);
        }
    }

    private Size pickSize(Size[] sizes, int targetW, int targetH) {
        if (sizes == null || sizes.length == 0) {
            return null;
        }
        Size best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Size size : sizes) {
            if (size.getWidth() < 640 || size.getHeight() < 480) {
                continue;
            }
            int score = Math.abs(size.getWidth() - targetW) + Math.abs(size.getHeight() - targetH);
            if (score < bestScore) {
                bestScore = score;
                best = size;
            }
        }
        return best != null ? best : sizes[0];
    }

    private void onFrame(ImageReader source) {
        Image image = null;
        try {
            image = source.acquireLatestImage();
        } catch (Exception e) {
            return;
        }
        if (image == null) {
            return;
        }
        try {
            if (!running || busy.get()) {
                return;
            }
            final int w = frameW;
            final int h = frameH;
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            int rowStride = plane.getRowStride();
            final byte[] data = new byte[w * h];
            buffer.rewind();
            if (rowStride == w && buffer.remaining() >= w * h) {
                buffer.get(data, 0, w * h);
            } else {
                byte[] row = new byte[rowStride];
                for (int y = 0; y < h; y++) {
                    buffer.position(y * rowStride);
                    buffer.get(row, 0, rowStride);
                    System.arraycopy(row, 0, data, y * w, w);
                }
            }
            busy.set(true);
            Bg.io(new Runnable() {
                @Override
                public void run() {
                    final String text = PcLink.decodeYuv(data, w, h);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy.set(false);
                            if (text != null && running) {
                                handleText(text);
                            }
                        }
                    });
                }
            });
        } catch (Exception e) {
            busy.set(false);
        } finally {
            image.close();
        }
    }

    private void stopCamera() {
        running = false;
        try {
            if (session != null) {
                session.close();
            }
        } catch (Exception e) {
            // Session already closed.
        }
        session = null;
        try {
            if (camera != null) {
                camera.close();
            }
        } catch (Exception e) {
            // Camera already closed.
        }
        camera = null;
        try {
            if (reader != null) {
                reader.close();
            }
        } catch (Exception e) {
            // Reader already closed.
        }
        reader = null;
        if (cameraThread != null) {
            cameraThread.quitSafely();
            cameraThread = null;
            cameraHandler = null;
        }
    }

    // ---------------------------------------------------------------- image

    private void pickImage() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        try {
            startActivityForResult(intent, REQ_PICK);
        } catch (Exception e) {
            Toast.makeText(this, R.string.qr_no_picker, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        Bg.io(new Runnable() {
            @Override
            public void run() {
                String text = decodeImage(uri);
                final String found = text;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (found == null) {
                            status.setText(R.string.qr_no_code);
                        } else {
                            handleText(found);
                        }
                    }
                });
            }
        });
    }

    private String decodeImage(Uri uri) {
        InputStream in = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            in = getContentResolver().openInputStream(uri);
            if (in == null) {
                return null;
            }
            BitmapFactory.decodeStream(in, null, bounds);
            in.close();
            in = null;
            int sample = 1;
            while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            in = getContentResolver().openInputStream(uri);
            Bitmap bitmap = BitmapFactory.decodeStream(in, null, opts);
            if (bitmap == null) {
                return null;
            }
            int w = bitmap.getWidth();
            int h = bitmap.getHeight();
            int[] pixels = new int[w * h];
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
            bitmap.recycle();
            return PcLink.decodeRgb(pixels, w, h);
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception e) {
                    // Stream already closed.
                }
            }
        }
    }

    // ---------------------------------------------------------------- result

    private void handleText(String text) {
        final PcLink.Link link = PcLink.parse(text);
        if (link == null) {
            status.setText(R.string.qr_no_link);
            return;
        }
        linkShown = true;
        stopCamera();
        String body = link.host + (link.code.length() > 0
                ? "\n" + getString(R.string.qr_code_label, link.code) : "");
        Pop.of(this)
                .heading(getString(R.string.qr_link_title))
                .body(body)
                .action(getString(R.string.qr_link_action), UltronUi.RED, new Runnable() {
                    @Override
                    public void run() {
                        AiKeys.linkPc(QrScanActivity.this, link.host, link.code);
                        Toast.makeText(QrScanActivity.this, R.string.ul_linked, Toast.LENGTH_SHORT).show();
                        setResult(RESULT_OK);
                        finish();
                    }
                })
                .action(getString(R.string.ul_cancel), UltronUi.DIM, new Runnable() {
                    @Override
                    public void run() {
                        linkShown = false;
                        status.setText(R.string.qr_hint);
                        ensureCamera();
                    }
                })
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAMERA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                ensureCamera();
            } else {
                Toast.makeText(this, R.string.qr_camera_permission, Toast.LENGTH_LONG).show();
            }
        }
    }

    /** Dim mask, red corner brackets and a moving scan line over the preview. */
    private static final class ScanOverlay extends View {

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float phase;
        private boolean animating;

        ScanOverlay(Activity context) {
            super(context);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            animating = true;
            postInvalidateOnAnimation();
        }

        @Override
        protected void onDetachedFromWindow() {
            animating = false;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w == 0 || h == 0) {
                return;
            }
            float side = Math.min(w, h) * 0.68f;
            float left = (w - side) / 2f;
            float top = (h - side) / 2f;
            float right = left + side;
            float bottom = top + side;

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x66000000);
            canvas.drawRect(0, 0, w, top, paint);
            canvas.drawRect(0, bottom, w, h, paint);
            canvas.drawRect(0, top, left, bottom, paint);
            canvas.drawRect(right, top, w, bottom, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, Ui.dp(getContext(), 4)));
            paint.setColor(UltronUi.RED);
            paint.setStrokeCap(Paint.Cap.SQUARE);
            float corner = side * 0.16f;
            canvas.drawLine(left, top + corner, left, top, paint);
            canvas.drawLine(left, top, left + corner, top, paint);
            canvas.drawLine(right - corner, top, right, top, paint);
            canvas.drawLine(right, top, right, top + corner, paint);
            canvas.drawLine(right, bottom - corner, right, bottom, paint);
            canvas.drawLine(right, bottom, right - corner, bottom, paint);
            canvas.drawLine(left + corner, bottom, left, bottom, paint);
            canvas.drawLine(left, bottom, left, bottom - corner, paint);

            float lineY = top + side * (0.5f + 0.45f * (float) Math.sin(phase));
            paint.setColor(Color.argb(200, 240, 56, 42));
            paint.setStrokeWidth(Math.max(2f, Ui.dp(getContext(), 2)));
            canvas.drawLine(left + corner * 0.5f, lineY, right - corner * 0.5f, lineY, paint);

            if (animating && isShown()) {
                phase += 0.06f;
                postInvalidateOnAnimation();
            }
        }
    }
}
