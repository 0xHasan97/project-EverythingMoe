package com.everythingmoe.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.text.InputType;
import android.util.Size;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** In-app camera for the Ultron assistant, like the camera in the Ultron app. */
public class AiCamActivity extends Activity {
    public static final String EXTRA_PATH = "path";
    public static final String EXTRA_PROMPT = "prompt";
    /** True when the camera was opened from the floating window; the picture goes there. */
    public static final String EXTRA_FLOAT = "to_float";
    private static final int REQ_CAM = 811;

    /** One camera device with its preview view, session and JPEG output. */
    private class Slot {
        final boolean front;
        final TextureView view;
        CameraDevice device;
        CameraCaptureSession session;
        ImageReader jpeg;
        volatile Size previewSize;
        volatile boolean ready;

        Slot(boolean front, TextureView view) {
            this.front = front;
            this.view = view;
        }
    }

    private TextureView preview;
    private FrameLayout pipBox;
    private TextureView pip;
    private TextView tabBack;
    private TextView tabFront;
    private TextView tabBoth;
    private EditText askInput;
    private boolean previewAvailable;
    private boolean pipAvailable;
    private int mode; // 0 = back, 1 = front, 2 = both
    private CameraManager camManager;
    private HandlerThread camThread;
    private Handler camHandler;
    private volatile Slot mainSlot;
    private volatile Slot pipSlot;
    private volatile boolean capturing;
    private volatile boolean frontRetried;
    private volatile String pendingPrompt = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        camManager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        camThread = new HandlerThread("ai-camera");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
        setContentView(buildUi());
        updateTabs();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_CAM) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                openForMode();
            } else {
                Toast.makeText(this, R.string.ul_cam_fail, Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (previewAvailable
                && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            openForMode();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        closeCameras();
    }

    @Override
    protected void onDestroy() {
        closeCameras();
        if (camThread != null) {
            camThread.quitSafely();
            camThread = null;
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Ui.dp(this, value);
    }

    private String backId() {
        String first = null;
        try {
            for (String id : camManager.getCameraIdList()) {
                if (first == null) {
                    first = id;
                }
                Integer facing = camManager.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    return id;
                }
            }
        } catch (Exception e) {
            return first;
        }
        return first;
    }

    private String frontId() {
        try {
            for (String id : camManager.getCameraIdList()) {
                Integer facing = camManager.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    return id;
                }
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        preview = new TextureView(this);
        root.addView(preview, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                previewAvailable = true;
                if (checkSelfPermission(Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED) {
                    openForMode();
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
                Slot slot = mainSlot;
                if (slot != null) {
                    configureTransform(slot);
                }
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                previewAvailable = false;
                closeCameras();
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture surface) {
                // Preview frame arrived.
            }
        });

        pipBox = new FrameLayout(this);
        GradientDrawable pipBg = new GradientDrawable();
        pipBg.setColor(0xFF000000);
        pipBg.setCornerRadius(dp(22));
        pipBg.setStroke(Math.max(1, dp(1)), 0x66FFFFFF);
        pipBox.setBackground(pipBg);
        pipBox.setClipToOutline(true);
        pip = new TextureView(this);
        pipBox.addView(pip, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams pipLp = new FrameLayout.LayoutParams(dp(116), dp(156),
                Gravity.TOP | Gravity.END);
        pipLp.topMargin = dp(78);
        pipLp.rightMargin = dp(14);
        pipBox.setVisibility(View.GONE);
        root.addView(pipBox, pipLp);
        pip.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                pipAvailable = true;
                if (mode == 2 && mainSlot != null) {
                    openPip();
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
                Slot slot = pipSlot;
                if (slot != null) {
                    configureTransform(slot);
                }
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                pipAvailable = false;
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture surface) {
                // Preview frame arrived.
            }
        });

        root.addView(new BracketView(this), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout top = new FrameLayout(this);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP);
        topLp.topMargin = dp(34);
        topLp.leftMargin = dp(12);
        topLp.rightMargin = dp(12);
        root.addView(top, topLp);

        TextView close = new TextView(this);
        close.setText("\u2715");
        close.setTextSize(19f);
        close.setTextColor(0xFFF4ECE6);
        close.setGravity(Gravity.CENTER);
        close.setBackground(UltronUi.circle(0xCC231D1C, 0, false, this));
        close.setContentDescription(getString(R.string.cd_close));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(dp(42), dp(42),
                Gravity.START | Gravity.CENTER_VERTICAL);
        top.addView(close, closeLp);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setBackground(UltronUi.round(this, 0xCC231D1C, 0xFF4A3A36, 24f));
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabBack = makeTab(getString(R.string.ul_cam_back));
        tabFront = makeTab(getString(R.string.ul_cam_front));
        tabBoth = makeTab(getString(R.string.ul_cam_both));
        tabs.addView(tabBack);
        tabs.addView(tabFront);
        tabs.addView(tabBoth);
        top.addView(tabs, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        tabBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setMode(0);
            }
        });
        tabFront.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setMode(1);
            }
        });
        tabBoth.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setMode(2);
            }
        });

        HorizontalScrollView chips = new HorizontalScrollView(this);
        chips.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(12), 0, dp(12), 0);
        int[] chipIds = {R.string.ul_cam_chip_what, R.string.ul_cam_chip_translate,
                R.string.ul_cam_chip_calories, R.string.ul_cam_chip_plant};
        for (int i = 0; i < chipIds.length; i++) {
            final String prompt = getString(chipIds[i]);
            TextView chip = new TextView(this);
            chip.setText(prompt);
            chip.setTextSize(13f);
            chip.setTextColor(0xFFF4ECE6);
            chip.setBackground(UltronUi.round(this, 0xCC231D1C, 0xFF4A3A36, 22f));
            chip.setPadding(dp(14), dp(9), dp(14), dp(9));
            chip.setSingleLine(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    capture(prompt);
                }
            });
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chipLp.rightMargin = dp(8);
            chipRow.addView(chip, chipLp);
        }
        chips.addView(chipRow);
        FrameLayout.LayoutParams chipsLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        chipsLp.bottomMargin = dp(104);
        root.addView(chips, chipsLp);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable barBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF240D08, 0xFF5A1A0E});
        barBg.setCornerRadius(dp(32));
        barBg.setStroke(Math.max(1, dp(1)), 0xFF5A2A1E);
        bar.setBackground(barBg);
        bar.setPadding(dp(6), dp(6), dp(6), dp(6));

        FrameLayout shutter = new FrameLayout(this);
        shutter.setBackground(UltronUi.circle(0xFFF4ECE6, 0, false, this));
        shutter.setContentDescription(getString(R.string.ul_cam_shutter));
        ImageView shutterIcon = new ImageView(this);
        shutterIcon.setImageResource(R.drawable.ic_camera);
        shutterIcon.setColorFilter(0xFF17120F);
        shutterIcon.setPadding(dp(13), dp(13), dp(13), dp(13));
        shutter.addView(shutterIcon, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        shutter.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                capture(currentPrompt());
            }
        });
        bar.addView(shutter, new LinearLayout.LayoutParams(dp(50), dp(50)));

        askInput = new EditText(this);
        askInput.setHint(R.string.ul_cam_ask);
        askInput.setHintTextColor(0xFFD9B9B2);
        askInput.setTextColor(0xFFF4ECE6);
        askInput.setTextSize(16f);
        askInput.setBackground(null);
        askInput.setSingleLine(true);
        askInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        askInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        askInput.setPadding(dp(12), 0, dp(8), 0);
        askInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEND
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && event.getAction() == KeyEvent.ACTION_DOWN)) {
                    capture(currentPrompt());
                    return true;
                }
                return false;
            }
        });
        bar.addView(askInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout red = new FrameLayout(this);
        red.setBackground(UltronUi.circle(0xFFD93025, 0, false, this));
        red.setContentDescription(getString(R.string.ul_cam_use));
        ImageView redIcon = new ImageView(this);
        redIcon.setImageResource(R.drawable.ic_send);
        redIcon.setColorFilter(Color.WHITE);
        redIcon.setPadding(dp(14), dp(14), dp(14), dp(14));
        red.addView(redIcon, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        red.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                capture(currentPrompt());
            }
        });
        bar.addView(red, new LinearLayout.LayoutParams(dp(50), dp(50)));

        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        barLp.leftMargin = dp(10);
        barLp.rightMargin = dp(10);
        barLp.bottomMargin = dp(16);
        root.addView(bar, barLp);
        return root;
    }

    private TextView makeTab(String label) {
        TextView tab = new TextView(this);
        tab.setText(label);
        tab.setTextSize(14f);
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(dp(16), dp(8), dp(16), dp(8));
        tab.setSingleLine(true);
        return tab;
    }

    private void updateTabs() {
        styleTab(tabBack, mode == 0);
        styleTab(tabFront, mode == 1);
        styleTab(tabBoth, mode == 2);
    }

    private void styleTab(TextView tab, boolean active) {
        if (tab == null) {
            return;
        }
        if (active) {
            tab.setBackground(UltronUi.round(this, 0xFFF4ECE6, 0, 22f));
            tab.setTextColor(0xFF17120F);
            tab.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        } else {
            tab.setBackground(null);
            tab.setTextColor(0xFFF4ECE6);
            tab.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        }
    }

    private String currentPrompt() {
        return askInput == null ? "" : askInput.getText().toString().trim();
    }

    // ---------------------------------------------------------------- camera

    private void setMode(int next) {
        if (mode == next) {
            return;
        }
        mode = next;
        frontRetried = false;
        updateTabs();
        pipBox.setVisibility(mode == 2 ? View.VISIBLE : View.GONE);
        closeCameras();
        if (previewAvailable) {
            openForMode();
        }
    }

    private void openForMode() {
        if (!previewAvailable || camManager == null) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        closeCameras();
        if (mode == 1) {
            String front = frontId();
            if (front == null) {
                mode = 0;
                updateTabs();
                mainSlot = new Slot(false, preview);
                openSlot(mainSlot, backId());
                return;
            }
            mainSlot = new Slot(true, preview);
            openSlot(mainSlot, front);
        } else if (mode == 2) {
            pipBox.setVisibility(View.VISIBLE);
            mainSlot = new Slot(false, preview);
            openSlot(mainSlot, backId());
            if (pipAvailable) {
                openPip();
            }
        } else {
            mainSlot = new Slot(false, preview);
            openSlot(mainSlot, backId());
        }
    }

    private void openPip() {
        if (mode != 2 || pipSlot != null || !pipAvailable) {
            return;
        }
        String front = frontId();
        if (front == null) {
            fallbackFromBoth();
            return;
        }
        pipSlot = new Slot(true, pip);
        openSlot(pipSlot, front);
    }

    private void openSlot(final Slot slot, final String cameraId) {
        if (cameraId == null || slot == null) {
            onSlotFail(slot);
            return;
        }
        try {
            camManager.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice device) {
                    if (slot != mainSlot && slot != pipSlot) {
                        device.close();
                        return;
                    }
                    slot.device = device;
                    startPreviewSession(slot, cameraId);
                }

                @Override
                public void onDisconnected(CameraDevice device) {
                    device.close();
                    slot.ready = false;
                    if (slot.device == device) {
                        slot.device = null;
                    }
                    onSlotFail(slot);
                }

                @Override
                public void onError(CameraDevice device, int error) {
                    device.close();
                    slot.ready = false;
                    if (slot.device == device) {
                        slot.device = null;
                    }
                    onSlotFail(slot);
                }
            }, camHandler);
        } catch (Exception e) {
            onSlotFail(slot);
        }
    }

    private void startPreviewSession(final Slot slot, String cameraId) {
        try {
            CameraCharacteristics chars = camManager.getCameraCharacteristics(cameraId);
            StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) {
                onSlotFail(slot);
                return;
            }
            final Size prev = pickSize(map.getOutputSizes(SurfaceTexture.class), 1280, 720);
            Size jpg = pickSize(map.getOutputSizes(android.graphics.ImageFormat.JPEG), 1280, 720);
            if (prev == null || jpg == null) {
                onSlotFail(slot);
                return;
            }
            slot.previewSize = prev;
            SurfaceTexture texture = slot.view.getSurfaceTexture();
            if (texture == null) {
                onSlotFail(slot);
                return;
            }
            texture.setDefaultBufferSize(prev.getWidth(), prev.getHeight());
            final Surface surface = new Surface(texture);
            slot.jpeg = ImageReader.newInstance(jpg.getWidth(), jpg.getHeight(),
                    android.graphics.ImageFormat.JPEG, 1);
            slot.jpeg.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader reader) {
                    onJpeg(reader);
                }
            }, camHandler);
            List<Surface> targets = new ArrayList<Surface>(
                    Arrays.asList(surface, slot.jpeg.getSurface()));
            slot.device.createCaptureSession(targets, new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(CameraCaptureSession session) {
                    if (slot != mainSlot && slot != pipSlot) {
                        try {
                            session.close();
                        } catch (Exception e) {
                            // Already closed.
                        }
                        return;
                    }
                    slot.session = session;
                    try {
                        CaptureRequest.Builder builder =
                                slot.device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        builder.addTarget(surface);
                        builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                        try {
                            builder.set(CaptureRequest.CONTROL_AF_MODE,
                                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                        } catch (Exception e) {
                            // This camera has no continuous autofocus.
                        }
                        session.setRepeatingRequest(builder.build(), null, camHandler);
                        slot.ready = true;
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                configureTransform(slot);
                            }
                        });
                    } catch (Exception e) {
                        onSlotFail(slot);
                    }
                }

                @Override
                public void onConfigureFailed(CameraCaptureSession session) {
                    onSlotFail(slot);
                }
            }, camHandler);
        } catch (Exception e) {
            onSlotFail(slot);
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

    /**
     * The TextureView rotates and scales the camera preview for the current
     * screen orientation by itself, so the preview only needs the front mirror.
     */
    private void configureTransform(Slot slot) {
        slot.view.setTransform(null);
        slot.view.setScaleX(slot.front ? -1f : 1f);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Slot first = mainSlot;
        if (first != null) {
            configureTransform(first);
        }
        Slot second = pipSlot;
        if (second != null) {
            configureTransform(second);
        }
    }

    private void onSlotFail(final Slot slot) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || slot == null) {
                    return;
                }
                if (slot == pipSlot) {
                    if (mode == 2) {
                        fallbackFromBoth();
                    } else {
                        closeSlot(slot);
                        if (pipSlot == slot) {
                            pipSlot = null;
                        }
                    }
                    return;
                }
                if (slot != mainSlot) {
                    return;
                }
                if (slot.front && mode == 1) {
                    if (!frontRetried) {
                        frontRetried = true;
                        // Some phones need a moment to free the camera that was just closed.
                        preview.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (mode != 1 || mainSlot != slot || !previewAvailable) {
                                    return;
                                }
                                closeSlot(slot);
                                mainSlot = new Slot(true, preview);
                                openSlot(mainSlot, frontId());
                            }
                        }, 400);
                    } else {
                        frontRetried = false;
                        mode = 0;
                        updateTabs();
                        closeSlot(slot);
                        mainSlot = new Slot(false, preview);
                        openSlot(mainSlot, backId());
                    }
                    return;
                }
                Toast.makeText(AiCamActivity.this, R.string.ul_cam_fail, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void fallbackFromBoth() {
        Toast.makeText(this, R.string.ul_cam_both_fail, Toast.LENGTH_SHORT).show();
        Slot oldPip = pipSlot;
        pipSlot = null;
        closeSlot(oldPip);
        mode = 0;
        updateTabs();
        pipBox.setVisibility(View.GONE);
        Slot back = mainSlot;
        if (back == null || back.front || !back.ready) {
            closeSlot(back);
            mainSlot = new Slot(false, preview);
            openSlot(mainSlot, backId());
        }
    }

    private Slot backSlot() {
        Slot main = mainSlot;
        if (main != null && !main.front && main.ready) {
            return main;
        }
        Slot second = pipSlot;
        if (second != null && !second.front && second.ready) {
            return second;
        }
        return null;
    }

    private void closeSlot(Slot slot) {
        if (slot == null) {
            return;
        }
        slot.ready = false;
        try {
            if (slot.session != null) {
                slot.session.close();
            }
        } catch (Exception e) {
            // Already closed.
        }
        try {
            if (slot.device != null) {
                slot.device.close();
            }
        } catch (Exception e) {
            // Already closed.
        }
        try {
            if (slot.jpeg != null) {
                slot.jpeg.close();
            }
        } catch (Exception e) {
            // Already closed.
        }
        slot.session = null;
        slot.device = null;
        slot.jpeg = null;
    }

    private void closeCameras() {
        Slot first = mainSlot;
        Slot second = pipSlot;
        mainSlot = null;
        pipSlot = null;
        closeSlot(first);
        closeSlot(second);
    }

    private void capture(final String prompt) {
        if (capturing) {
            return;
        }
        if (mode == 2) {
            // Two cameras open at once cannot always take a still photo. Save the back preview frame.
            captureFrame(prompt);
            return;
        }
        Slot slot = backSlot();
        if (slot == null) {
            slot = mainSlot;
        }
        if (slot == null || slot.session == null || slot.jpeg == null) {
            captureFrame(prompt);
            return;
        }
        final Slot target = slot;
        capturing = true;
        pendingPrompt = prompt == null ? "" : prompt;
        final String fallbackPrompt = pendingPrompt;
        camHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (capturing) {
                    capturing = false;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing()) {
                                captureFrame(fallbackPrompt);
                            }
                        }
                    });
                }
            }
        }, 2500);
        camHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    CaptureRequest.Builder builder =
                            target.device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                    builder.addTarget(target.jpeg.getSurface());
                    builder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                    if (!target.front) {
                        try {
                            builder.set(CaptureRequest.CONTROL_AF_MODE,
                                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                        } catch (Exception e) {
                            // This camera has no continuous autofocus.
                        }
                    }
                    target.session.capture(builder.build(),
                            new CameraCaptureSession.CaptureCallback() {
                                @Override
                                public void onCaptureFailed(CameraCaptureSession session,
                                        CaptureRequest request,
                                        android.hardware.camera2.CaptureFailure failure) {
                                    capturing = false;
                                    runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            Toast.makeText(AiCamActivity.this,
                                                    R.string.ul_cam_fail, Toast.LENGTH_SHORT).show();
                                        }
                                    });
                                }
                            }, camHandler);
                } catch (Exception e) {
                    capturing = false;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(AiCamActivity.this, R.string.ul_cam_fail,
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        });
    }

    private void onJpeg(ImageReader reader) {
        Image image;
        try {
            image = reader.acquireLatestImage();
        } catch (Exception e) {
            return;
        }
        if (image == null) {
            return;
        }
        final byte[] data;
        try {
            ByteBuffer buffer = image.getPlanes()[0].getBuffer();
            data = new byte[buffer.remaining()];
            buffer.get(data);
        } finally {
            image.close();
        }
        final String prompt = pendingPrompt;
        Bg.io(new Runnable() {
            @Override
            public void run() {
                String saved = "";
                FileOutputStream out = null;
                try {
                    File dir = new File(getCacheDir(), "saved");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    File file = new File(dir, "ai_cam_" + System.currentTimeMillis() + ".jpg");
                    out = new FileOutputStream(file);
                    out.write(data);
                    out.flush();
                    saved = file.getAbsolutePath();
                } catch (Exception e) {
                    saved = "";
                } finally {
                    try {
                        if (out != null) {
                            out.close();
                        }
                    } catch (Exception e) {
                        // Already closed.
                    }
                }
                final String path = saved;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        capturing = false;
                        if (isFinishing()) {
                            return;
                        }
                        if (path.length() > 0) {
                            if (getIntent().getBooleanExtra(EXTRA_FLOAT, false)) {
                                FloatingAiService.deliverPhoto(path, prompt == null ? "" : prompt);
                                finish();
                            } else {
                                Intent result = new Intent();
                                result.putExtra(EXTRA_PATH, path);
                                result.putExtra(EXTRA_PROMPT, prompt == null ? "" : prompt);
                                setResult(RESULT_OK, result);
                                finish();
                            }
                        } else {
                            Toast.makeText(AiCamActivity.this, R.string.ul_attach_failed,
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        });
    }

    /** Saves the current preview picture. Used when the camera cannot take a still photo. */
    private void captureFrame(final String prompt) {
        if (capturing) {
            return;
        }
        Bitmap frame = null;
        try {
            frame = preview.getBitmap(1080, 1920);
        } catch (Exception e) {
            frame = null;
        }
        if (frame == null) {
            try {
                frame = preview.getBitmap();
            } catch (Exception e) {
                frame = null;
            }
        }
        if (frame == null) {
            Toast.makeText(this, R.string.ul_attach_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        final Bitmap bitmap = frame;
        final String finalPrompt = prompt == null ? "" : prompt;
        capturing = true;
        Bg.io(new Runnable() {
            @Override
            public void run() {
                String saved = "";
                FileOutputStream out = null;
                try {
                    File dir = new File(getCacheDir(), "saved");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    File file = new File(dir, "ai_cam_" + System.currentTimeMillis() + ".jpg");
                    out = new FileOutputStream(file);
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out);
                    out.flush();
                    saved = file.getAbsolutePath();
                } catch (Exception e) {
                    saved = "";
                } finally {
                    try {
                        if (out != null) {
                            out.close();
                        }
                    } catch (Exception e) {
                        // Already closed.
                    }
                    bitmap.recycle();
                }
                final String path = saved;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        capturing = false;
                        if (isFinishing()) {
                            return;
                        }
                        if (path.length() > 0) {
                            if (getIntent().getBooleanExtra(EXTRA_FLOAT, false)) {
                                FloatingAiService.deliverPhoto(path, finalPrompt);
                                finish();
                            } else {
                                Intent result = new Intent();
                                result.putExtra(EXTRA_PATH, path);
                                result.putExtra(EXTRA_PROMPT, finalPrompt);
                                setResult(RESULT_OK, result);
                                finish();
                            }
                        } else {
                            Toast.makeText(AiCamActivity.this, R.string.ul_attach_failed,
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        });
    }

    /** Corner brackets that frame the area the camera looks at. */
    private class BracketView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        BracketView(Context context) {
            super(context);
            paint.setColor(0xFFFFFFFF);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(context, 3));
            paint.setStrokeCap(Paint.Cap.ROUND);
            setClickable(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float left = getWidth() * 0.09f;
            float right = getWidth() * 0.91f;
            float top = getHeight() * 0.26f;
            float bottom = getHeight() * 0.68f;
            float len = Ui.dp(getContext(), 24);
            // Top-left corner.
            canvas.drawLine(left, top + len, left, top, paint);
            canvas.drawLine(left, top, left + len, top, paint);
            // Top-right corner.
            canvas.drawLine(right - len, top, right, top, paint);
            canvas.drawLine(right, top, right, top + len, paint);
            // Bottom-left corner.
            canvas.drawLine(left, bottom - len, left, bottom, paint);
            canvas.drawLine(left, bottom, left + len, bottom, paint);
            // Bottom-right corner.
            canvas.drawLine(right - len, bottom, right, bottom, paint);
            canvas.drawLine(right, bottom, right, bottom - len, paint);
        }
    }
}
