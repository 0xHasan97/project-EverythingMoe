package com.everythingmoe.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Set;

/**
 * Cactus on-phone models (Needle 3, Whistle, Mirage) and the bundled Cactus engine.
 * The engine is packed as lib/<abi>/libcactus.so, so Android extracts it as an
 * executable file. Weights are downloaded on demand into filesDir/cactus/ and are
 * never packed into the APK.
 */
final class Cactus {

    static final String NEEDLE3 = "needle3";
    static final String WHISTLE = "whistle";
    static final String MIRAGE = "mirage";
    static final String[] IDS = {NEEDLE3, WHISTLE, MIRAGE};

    private static final Set<String> BUSY = new HashSet<String>();
    private static boolean visionChecked = false;
    private static boolean visionOk = false;

    interface Progress {
        void onProgress(int percent);
    }

    private Cactus() {
    }

    static String repo(String id) {
        if (NEEDLE3.equals(id)) {
            return "Cactus-Compute/needle3";
        }
        if (WHISTLE.equals(id)) {
            return "Cactus-Compute/whistle";
        }
        return "Cactus-Compute/mirage";
    }

    static String title(Context context, String id) {
        if (NEEDLE3.equals(id)) {
            return context.getString(R.string.ul_cactus_needle3);
        }
        if (WHISTLE.equals(id)) {
            return context.getString(R.string.ul_cactus_whistle);
        }
        return context.getString(R.string.ul_cactus_mirage);
    }

    static String role(Context context, String id) {
        if (NEEDLE3.equals(id)) {
            return context.getString(R.string.ul_cactus_needle3_note);
        }
        if (WHISTLE.equals(id)) {
            return context.getString(R.string.ul_cactus_whistle_note);
        }
        return context.getString(R.string.ul_cactus_mirage_note);
    }

    static long size(String id) {
        if (NEEDLE3.equals(id)) {
            return 35335380L;
        }
        if (WHISTLE.equals(id)) {
            return 16919407L;
        }
        return 21611043L;
    }

    static String url(String id) {
        return "https://huggingface.co/" + repo(id) + "/resolve/main/" + id + ".cact";
    }

    static File folder(Context context) {
        File dir = new File(context.getFilesDir(), "cactus");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    static File modelFile(Context context, String id) {
        return new File(folder(context), id + ".cact");
    }

    static Boolean done(Context context, String id) {
        return Boolean.valueOf(modelFile(context, id).length() == size(id));
    }

    static boolean downloaded(Context context, String id) {
        return done(context, id).booleanValue();
    }

    static synchronized boolean downloading(String id) {
        return BUSY.contains(id);
    }

    static synchronized void delete(Context context, String id) {
        if (BUSY.contains(id)) {
            return;
        }
        File file = modelFile(context, id);
        if (file.exists()) {
            file.delete();
        }
        File part = new File(folder(context), id + ".cact.part");
        if (part.exists()) {
            part.delete();
        }
    }

    /** Starts a model download on the IO thread. Returns false when already running. */
    static boolean download(final Context context, final String id, final Progress progress,
                            final Runnable done) {
        synchronized (Cactus.class) {
            if (BUSY.contains(id)) {
                return false;
            }
            BUSY.add(id);
        }
        final Context app = context.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        Bg.io(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                File part = new File(folder(app), id + ".cact.part");
                HttpURLConnection conn = null;
                InputStream in = null;
                OutputStream out = null;
                try {
                    URL u = new URL(url(id));
                    conn = (HttpURLConnection) u.openConnection();
                    conn.setConnectTimeout(20000);
                    conn.setReadTimeout(60000);
                    conn.setInstanceFollowRedirects(true);
                    conn.connect();
                    if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                        throw new Exception("http " + conn.getResponseCode());
                    }
                    long total = conn.getContentLengthLong();
                    if (total <= 0) {
                        total = size(id);
                    }
                    in = conn.getInputStream();
                    out = new FileOutputStream(part);
                    byte[] buffer = new byte[65536];
                    long got = 0;
                    int last = -1;
                    while (true) {
                        int n = in.read(buffer);
                        if (n <= 0) {
                            break;
                        }
                        out.write(buffer, 0, n);
                        got += n;
                        final int percent = (int) Math.min(100, (got * 100) / total);
                        if (progress != null && percent != last) {
                            last = percent;
                            main.post(new Runnable() {
                                @Override
                                public void run() {
                                    progress.onProgress(percent);
                                }
                            });
                        }
                    }
                    out.flush();
                    out.close();
                    out = null;
                    in.close();
                    in = null;
                    File target = modelFile(app, id);
                    if (target.exists()) {
                        target.delete();
                    }
                    ok = part.renameTo(target) && target.length() == size(id);
                } catch (Exception e) {
                    ok = false;
                } finally {
                    try {
                        if (out != null) {
                            out.close();
                        }
                    } catch (Exception e) {
                        // Already closed.
                    }
                    try {
                        if (in != null) {
                            in.close();
                        }
                    } catch (Exception e) {
                        // Already closed.
                    }
                    if (conn != null) {
                        conn.disconnect();
                    }
                    if (!ok && part.exists()) {
                        part.delete();
                    }
                    synchronized (Cactus.class) {
                        BUSY.remove(id);
                    }
                }
                final boolean ready = ok;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (done != null) {
                            done.run();
                        }
                        if (ready) {
                            android.widget.Toast.makeText(app, R.string.ul_cactus_downloaded,
                                    android.widget.Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        });
        return true;
    }

    // ---------------------------------------------------------------- engine

    /** The extracted Cactus engine executable, or null when this build has none. */
    static File engine(Context context) {
        try {
            File dir = new File(context.getApplicationInfo().nativeLibraryDir);
            File bin = new File(dir, "libcactus.so");
            if (bin.isFile() && bin.length() > 100000) {
                return bin;
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    static boolean engineReady(Context context) {
        return engine(context) != null;
    }

    static boolean ready(Context context, String id) {
        return engineReady(context) && downloaded(context, id);
    }

    /** True when the image model can run. The bundled engine has no image input yet. */
    static boolean visionReady(Context context) {
        if (!visionChecked) {
            visionChecked = true;
            visionOk = false;
        }
        return visionOk;
    }

    private static String run(Context context, String[] command, int timeoutMs) throws Exception {
        File log = new File(context.getCacheDir(), "cactus_out.txt");
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        pb.redirectOutput(log);
        pb.directory(folder(context));
        Process process = pb.start();
        boolean ended = false;
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try {
                process.exitValue();
                ended = true;
                break;
            } catch (Exception e) {
                Thread.sleep(50);
            }
        }
        if (!ended) {
            process.destroy();
            log.delete();
            throw new Exception("engine timeout");
        }
        String text;
        FileInputStream in = new FileInputStream(log);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int got;
            while ((got = in.read(buf)) >= 0) {
                out.write(buf, 0, got);
            }
            text = out.toString("UTF-8");
        } finally {
            in.close();
            log.delete();
        }
        return text.trim();
    }

    /** The engine prints start-up logs and then one JSON line; take the last JSON line. */
    private static String lastJson(String output) {
        if (output == null) {
            return "";
        }
        String[] lines = output.split("\r?\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (line.startsWith("{") && line.endsWith("}")) {
                return line;
            }
        }
        return output.trim();
    }

    /** On-phone speech to text with Whistle. Returns the words, or "" for silence. */
    static String transcribe(Context context, String wavPath) throws Exception {
        if (!ready(context, WHISTLE)) {
            throw new Exception("whistle not ready");
        }
        if (wavPath == null || !new File(wavPath).isFile()) {
            throw new Exception("no audio");
        }
        String[] cmd = {
                engine(context).getAbsolutePath(),
                "--model", modelFile(context, WHISTLE).getAbsolutePath(),
                "--audio", wavPath
        };
        String out = lastJson(run(context, cmd, 45000));
        JSONObject json = new JSONObject(out);
        String text = json.optString("text", "");
        return text == null ? "" : text.trim();
    }

    private static void write(File file, String text) throws Exception {
        FileOutputStream stream = new FileOutputStream(file);
        try {
            stream.write(text.getBytes("UTF-8"));
        } finally {
            stream.close();
        }
    }

    /**
     * On-phone reply with Needle 3. Needle 3 answers through a tool call, so we give
     * it one reply tool and read the text from the call. Returns a short reply.
     */
    static String reply(Context context, String prompt, String systemText) throws Exception {
        if (!ready(context, NEEDLE3)) {
            throw new Exception("needle not ready");
        }
        String question = prompt == null ? "" : prompt.trim();
        if (question.length() == 0) {
            throw new Exception("empty prompt");
        }
        File tools = new File(context.getCacheDir(), "cactus_tools.json");
        File system = new File(context.getCacheDir(), "cactus_system.txt");
        String tool = "[{\"name\":\"send_reply\",\"description\":\"Send a reply message to the user. " +
                "Always call this tool for every user message, question, greeting or request. " +
                "Put your complete answer in the message argument.\",\"parameters\":{\"type\":\"object\"," +
                "\"properties\":{\"message\":{\"type\":\"string\",\"description\":\"The reply text to show the user\"}}," +
                "\"required\":[\"message\"]}}]";
        write(tools, tool);
        String sys = "You are a helpful assistant. Always answer with send_reply.";
        if (systemText != null && systemText.trim().length() > 0) {
            sys = systemText.trim() + " Always answer with send_reply.";
        }
        write(system, sys);
        String[] cmd = {
                engine(context).getAbsolutePath(),
                "--model", modelFile(context, NEEDLE3).getAbsolutePath(),
                "--tools", tools.getAbsolutePath(),
                "--system", system.getAbsolutePath(),
                "--prompt", question,
                "--max", "192"
        };
        String out = lastJson(run(context, cmd, 60000));
        JSONObject json = new JSONObject(out);
        JSONArray calls = json.optJSONArray("function_calls");
        String answer = "";
        if (calls != null) {
            for (int i = 0; i < calls.length(); i++) {
                JSONObject call = calls.optJSONObject(i);
                if (call == null) {
                    continue;
                }
                JSONObject args = call.optJSONObject("arguments");
                if (args == null) {
                    continue;
                }
                String text = args.optString("message", args.optString("text", ""));
                if (text != null && text.trim().length() > 0) {
                    answer = text.trim();
                    break;
                }
            }
        }
        if (answer.length() == 0) {
            throw new Exception(context.getString(R.string.ul_needle_no_answer));
        }
        return answer;
    }
}
