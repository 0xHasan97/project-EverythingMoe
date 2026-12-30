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
import java.util.List;
import java.util.Locale;

/**
 * Talks to an OpenAI-compatible chat endpoint. HTTPS goes through HttpURLConnection.
 * Plain HTTP is allowed only for a private, local model server on the same network.
 */
final class AiClient {

    private static final int TIMEOUT_MS = 45000;

    private AiClient() {
    }

    static String complete(Context context, String system, List<AiChat.Msg> history) throws Exception {
        String endpoint = AiConfig.endpoint(context).replaceAll("/+$", "");
        String url = endpoint.endsWith("/chat/completions") ? endpoint : endpoint + "/chat/completions";
        String key = AiConfig.apiKey(context);

        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", system));
        int from = Math.max(0, history.size() - 20);
        for (int i = from; i < history.size(); i++) {
            AiChat.Msg msg = history.get(i);
            messages.put(new JSONObject().put("role", msg.role).put("content", msg.content));
        }
        JSONObject body = new JSONObject();
        body.put("model", AiConfig.model(context));
        body.put("messages", messages);
        body.put("temperature", 0.4);
        body.put("max_tokens", 500);
        String payload = body.toString();

        String response = post(url, key, payload);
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

    private static String post(String url, String key, String payload) throws Exception {
        if (url.toLowerCase(Locale.US).startsWith("https://")) {
            return postHttps(url, key, payload);
        }
        if (url.toLowerCase(Locale.US).startsWith("http://")) {
            return postLocalHttp(url, key, payload);
        }
        throw new Exception("Use an https:// or http:// endpoint address");
    }

    private static String postHttps(String url, String key, String payload) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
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

    /** Plain HTTP to a private or loopback address only (a local model server). */
    private static String postLocalHttp(String url, String key, String payload) throws Exception {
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
            socket.connect(new java.net.InetSocketAddress(address, port), TIMEOUT_MS);
            socket.setSoTimeout(TIMEOUT_MS);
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
