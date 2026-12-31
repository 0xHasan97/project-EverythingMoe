package com.everythingmoe.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.util.Locale;

/**
 * "Gemma on this phone": download or pick a Gemma model file (GGUF), check the free
 * space, and connect a local runtime server on the phone. No model is inside the APK.
 */
public class GemmaActivity extends Activity {

    private static final int REQ_PICK = 741;
    private static final long PROGRESS_STEP = 1024 * 1024;

    private LinearLayout content;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean busy;
    private volatile boolean cancel;
    private volatile long doneBytes;
    private volatile long totalBytes;
    private volatile String busyLabel = "";
    private TextView progressText;
    private ProgressBar progressBar;
    private EditText endpointField;
    private EditText modelField;
    private int paintedTheme;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UltronUi.BG);
        getWindow().setNavigationBarColor(UltronUi.BG);
        LinearLayout root = UltronUi.screen(this);
        root.addView(UltronUi.topBar(this, getString(R.string.ul_gemma), new Runnable() {
            @Override
            public void run() {
                if (busy) {
                    cancel = true;
                }
                finish();
            }
        }));
        content = UltronUi.column(this, 18, 4, 18, 30);
        ScrollView scroll = UltronUi.scroll(this, content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        SystemBars.install(this, root);
        rebuild();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy) {
            rebuild();
        }
    }

    @Override
    protected void onDestroy() {
        cancel = true;
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (busy) {
            cancel = true;
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- paths and space

    private File modelDir() {
        File shared = new File(Environment.getExternalStorageDirectory(),
                "Download/EverythingMoe/Gemma");
        if ((shared.exists() || shared.mkdirs()) && shared.canWrite()) {
            return shared;
        }
        File local = new File(getExternalFilesDir(null), "Gemma");
        if (!local.exists()) {
            local.mkdirs();
        }
        return local;
    }

    /** Image input file next to the model, or an empty string when it is not there. */
    private String mmprojPath() {
        return Gemma.findMmproj(modelDir());
    }

    private long freeBytes(File dir) {
        try {
            StatFs stat = new StatFs(dir.getAbsolutePath());
            return stat.getAvailableBytes();
        } catch (Exception e) {
            return 0;
        }
    }

    private boolean isGguf(File file) {
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            byte[] magic = new byte[4];
            int got = in.read(magic);
            return got == 4 && magic[0] == 'G' && magic[1] == 'G' && magic[2] == 'U' && magic[3] == 'F';
        } catch (Exception e) {
            return false;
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

    // ---------------------------------------------------------------- UI

    private TextView note(String text, float sp, int colour) {
        TextView view = UltronUi.word(this, text, sp, colour, false);
        view.setLineSpacing(Ui.dp(this, 3), 1f);
        return view;
    }

    private void rebuild() {
        if (content == null) {
            return;
        }
        content.removeAllViews();
        TextView intro = note(getString(R.string.gm_note), 14.5f, 0xFFC9B8B4);
        intro.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 14));
        content.addView(intro);

        File dir = modelDir();
        TextView space = UltronUi.word(this, getString(R.string.gm_free_space,
                Gemma.size(freeBytes(dir))), 14f, UltronUi.DIM, false);
        space.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), Ui.dp(this, 14));
        content.addView(space);

        // Model card
        LinearLayout modelCard = UltronUi.card(this);
        modelCard.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 20));
        boolean modelReady = AiKeys.gemmaModelReady(this);
        modelCard.addView(UltronUi.word(this, getString(R.string.gm_model_title), 18f,
                UltronUi.TEXT, true));
        if (modelReady) {
            TextView name = UltronUi.word(this, AiKeys.gemmaName(this), 16f, UltronUi.TEXT, false);
            name.setPadding(0, Ui.dp(this, 8), 0, 0);
            modelCard.addView(name);
            boolean vision = mmprojPath().length() > 0;
            TextView detail = note(AiKeys.gemmaPath(this) + "\n"
                    + Gemma.size(new File(AiKeys.gemmaPath(this)).length())
                    + (vision ? "\nImage input (mmproj): " + Gemma.size(new File(mmprojPath()).length())
                            : "\nImage input (mmproj): not downloaded. Download the model here to get it."),
                    12.5f, UltronUi.DIM);
            detail.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 12));
            modelCard.addView(detail);
            if (!busy) {
                TextView remove = UltronUi.button(this, getString(R.string.gm_remove_model), false);
                remove.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        confirmRemove();
                    }
                });
                modelCard.addView(remove);
            }
        } else {
            TextView none = note(getString(R.string.gm_no_model), 14f, 0xFFD8CBC8);
            none.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 14));
            modelCard.addView(none);
            if (!busy) {
                TextView download = UltronUi.button(this, getString(R.string.gm_download), true);
                download.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        chooseModel();
                    }
                });
                modelCard.addView(download);
                TextView pick = UltronUi.button(this, getString(R.string.gm_pick), false);
                LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                pickLp.topMargin = Ui.dp(this, 10);
                pick.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pickFile();
                    }
                });
                modelCard.addView(pick, pickLp);
            }
        }
        addCard(modelCard, 14);

        // Progress card
        if (busy) {
            LinearLayout progCard = UltronUi.card(this);
            progCard.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 16));
            TextView label = UltronUi.word(this, busyLabel, 15f, 0xFFE8DEDA, false);
            progCard.addView(label);
            progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            progressBar.setMax(1000);
            progressBar.setProgressTintList(android.content.res.ColorStateList.valueOf(UltronUi.RED));
            progressBar.setProgressBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(0xFF3A1C17));
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 8));
            barLp.topMargin = Ui.dp(this, 12);
            progCard.addView(progressBar, barLp);
            progressText = UltronUi.word(this, progressString(), 13f, UltronUi.DIM, false);
            progressText.setPadding(0, Ui.dp(this, 8), 0, 0);
            progCard.addView(progressText);
            TextView stop = UltronUi.button(this, getString(R.string.ul_cancel), false);
            LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            stopLp.topMargin = Ui.dp(this, 12);
            stop.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    cancel = true;
                }
            });
            progCard.addView(stop, stopLp);
            addCard(progCard, 14);
        }

        // Runtime card
        LinearLayout runtime = UltronUi.card(this);
        runtime.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, 20));
        runtime.addView(UltronUi.word(this, getString(R.string.gm_runtime_title), 18f,
                UltronUi.TEXT, true));
        TextView runtimeNote = note(getString(R.string.gm_runtime_note), 14f, 0xFFD8CBC8);
        runtimeNote.setPadding(0, Ui.dp(this, 8), 0, 0);
        runtime.addView(runtimeNote);

        TextView endpointCaption = UltronUi.caption(this, getString(R.string.gm_server_address));
        endpointCaption.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 6));
        runtime.addView(endpointCaption);
        endpointField = new EditText(this);
        endpointField.setText(AiKeys.gemmaEndpoint(this));
        endpointField.setTextColor(UltronUi.TEXT);
        endpointField.setTextSize(15f);
        endpointField.setSingleLine(true);
        endpointField.setBackground(UltronUi.round(this, UltronUi.TRACK, UltronUi.CARD_STROKE, 14f));
        endpointField.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        runtime.addView(endpointField);

        TextView modelCaption = UltronUi.caption(this, getString(R.string.gm_server_model));
        modelCaption.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 6));
        runtime.addView(modelCaption);
        modelField = new EditText(this);
        modelField.setText(AiKeys.gemmaModelName(this));
        modelField.setTextColor(UltronUi.TEXT);
        modelField.setTextSize(15f);
        modelField.setSingleLine(true);
        modelField.setBackground(UltronUi.round(this, UltronUi.TRACK, UltronUi.CARD_STROKE, 14f));
        modelField.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        runtime.addView(modelField);

        TextView state = UltronUi.word(this,
                getString(AiKeys.gemmaReady(this) && modelReady
                        ? R.string.gm_state_ready : R.string.gm_state_not_ready),
                14f, AiKeys.gemmaReady(this) && modelReady ? 0xFF9FE0B0 : UltronUi.DIM, false);
        state.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        runtime.addView(state);

        if (!busy) {
            TextView start = UltronUi.button(this, getString(R.string.gm_start_test), true);
            start.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startAndTest();
                }
            });
            runtime.addView(start);
            TextView show = UltronUi.button(this, getString(R.string.gm_show_command), false);
            LinearLayout.LayoutParams showLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            showLp.topMargin = Ui.dp(this, 10);
            show.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showCommand(false);
                }
            });
            runtime.addView(show, showLp);
        }
        addCard(runtime, 14);

        TextView footer = note(getString(R.string.gm_footer, modelDir().getAbsolutePath()),
                12.5f, UltronUi.DIM);
        footer.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        content.addView(footer);
    }

    private void addCard(View view, int bottomMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, bottomMargin);
        content.addView(view, lp);
    }

    private String progressString() {
        if (totalBytes <= 0) {
            return Gemma.size(doneBytes);
        }
        int percent = (int) Math.min(100, doneBytes * 100 / totalBytes);
        return Gemma.size(doneBytes) + " / " + Gemma.size(totalBytes) + "  \u00B7  "
                + String.format(Locale.US, "%d%%", percent);
    }

    private void updateProgress() {
        if (!busy) {
            return;
        }
        if (progressBar != null) {
            progressBar.setProgress(totalBytes <= 0 ? 0
                    : (int) Math.min(1000, doneBytes * 1000 / totalBytes));
        }
        if (progressText != null) {
            progressText.setText(progressString());
        }
    }

    // ---------------------------------------------------------------- download

    private void chooseModel() {
        String[] names = new String[Gemma.MODELS.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = Gemma.MODELS[i].name;
        }
        Menus.sheet(this, getString(R.string.gm_choose), names, -1, new Menus.Choice() {
            @Override
            public void picked(int index) {
                if (index >= 0 && index < Gemma.MODELS.length) {
                    confirmDownload(Gemma.MODELS[index]);
                }
            }
        });
    }

    private void confirmDownload(final Gemma.Choice choice) {
        final File dir = modelDir();
        long free = freeBytes(dir);
        long need = choice.bytes + Gemma.MMPROJ_BYTES;
        if (!Gemma.fits(free, need)) {
            Pop.of(this)
                    .heading(getString(R.string.gm_no_space_title))
                    .body(getString(R.string.gm_no_space_body,
                            Gemma.size(need + Gemma.BUFFER), Gemma.size(free)))
                    .action(getString(R.string.gm_close), UltronUi.DIM, null)
                    .show();
            return;
        }
        Pop.of(this)
                .heading(choice.name)
                .body(getString(R.string.gm_download_body, Gemma.size(need),
                        Gemma.size(free)))
                .action(getString(R.string.gm_download), UltronUi.RED, new Runnable() {
                    @Override
                    public void run() {
                        startDownload(choice);
                    }
                })
                .action(getString(R.string.ul_cancel), UltronUi.DIM, null)
                .show();
    }

    private void startDownload(final Gemma.Choice choice) {
        final File dir = modelDir();
        final String fileName = Gemma.fileName(choice.url);
        busy = true;
        cancel = false;
        doneBytes = 0;
        totalBytes = choice.bytes + Gemma.MMPROJ_BYTES;
        busyLabel = getString(R.string.gm_downloading, choice.name);
        rebuild();
        Bg.io(new Runnable() {
            @Override
            public void run() {
                String error = null;
                try {
                    download(choice.url, dir, fileName, choice.bytes, 0L);
                    if (!cancel) {
                        File mmproj = new File(dir, Gemma.MMPROJ_NAME);
                        if (!mmproj.exists() || mmproj.length() != Gemma.MMPROJ_BYTES) {
                            download(Gemma.MMPROJ_URL, dir, Gemma.MMPROJ_NAME,
                                    Gemma.MMPROJ_BYTES, choice.bytes);
                        }
                    }
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                }
                final String failure = error;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        rebuild();
                        if (failure == null) {
                            Toast.makeText(GemmaActivity.this, R.string.gm_download_done,
                                    Toast.LENGTH_SHORT).show();
                        } else if (!"cancelled".equals(failure)) {
                            Toast.makeText(GemmaActivity.this,
                                    getString(R.string.gm_download_failed, failure),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    private void download(String url, File dir, String fileName, long expected, long baseBytes)
            throws Exception {
        final long grandTotal = totalBytes;
        final long baseDone = baseBytes;
        File part = new File(dir, fileName + ".part");
        File target = new File(dir, fileName);
        HttpURLConnection connection = null;
        InputStream in = null;
        OutputStream out = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(30000);
            connection.setReadTimeout(120000);
            connection.setRequestProperty("User-Agent", "EverythingMoe");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code);
            }
            long total = connection.getContentLengthLong();
            if (total <= 0) {
                total = expected;
            }
            in = connection.getInputStream();
            out = new FileOutputStream(part);
            byte[] buffer = new byte[65536];
            long done = 0;
            long last = 0;
            int got;
            while ((got = in.read(buffer)) >= 0) {
                if (cancel) {
                    throw new Exception("cancelled");
                }
                out.write(buffer, 0, got);
                done += got;
                doneBytes = baseDone + done;
                if (done - last >= PROGRESS_STEP) {
                    last = done;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            updateProgress();
                        }
                    });
                }
            }
            out.flush();
            out.close();
            out = null;
            if (total > 0 && done != total) {
                throw new Exception("incomplete file");
            }
            totalBytes = grandTotal;
            if (target.exists()) {
                target.delete();
            }
            if (!part.renameTo(target)) {
                throw new Exception("cannot save the file");
            }
            if (isGguf(target)) {
                if (!Gemma.MMPROJ_NAME.equals(fileName)) {
                    AiKeys.setGemmaModel(this, target.getAbsolutePath(), fileName, target.length());
                }
            } else {
                target.delete();
                throw new Exception(getString(R.string.gm_not_gguf));
            }
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Exception e) {
                    // Stream already closed.
                }
            }
            if (in != null) {
                try {
                    in.close();
                } catch (Exception e) {
                    // Stream already closed.
                }
            }
            if (connection != null) {
                connection.disconnect();
            }
            if (part.exists() && !new File(dir, fileName).exists()) {
                part.delete();
            }
        }
    }

    // ---------------------------------------------------------------- pick a file

    private void pickFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/octet-stream", "*/*"});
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
        final File dir = modelDir();
        long free = freeBytes(dir);
        if (free < Gemma.BUFFER) {
            Toast.makeText(this, R.string.gm_no_space_short, Toast.LENGTH_LONG).show();
            return;
        }
        final String name = queryName(uri);
        final long expected = querySize(uri);
        if (expected > 0 && expected > free - 32L * 1024 * 1024) {
            Pop.of(this)
                    .heading(getString(R.string.gm_no_space_title))
                    .body(getString(R.string.gm_no_space_body,
                            Gemma.size(expected), Gemma.size(free)))
                    .action(getString(R.string.gm_close), UltronUi.DIM, null)
                    .show();
            return;
        }
        busy = true;
        cancel = false;
        doneBytes = 0;
        totalBytes = expected;
        busyLabel = getString(R.string.gm_copying, name);
        rebuild();
        Bg.io(new Runnable() {
            @Override
            public void run() {
                String error = null;
                try {
                    copyModel(uri, dir, name);
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                }
                final String failure = error;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        rebuild();
                        if (failure == null) {
                            Toast.makeText(GemmaActivity.this, R.string.gm_pick_done,
                                    Toast.LENGTH_SHORT).show();
                        } else if (!"cancelled".equals(failure)) {
                            Toast.makeText(GemmaActivity.this,
                                    getString(R.string.gm_download_failed, failure),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
    }

    private String queryName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && name.trim().length() > 0) {
                    return name.replaceAll("[^A-Za-z0-9._-]", "_");
                }
            }
        } catch (Exception e) {
            // Use the fallback name.
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return "gemma.gguf";
    }

    private long querySize(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null);
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getLong(0);
            }
        } catch (Exception e) {
            return -1;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return -1;
    }

    private void copyModel(Uri uri, File dir, String name) throws Exception {
        File part = new File(dir, name + ".part");
        File target = new File(dir, name);
        InputStream in = null;
        OutputStream out = null;
        try {
            in = new BufferedInputStream(getContentResolver().openInputStream(uri), 65536);
            if (in == null) {
                throw new Exception("cannot open the file");
            }
            in.mark(8);
            byte[] magic = new byte[4];
            int gotMagic = in.read(magic);
            in.reset();
            if (gotMagic < 4 || magic[0] != 'G' || magic[1] != 'G'
                    || magic[2] != 'U' || magic[3] != 'F') {
                throw new Exception(getString(R.string.gm_not_gguf));
            }
            out = new FileOutputStream(part);
            byte[] buffer = new byte[65536];
            long done = 0;
            long last = 0;
            int got;
            while ((got = in.read(buffer)) >= 0) {
                if (cancel) {
                    throw new Exception("cancelled");
                }
                out.write(buffer, 0, got);
                done += got;
                doneBytes = done;
                if (done - last >= PROGRESS_STEP) {
                    last = done;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            updateProgress();
                        }
                    });
                }
            }
            out.flush();
            out.close();
            out = null;
            if (target.exists()) {
                target.delete();
            }
            if (!part.renameTo(target)) {
                throw new Exception("cannot save the file");
            }
            // An image input file (mmproj) sits next to the model; it never replaces the model.
            if (!Gemma.isMmprojName(name) && !Gemma.MMPROJ_NAME.equals(name)) {
                AiKeys.setGemmaModel(this, target.getAbsolutePath(), name, target.length());
            }
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Exception e) {
                    // Stream already closed.
                }
            }
            if (in != null) {
                try {
                    in.close();
                } catch (Exception e) {
                    // Stream already closed.
                }
            }
            if (part.exists() && !new File(dir, name).exists()) {
                part.delete();
            }
        }
    }

    private void confirmRemove() {
        final String path = AiKeys.gemmaPath(this);
        Pop.of(this)
                .heading(getString(R.string.gm_remove_title))
                .body(getString(R.string.gm_remove_body))
                .action(getString(R.string.gm_remove_model), UltronUi.RED, new Runnable() {
                    @Override
                    public void run() {
                        AiKeys.clearGemmaModel(GemmaActivity.this);
                        final File dir = modelDir();
                        final File[] files = dir.listFiles();
                        Bg.io(new Runnable() {
                            @Override
                            public void run() {
                                if (path.length() > 0) {
                                    new File(path).delete();
                                }
                                if (files != null) {
                                    for (File file : files) {
                                        if (Gemma.isMmprojName(file.getName())) {
                                            file.delete();
                                        }
                                    }
                                }
                            }
                        });
                        rebuild();
                    }
                })
                .action(getString(R.string.ul_cancel), UltronUi.DIM, null)
                .show();
    }

    // ---------------------------------------------------------------- runtime

    private boolean probe(String endpoint) {
        String url = Gemma.modelsUrl(endpoint);
        if (url.length() == 0) {
            return false;
        }
        if (url.startsWith("https://")) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(3000);
                connection.setReadTimeout(3000);
                connection.setRequestMethod("GET");
                int code = connection.getResponseCode();
                return code >= 200 && code < 300;
            } catch (Exception e) {
                return false;
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
        return probePlain(url);
    }

    /** Plain HTTP GET with a socket: the app permits cleartext only to a local server. */
    private boolean probePlain(String url) {
        Socket socket = new Socket();
        try {
            URL parsed = new URL(url);
            InetAddress address = InetAddress.getByName(parsed.getHost());
            if (!address.isLoopbackAddress() && !address.isSiteLocalAddress()) {
                return false;
            }
            int port = parsed.getPort() < 0 ? 80 : parsed.getPort();
            String path = parsed.getFile();
            if (path == null || path.length() == 0) {
                path = "/";
            }
            socket.connect(new java.net.InetSocketAddress(address, port), 3000);
            socket.setSoTimeout(3000);
            String crlf = "" + (char) 13 + (char) 10;
            String req = "GET " + path + " HTTP/1.1" + crlf + "Host: " + parsed.getHost() + ":" + port + crlf + "Accept: application/json" + crlf + "Connection: close" + crlf + crlf;
            OutputStream out = socket.getOutputStream();
            out.write(req.getBytes("UTF-8"));
            out.flush();
            InputStream in = socket.getInputStream();
            StringBuilder line = new StringBuilder();
            int b;
            while ((b = in.read()) >= 0 && b != (char) 10 && line.length() < 120) {
                line.append((char) b);
            }
            String[] parts = line.toString().trim().split(" ");
            if (parts.length < 2) {
                return false;
            }
            int code = Integer.parseInt(parts[1]);
            return code >= 200 && code < 300;
        } catch (Exception e) {
            return false;
        } finally {
            try {
                socket.close();
            } catch (Exception e) {
                // Already closed.
            }
        }
    }

    private String currentCommand() {
        String endpoint = endpointField == null ? AiKeys.gemmaEndpoint(this)
                : endpointField.getText().toString().trim();
        if (endpoint.length() == 0) {
            endpoint = Gemma.DEFAULT_ENDPOINT;
        }
        return Gemma.serverCommand(AiKeys.gemmaPath(this), mmprojPath(), Gemma.portOf(endpoint));
    }

    private boolean launchTermux(String command) {
        try {
            getPackageManager().getPackageInfo("com.termux", 0);
        } catch (Exception e) {
            return false;
        }
        try {
            Intent intent = new Intent();
            intent.setComponent(new ComponentName("com.termux", "com.termux.app.RunCommandService"));
            intent.setAction("com.termux.RUN_COMMAND");
            intent.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash");
            intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", new String[]{"-c", command});
            intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home");
            intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", true);
            intent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0");
            startService(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void startAndTest() {
        if (!AiKeys.gemmaModelReady(this)) {
            Toast.makeText(this, R.string.gm_need_model, Toast.LENGTH_LONG).show();
            return;
        }
        final String endpoint = endpointField.getText().toString().trim();
        AiKeys.setGemmaEndpoint(this, endpoint);
        AiKeys.setGemmaModelName(this, modelField.getText().toString());
        final String use = AiKeys.gemmaEndpoint(this);
        final String command = Gemma.serverCommand(AiKeys.gemmaPath(this), mmprojPath(), Gemma.portOf(use));
        busy = true;
        cancel = false;
        doneBytes = 0;
        totalBytes = 0;
        busyLabel = getString(R.string.gm_checking_server);
        rebuild();

        final boolean termux = launchTermux(command);
        Bg.io(new Runnable() {
            @Override
            public void run() {
                boolean ready = false;
                for (int i = 0; i < 24 && !cancel; i++) {
                    if (probe(use)) {
                        ready = true;
                        break;
                    }
                    if (i == 0 && !termux) {
                        break;
                    }
                    try {
                        java.lang.Thread.sleep(2000);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
                final boolean ok = ready;
                final boolean triedTermux = termux;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        AiKeys.setGemmaReady(GemmaActivity.this, ok);
                        rebuild();
                        if (ok) {
                            Toast.makeText(GemmaActivity.this, R.string.gm_ready_toast,
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            if (triedTermux) {
                                Toast.makeText(GemmaActivity.this, R.string.gm_termux_wait,
                                        Toast.LENGTH_LONG).show();
                            }
                            showCommand(true);
                        }
                    }
                });
            }
        });
    }

    private void showCommand(boolean afterFail) {
        final String command = currentCommand();
        String body = (afterFail ? getString(R.string.gm_start_help) + "\n\n" : "")
                + getString(R.string.gm_command_label) + "\n" + command;
        Pop.of(this)
                .heading(getString(R.string.gm_start_title))
                .body(body)
                .action(getString(R.string.gm_copy_command), UltronUi.RED, new Runnable() {
                    @Override
                    public void run() {
                        try {
                            ClipboardManager clipboard =
                                    (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            clipboard.setPrimaryClip(ClipData.newPlainText("llama-server", command));
                            Toast.makeText(GemmaActivity.this, R.string.gm_copied,
                                    Toast.LENGTH_SHORT).show();
                        } catch (Exception e) {
                            // Clipboard not available.
                        }
                    }
                })
                .action(getString(R.string.gm_close), UltronUi.DIM, null)
                .show();
    }
}
