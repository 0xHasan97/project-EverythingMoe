package com.everythingmoe.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Talks to the configured AI providers. A linked PC answers first, then any paid
 * provider that is switched on, then the free providers one after another (the last
 * one that worked is tried first) and the custom "Another AI" address. HTTPS goes
 * through HttpURLConnection; plain HTTP is allowed only for a local address.
 */
final class AiClient {

    private static final int TIMEOUT_MS = 45000;
    /** On-phone models on a phone CPU are slower; give them more time. */
    private static final int LOCAL_TIMEOUT_MS = 180000;

    private AiClient() {
    }

    static String complete(Context context, String system, List<AiChat.Msg> history) throws Exception {
        AiChat.Msg lastUser = null;
        for (int i = history.size() - 1; i >= 0; i--) {
            if ("user".equals(history.get(i).role)) {
                lastUser = history.get(i);
                break;
            }
        }
        // Chat module: Needle 3 on the phone answers plain text messages.
        Exception offlineError = null;
        if (AiModules.offlineModel(context, AiModules.LLM, Cactus.NEEDLE3).length() > 0) {
            if (Cactus.ready(context, Cactus.NEEDLE3) && lastUser != null
                    && !lastUser.hasImage() && !lastUser.hasAudio()) {
                try {
                    return Cactus.reply(context, lastUser.content, "");
                } catch (Exception e) {
                    offlineError = e;
                }
            }
        }
        List<String> order = buildOrder(context, preferred(context, lastUser));
        if (order.isEmpty()) {
            throw offlineError != null ? offlineError
                    : new Exception(context.getString(R.string.ai_not_configured));
        }
        Exception last = null;
        for (String id : order) {
            try {
                String reply = callOne(context, id, system, history);
                context.getSharedPreferences("ai_assistant", Context.MODE_PRIVATE)
                        .edit().putString("last_ok", id).apply();
                return reply;
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new Exception(context.getString(R.string.ai_not_configured));
    }

    /**
     * The provider the user pinned for this message's segment: Listen for a voice
     * message, Look for a picture, Chat for plain text. Empty when Automatic.
     */
    private static String preferred(Context context, AiChat.Msg last) {
        String value;
        if (last != null && last.hasAudio()) {
            value = AiModules.apiProvider(context, AiModules.STT);
        } else if (last != null && last.hasImage()) {
            value = AiModules.apiProvider(context, AiModules.VISION);
        } else {
            value = AiModules.apiProvider(context, AiModules.LLM);
        }
        if (value.length() == 0 || !AiKeys.configured(context, value)) {
            return "";
        }
        return value;
    }

    private static List<String> buildOrder(Context context, String preferred) {
        List<String> list = new ArrayList<String>();
        // Offline: the on-phone model answers first. Online: paid providers stay first.
        boolean online = CallNet.online(context);
        boolean gemma = AiKeys.configured(context, AiKeys.GEMMA);
        if (!online && gemma) {
            list.add(AiKeys.GEMMA);
        }
        for (String id : AiKeys.PAID) {
            if (AiKeys.enabled(context, id) && AiKeys.configured(context, id)) {
                list.add(id);
            }
        }
        if (online && gemma) {
            list.add(AiKeys.GEMMA);
        }
        String lastOk = context.getSharedPreferences("ai_assistant", Context.MODE_PRIVATE)
                .getString("last_ok", "");
        int start = 0;
        for (int i = 0; i < AiKeys.FREE.length; i++) {
            if (AiKeys.FREE[i].equals(lastOk)) {
                start = i;
                break;
            }
        }
        for (int i = 0; i < AiKeys.FREE.length; i++) {
            String id = AiKeys.FREE[(start + i) % AiKeys.FREE.length];
            if (AiKeys.configured(context, id)) {
                list.add(id);
            }
        }
        if (AiKeys.configured(context, AiKeys.CUSTOM)) {
            list.add(AiKeys.CUSTOM);
        }
        if (preferred != null && preferred.length() > 0 && AiKeys.configured(context, preferred)) {
            list.remove(preferred);
            list.add(0, preferred);
        }
        return list;
    }

    private static String callOne(Context context, String id, String system,
                                  List<AiChat.Msg> history) throws Exception {
        String endpoint = AiKeys.endpoint(context, id).replaceAll("/+$", "");
        if (endpoint.length() == 0) {
            throw new Exception(context.getString(R.string.ai_not_configured));
        }
        String key = AiKeys.code(context, id);
        String model = AiKeys.model(context, id);

        JSONArray chat = new JSONArray();
        int from = Math.max(0, history.size() - 20);
        for (int i = from; i < history.size(); i++) {
            AiChat.Msg msg = history.get(i);
            chat.put(messageJson(msg));
        }

        if (endpoint.contains("anthropic.com")) {
            return callAnthropic(endpoint, key, model, system, chat);
        }

        String url = endpoint.endsWith("/chat/completions")
                ? endpoint : endpoint + "/chat/completions";
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", system));
        for (int i = 0; i < chat.length(); i++) {
            messages.put(chat.get(i));
        }
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("messages", messages);
        body.put("temperature", 0.4);
        body.put("max_tokens", 500);
        String response = post(url, key, body.toString(),
                AiKeys.GEMMA.equals(id) ? LOCAL_TIMEOUT_MS : TIMEOUT_MS);
        JSONObject root = new JSONObject(response);
        if (root.has("error")) {
            JSONObject error = root.optJSONObject("error");
            String message = error == null ? root.optString("error") : error.optString("message");
            throw new Exception(message.length() == 0 ? "The endpoint returned an error" : message);
        }
        JSONArray choices = root.optJSONArray("choices");
        if (choices == null || choices.length() == 0) {
            throw new Exception("The endpoint sent no answer");
        }
        JSONObject message = choices.getJSONObject(0).optJSONObject("message");
        String content = message == null ? "" : message.optString("content", "");
        content = content == null ? "" : content.trim();
        if (content.length() == 0) {
            throw new Exception("The endpoint sent an empty answer");
        }
        return content;
    }

    /**
     * One chat message. A message with a picture uses the OpenAI vision form: the
     * content is a list of a text part and an image_url data part (JPEG base64).
     */
    private static JSONObject messageJson(AiChat.Msg msg) throws Exception {
        JSONObject item = new JSONObject().put("role", msg.role);
        if (msg.hasAudio()) {
            java.io.File sound = new java.io.File(msg.audio);
            byte[] wav = sound.isFile() && sound.length() > 44 && sound.length() < 8 * 1024 * 1024
                    ? readBytes(sound) : null;
            if (wav != null) {
                String said = msg.content.length() > 0 ? msg.content
                        : "The user sent this voice message from the phone microphone. "
                        + "Listen to it and answer it as a spoken request.";
                JSONArray parts = new JSONArray();
                parts.put(new JSONObject().put("type", "text").put("text", said));
                parts.put(new JSONObject().put("type", "input_audio").put("input_audio",
                        new JSONObject().put("data", android.util.Base64.encodeToString(wav,
                                android.util.Base64.NO_WRAP)).put("format", "wav")));
                return item.put("content", parts);
            }
            if (msg.content.length() == 0) {
                return item.put("content", "(voice message)");
            }
        }
        if (!msg.hasImage()) {
            return item.put("content", msg.content);
        }
        java.io.File file = new java.io.File(msg.image);
        byte[] bytes = file.isFile() && file.length() > 0 && file.length() < 8 * 1024 * 1024
                ? readBytes(file) : null;
        if (bytes == null) {
            return item.put("content", msg.content);
        }
        String text = msg.content.length() > 0 ? msg.content : "Describe this image.";
        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("type", "text").put("text", text));
        parts.put(new JSONObject().put("type", "image_url").put("image_url",
                new JSONObject().put("url", "data:image/jpeg;base64,"
                        + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))));
        return item.put("content", parts);
    }

    private static byte[] readBytes(java.io.File file) {
        java.io.FileInputStream in = null;
        try {
            in = new java.io.FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int got;
            while ((got = in.read(buf)) >= 0) {
                out.write(buf, 0, got);
            }
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception e) {
                    // Already closed.
                }
            }
        }
    }

    private static String callAnthropic(String endpoint, String key, String model, String system,
                                        JSONArray chat) throws Exception {
        String url = endpoint + "/messages";
        JSONArray messages = new JSONArray();
        for (int i = 0; i < chat.length(); i++) {
            JSONObject item = chat.optJSONObject(i);
            if (item == null) {
                continue;
            }
            Object content = item.opt("content");
            messages.put(new JSONObject()
                    .put("role", item.optString("role", "user"))
                    .put("content", content instanceof JSONArray
                            ? item.optString("text", "(image attached)") : item.optString("content", "")));
        }
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("max_tokens", 600);
        body.put("system", system);
        body.put("messages", messages);
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("x-api-key", key);
            connection.setRequestProperty("anthropic-version", "2023-06-01");
            byte[] bytes = body.toString().getBytes("UTF-8");
            connection.setFixedLengthStreamingMode(bytes.length);
            OutputStream out = connection.getOutputStream();
            try {
                out.write(bytes);
            } finally {
                out.close();
            }
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String text = stream == null ? "" : readAll(stream);
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code + (text.length() > 0 ? ": " + shortText(text) : ""));
            }
            JSONObject root = new JSONObject(text);
            JSONArray content = root.optJSONArray("content");
            if (content == null || content.length() == 0) {
                throw new Exception("The endpoint sent no answer");
            }
            StringBuilder reply = new StringBuilder();
            for (int i = 0; i < content.length(); i++) {
                JSONObject part = content.optJSONObject(i);
                if (part != null && "text".equals(part.optString("type"))) {
                    reply.append(part.optString("text", ""));
                }
            }
            String answer = reply.toString().trim();
            if (answer.length() == 0) {
                throw new Exception("The endpoint sent an empty answer");
            }
            return answer;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String post(String url, String key, String payload, int timeoutMs) throws Exception {
        if (url.toLowerCase(Locale.US).startsWith("https://")) {
            return postHttps(url, key, payload, timeoutMs);
        }
        if (url.toLowerCase(Locale.US).startsWith("http://")) {
            return postLocalHttp(url, key, payload, timeoutMs);
        }
        throw new Exception("Use an https:// or http:// endpoint address");
    }

    private static String postHttps(String url, String key, String payload, int timeoutMs) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            if (key.length() > 0) {
                connection.setRequestProperty("Authorization", "Bearer " + key);
            }
            byte[] bytes = payload.getBytes("UTF-8");
            connection.setFixedLengthStreamingMode(bytes.length);
            OutputStream out = connection.getOutputStream();
            try {
                out.write(bytes);
            } finally {
                out.close();
            }
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String text = stream == null ? "" : readAll(stream);
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code + (text.length() > 0 ? ": " + shortText(text) : ""));
            }
            return text;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Plain HTTP to a private or loopback address only (a local model server or a linked PC). */
    private static String postLocalHttp(String url, String key, String payload, int timeoutMs) throws Exception {
        URL parsed = new URL(url);
        String host = parsed.getHost();
        InetAddress address = InetAddress.getByName(host);
        if (!address.isLoopbackAddress() && !address.isSiteLocalAddress()) {
            throw new Exception("Plain http:// works only for a local server. Use https:// for the internet");
        }
        int port = parsed.getPort() < 0 ? 80 : parsed.getPort();
        String path = parsed.getFile();
        if (path == null || path.length() == 0) {
            path = "/";
        }
        Socket socket = new Socket();
        try {
            socket.connect(new java.net.InetSocketAddress(address, port), timeoutMs);
            socket.setSoTimeout(timeoutMs);
            byte[] bytes = payload.getBytes("UTF-8");
            StringBuilder head = new StringBuilder();
            head.append("POST ").append(path).append(" HTTP/1.1\r\n");
            head.append("Host: ").append(host).append(':').append(port).append("\r\n");
            head.append("Content-Type: application/json; charset=utf-8\r\n");
            head.append("Accept: application/json\r\n");
            head.append("Connection: close\r\n");
            if (key.length() > 0) {
                head.append("Authorization: Bearer ").append(key).append("\r\n");
            }
            head.append("Content-Length: ").append(bytes.length).append("\r\n\r\n");
            OutputStream out = socket.getOutputStream();
            out.write(head.toString().getBytes("UTF-8"));
            out.write(bytes);
            out.flush();

            InputStream in = socket.getInputStream();
            String raw = readAll(in);
            int split = raw.indexOf("\r\n\r\n");
            if (split < 0) {
                throw new Exception("The local server sent an empty answer");
            }
            String header = raw.substring(0, split);
            String body = raw.substring(split + 4);
            String statusLine = header.split("\r\n")[0];
            int code = 0;
            try {
                String[] parts = statusLine.split(" ");
                if (parts.length > 1) {
                    code = Integer.parseInt(parts[1]);
                }
            } catch (NumberFormatException e) {
                code = 0;
            }
            if (header.toLowerCase(Locale.US).contains("transfer-encoding: chunked")) {
                body = dechunk(body);
            }
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code + (body.length() > 0 ? ": " + shortText(body) : ""));
            }
            return body;
        } finally {
            socket.close();
        }
    }

    private static String dechunk(String body) {
        StringBuilder out = new StringBuilder();
        int pos = 0;
        while (pos < body.length()) {
            int lineEnd = body.indexOf("\r\n", pos);
            if (lineEnd < 0) {
                break;
            }
            String sizeText = body.substring(pos, lineEnd).trim();
            int size;
            try {
                size = Integer.parseInt(sizeText, 16);
            } catch (NumberFormatException e) {
                break;
            }
            if (size <= 0) {
                break;
            }
            int start = lineEnd + 2;
            int end = Math.min(body.length(), start + size);
            out.append(body, start, end);
            pos = end + 2;
        }
        return out.toString();
    }

    private static String shortText(String text) {
        String clean = text.trim().replaceAll("\\s+", " ");
        return clean.length() > 180 ? clean.substring(0, 180) : clean;
    }

    private static String readAll(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int got;
            while ((got = in.read(buf)) >= 0) {
                out.write(buf, 0, got);
                if (out.size() > 1024 * 1024) {
                    break;
                }
            }
            return out.toString("UTF-8");
        } finally {
            in.close();
        }
    }
}
