package com.everythingmoe.app;

import android.content.Context;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;

/**
 * "LFM3 Omni voice": speech from the on-phone llama.cpp server through its OpenAI
 * compatible /v1/audio/speech endpoint. The phone voice stays the fallback.
 */
final class VoiceOut {

    private static final int TIMEOUT_MS = 60000;
    private static MediaPlayer player;

    private VoiceOut() {
    }

    /** True when the on-phone model and its server are ready to make speech. */
    static boolean modelReady(Context context) {
        return AiKeys.configured(context, AiKeys.GEMMA);
    }

    /**
     * Asks the local server for speech and plays it. Returns false when the local
     * server is not ready; onFail runs on the main thread when the request fails.
     */
    static boolean speakModel(Context context, String text, boolean female, final Runnable onFail) {
        if (text == null || text.trim().length() == 0 || !modelReady(context)) {
            return false;
        }
        final Context app = context.getApplicationContext();
        final String endpoint = AiKeys.gemmaEndpoint(app).replaceAll("/+$", "");
        final String model = AiKeys.gemmaModel(app);
        final String input = text.trim();
        final boolean low = female;
        final Handler main = new Handler(Looper.getMainLooper());
        Bg.io(new Runnable() {
            @Override
            public void run() {
                File out = new File(app.getCacheDir(), "tts_reply.wav");
                boolean ok = false;
                try {
                    JSONObject body = new JSONObject();
                    body.put("model", model);
                    body.put("input", input);
                    body.put("voice", low ? "female" : "male");
                    body.put("lang", "en");
                    body.put("response_format", "wav");
                    byte[] wav = post(endpoint + "/audio/speech", body.toString());
                    if (wav != null && wav.length > 44 && wav[0] == 'R' && wav[1] == 'I') {
                        FileOutputStream stream = new FileOutputStream(out);
                        try {
                            stream.write(wav);
                        } finally {
                            stream.close();
                        }
                        ok = true;
                    }
                } catch (Exception e) {
                    ok = false;
                }
                final boolean ready = ok;
                final File file = out;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ready) {
                            play(file);
                        } else if (onFail != null) {
                            onFail.run();
                        }
                    }
                });
            }
        });
        return true;
    }

    /**
     * Asks an API provider for speech through its OpenAI compatible /audio/speech
     * endpoint and plays it. Returns false when the provider is not configured.
     */
    static boolean speakProvider(Context context, String providerId, String text, boolean female,
                                 final Runnable onFail) {
        if (text == null || text.trim().length() == 0 || providerId == null
                || providerId.length() == 0 || !AiKeys.configured(context, providerId)) {
            return false;
        }
        final Context app = context.getApplicationContext();
        final String endpoint = AiKeys.endpoint(app, providerId).replaceAll("/+$", "");
        if (endpoint.length() == 0) {
            return false;
        }
        final String model = AiKeys.OPENAI.equals(providerId) ? "tts-1" : AiKeys.model(app, providerId);
        final String input = text.trim();
        final String voice = female ? "nova" : "onyx";
        final String key = AiKeys.code(app, providerId);
        final Handler main = new Handler(Looper.getMainLooper());
        Bg.io(new Runnable() {
            @Override
            public void run() {
                File out = new File(app.getCacheDir(), "tts_api.bin");
                boolean ok = false;
                try {
                    JSONObject body = new JSONObject();
                    body.put("model", model);
                    body.put("input", input);
                    body.put("voice", voice);
                    body.put("response_format", "mp3");
                    byte[] audio = openAiPost(endpoint + "/audio/speech", key, body.toString());
                    if (audio != null && audio.length > 512) {
                        FileOutputStream stream = new FileOutputStream(out);
                        try {
                            stream.write(audio);
                        } finally {
                            stream.close();
                        }
                        ok = true;
                    }
                } catch (Exception e) {
                    ok = false;
                }
                final boolean ready = ok;
                final File file = out;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ready) {
                            play(file);
                        } else if (onFail != null) {
                            onFail.run();
                        }
                    }
                });
            }
        });
        return true;
    }

    /** HTTPS (or private local HTTP) POST that returns the raw body bytes. */
    private static byte[] openAiPost(String url, String key, String payload) throws Exception {
        URL parsed = new URL(url);
        if (!"https".equalsIgnoreCase(parsed.getProtocol())) {
            InetAddress address = InetAddress.getByName(parsed.getHost());
            if (!address.isLoopbackAddress() && !address.isSiteLocalAddress()) {
                throw new Exception("local only");
            }
        }
        HttpURLConnection connection = (HttpURLConnection) parsed.openConnection();
        try {
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (key != null && key.length() > 0) {
                connection.setRequestProperty("Authorization", "Bearer " + key);
            }
            byte[] bytes = payload.getBytes("UTF-8");
            OutputStream out = connection.getOutputStream();
            try {
                out.write(bytes);
            } finally {
                out.close();
            }
            if (connection.getResponseCode() < 200 || connection.getResponseCode() >= 300) {
                return null;
            }
            InputStream in = connection.getInputStream();
            try {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int got;
                while ((got = in.read(chunk)) >= 0) {
                    buffer.write(chunk, 0, got);
                    if (buffer.size() > 8 * 1024 * 1024) {
                        break;
                    }
                }
                return buffer.toByteArray();
            } finally {
                in.close();
            }
        } finally {
            connection.disconnect();
        }
    }

    private static void play(File file) {
        stop();
        try {
            player = new MediaPlayer();
            player.setDataSource(file.getAbsolutePath());
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    try {
                        mp.release();
                    } catch (Exception e) {
                        // Already released.
                    }
                }
            });
            player.prepare();
            player.start();
        } catch (Exception e) {
            stop();
        }
    }

    /** Stops any speech that is playing. */
    static void stop() {
        if (player != null) {
            try {
                player.stop();
                player.release();
            } catch (Exception e) {
                // Already stopped.
            }
            player = null;
        }
    }

    /** Plain HTTP POST to the loopback server; returns the body bytes or null. */
    private static byte[] post(String url, String payload) throws Exception {
        URL parsed = new URL(url);
        InetAddress address = InetAddress.getByName(parsed.getHost());
        if (!address.isLoopbackAddress() && !address.isSiteLocalAddress()) {
            return null;
        }
        int port = parsed.getPort() < 0 ? 80 : parsed.getPort();
        String path = parsed.getFile();
        if (path == null || path.length() == 0) {
            path = "/";
        }
        byte[] bytes = payload.getBytes("UTF-8");
        Socket socket = new Socket();
        try {
            socket.connect(new java.net.InetSocketAddress(address, port), TIMEOUT_MS);
            socket.setSoTimeout(TIMEOUT_MS);
            StringBuilder head = new StringBuilder();
            head.append("POST ").append(path).append(" HTTP/1.1\r\n");
            head.append("Host: ").append(parsed.getHost()).append(':').append(port).append("\r\n");
            head.append("Content-Type: application/json; charset=utf-8\r\n");
            head.append("Accept: audio/wav, application/octet-stream\r\n");
            head.append("Connection: close\r\n");
            head.append("Content-Length: ").append(bytes.length).append("\r\n\r\n");
            OutputStream out = socket.getOutputStream();
            out.write(head.toString().getBytes("UTF-8"));
            out.write(bytes);
            out.flush();
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            InputStream in = socket.getInputStream();
            byte[] buf = new byte[8192];
            int got;
            while ((got = in.read(buf)) >= 0) {
                raw.write(buf, 0, got);
                if (raw.size() > 16 * 1024 * 1024) {
                    break;
                }
            }
            byte[] all = raw.toByteArray();
            int split = indexOfHeaderEnd(all);
            if (split < 0) {
                return null;
            }
            String header = new String(all, 0, split, "ISO-8859-1");
            String status = header.split("\r\n")[0];
            int code = 0;
            try {
                String[] parts = status.split(" ");
                if (parts.length > 1) {
                    code = Integer.parseInt(parts[1]);
                }
            } catch (NumberFormatException e) {
                code = 0;
            }
            if (code < 200 || code >= 300) {
                return null;
            }
            int start = split + 4;
            int length = all.length - start;
            if (header.toLowerCase(java.util.Locale.US).contains("transfer-encoding: chunked")) {
                return dechunk(all, start);
            }
            byte[] body = new byte[Math.max(0, length)];
            System.arraycopy(all, start, body, 0, body.length);
            return body;
        } finally {
            try {
                socket.close();
            } catch (Exception e) {
                // Already closed.
            }
        }
    }

    private static int indexOfHeaderEnd(byte[] data) {
        for (int i = 0; i + 3 < data.length; i++) {
            if (data[i] == '\r' && data[i + 1] == '\n' && data[i + 2] == '\r' && data[i + 3] == '\n') {
                return i;
            }
        }
        return -1;
    }

    private static byte[] dechunk(byte[] all, int start) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int pos = start;
        while (pos < all.length) {
            int lineEnd = pos;
            while (lineEnd + 1 < all.length && !(all[lineEnd] == '\r' && all[lineEnd + 1] == '\n')) {
                lineEnd++;
            }
            if (lineEnd + 1 >= all.length) {
                break;
            }
            String sizeText = new String(all, pos, lineEnd - pos, "ISO-8859-1").trim();
            int size;
            try {
                int semi = sizeText.indexOf(';');
                if (semi >= 0) {
                    sizeText = sizeText.substring(0, semi).trim();
                }
                size = Integer.parseInt(sizeText, 16);
            } catch (NumberFormatException e) {
                break;
            }
            if (size <= 0) {
                break;
            }
            int from = lineEnd + 2;
            int to = Math.min(all.length, from + size);
            out.write(all, from, to - from);
            pos = to + 2;
        }
        return out.toByteArray();
    }
}
