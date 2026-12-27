package com.everythingmoe.app;

import android.content.Intent;
import android.webkit.JavascriptInterface;
import android.widget.Toast;

/** The EMApp JavaScript bridge mounted in BrowserActivity's WebView. */
final class BrowserBridge {

    private final BrowserActivity host;
    /** Bridge call budget: at most BUDGET_CALLS calls in one BUDGET_WINDOW_MS window. */
    private static final int BUDGET_CALLS = 30;
    private static final long BUDGET_WINDOW_MS = 10000;
    private long windowStart;
    private int windowCount;

    BrowserBridge(BrowserActivity host) {
        this.host = host;
    }

    /** True while the page is inside its call budget. Extra calls are dropped. */
    private synchronized boolean allow() {
        long now = android.os.SystemClock.uptimeMillis();
        if (windowStart == 0 || now - windowStart >= BUDGET_WINDOW_MS) {
            windowStart = now;
            windowCount = 0;
        }
        if (windowCount >= BUDGET_CALLS) {
            return false;
        }
        windowCount++;
        return true;
    }

    /** Calls from the GM_download shim in the userscript engine. */
    @JavascriptInterface
    public void download(final String url, final String name, final String mime,
                         final String token) {
        if (!allow()) {
            return;
        }
        if (!host.validBridgeToken(token) || !host.httpUrl(url)
                || !host.trustedForDownload()) {
            return;
        }
        long touched = host.lastTouchAt;
        if (touched <= 0 || android.os.SystemClock.uptimeMillis() - touched > 15000) {
            return;
        }
        // The page's name and MIME are ignored: the download engine derives both from
        // the URL itself, so a script cannot force an executable or disguise a type.
        final String page = host.pageUrl;
        host.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Downloads.start(host, url, "", "", page);
            }
        });
    }

    private static final int MAX_REDIRECTS = 5;
    private static final int MAX_BODY_BYTES = 2 * 1024 * 1024;
    private static final int MAX_HEADER_COUNT = 64;
    private static final int MAX_HEADER_BYTES = 32768;

    /** Splits the script's headers into a small safe set (no Host, length or hop headers). */
    private static java.util.LinkedHashMap<String, String> requestHeaders(String json)
            throws Exception {
        java.util.LinkedHashMap<String, String> headers =
                new java.util.LinkedHashMap<String, String>();
        if (json == null || json.length() == 0 || json.length() > 0 && json.length() <= 2) {
            return headers;
        }
        if (json.length() > MAX_HEADER_BYTES) {
            throw new java.io.IOException("Request headers are too large");
        }
        org.json.JSONObject object = new org.json.JSONObject(json);
        java.util.Iterator<String> keys = object.keys();
        int bytes = 0;
        while (keys.hasNext()) {
            if (headers.size() >= MAX_HEADER_COUNT) {
                throw new java.io.IOException("Too many request headers");
            }
            String key = keys.next();
            String value = object.optString(key, "");
            if (key == null || key.length() == 0 || key.length() > 128
                    || value.length() > 8192 || value.indexOf('\r') >= 0
                    || value.indexOf('\n') >= 0 || key.indexOf('\r') >= 0
                    || key.indexOf('\n') >= 0) {
                throw new java.io.IOException("Invalid request header");
            }
            String low = key.toLowerCase(java.util.Locale.US);
            if (low.equals("host") || low.equals("content-length")
                    || low.equals("connection") || low.equals("transfer-encoding")
                    || low.equals("upgrade") || low.equals("expect")
                    || low.startsWith("proxy-")) {
                continue;
            }
            bytes += key.length() + value.length();
            if (bytes > MAX_HEADER_BYTES) {
                throw new java.io.IOException("Request headers are too large");
            }
            headers.put(key, value);
        }
        return headers;
    }

    /** Cross-origin request for the userscript GM_xmlhttpRequest shim. */
    @JavascriptInterface
    public void request(final String token, final String id, final String method,
                        final String url, final String headersJson, final String body) {
        if (!allow()) {
            return;
        }
        if (!host.validBridgeToken(token) || !host.httpUrl(url) || id == null
                || id.length() > 64) {
            return;
        }
        Bg.thread(new Runnable() {
            @Override
            public void run() {
                java.net.HttpURLConnection connection = null;
                int status = -1;
                String statusText = "";
                String text = "";
                String finalUrl = url == null ? "" : url;
                StringBuilder responseHeaders = new StringBuilder();
                try {
                    String verb = method == null || method.length() == 0 ? "GET"
                            : method.toUpperCase(java.util.Locale.US);
                    if (!("GET".equals(verb) || "POST".equals(verb) || "PUT".equals(verb)
                            || "DELETE".equals(verb) || "HEAD".equals(verb)
                            || "OPTIONS".equals(verb))) {
                        throw new java.io.IOException("Method not allowed");
                    }
                    byte[] payload = body == null || body.length() == 0 ? null
                            : body.getBytes("UTF-8");
                    if (payload != null && payload.length > MAX_BODY_BYTES) {
                        throw new java.io.IOException("Request body is too large");
                    }
                    java.util.LinkedHashMap<String, String> headers =
                            requestHeaders(headersJson);
                    String current = url;
                    for (int hop = 0; ; hop++) {
                        if (!NetGuard.publicUrl(current)) {
                            throw new java.io.IOException("Blocked address");
                        }
                        connection = (java.net.HttpURLConnection)
                                new java.net.URL(current).openConnection();
                        connection.setRequestMethod(verb);
                        connection.setConnectTimeout(15000);
                        connection.setReadTimeout(20000);
                        connection.setInstanceFollowRedirects(false);
                        connection.setRequestProperty("User-Agent", WebSetup.MOBILE_UA);
                        for (java.util.Map.Entry<String, String> entry
                                : headers.entrySet()) {
                            connection.setRequestProperty(entry.getKey(), entry.getValue());
                        }
                        if (payload != null && payload.length > 0 && !"GET".equals(verb)
                                && !"HEAD".equals(verb)) {
                            connection.setDoOutput(true);
                            connection.setFixedLengthStreamingMode(payload.length);
                            java.io.OutputStream out = connection.getOutputStream();
                            try {
                                out.write(payload);
                            } finally {
                                out.close();
                            }
                        }
                        status = connection.getResponseCode();
                        statusText = connection.getResponseMessage() == null ? ""
                                : connection.getResponseMessage();
                        boolean redirect = status == 301 || status == 302 || status == 303
                                || status == 307 || status == 308;
                        if (!redirect) {
                            break;
                        }
                        String location = connection.getHeaderField("Location");
                        if (location == null || location.length() == 0) {
                            break;
                        }
                        if (hop >= MAX_REDIRECTS) {
                            throw new java.io.IOException("Too many redirects");
                        }
                        java.net.URL next = new java.net.URL(connection.getURL(), location);
                        current = next.toString();
                        if (status == 303 || ((status == 301 || status == 302)
                                && "POST".equals(verb))) {
                            verb = "GET";
                            payload = null;
                        }
                        connection.disconnect();
                        connection = null;
                    }
                    finalUrl = connection.getURL() == null ? current
                            : connection.getURL().toString();
                    for (java.util.Map.Entry<String, java.util.List<String>> entry
                            : connection.getHeaderFields().entrySet()) {
                        if (responseHeaders.length() > MAX_HEADER_BYTES) {
                            break;
                        }
                        if (entry.getKey() != null && entry.getValue() != null) {
                            responseHeaders.append(entry.getKey()).append(": ");
                            for (int i = 0; i < entry.getValue().size(); i++) {
                                if (i > 0) {
                                    responseHeaders.append(", ");
                                }
                                responseHeaders.append(entry.getValue().get(i));
                            }
                            responseHeaders.append("\r\n");
                        }
                    }
                    java.io.InputStream in = status >= 400 ? connection.getErrorStream()
                            : connection.getInputStream();
                    if (in != null) {
                        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
                        byte[] chunk = new byte[16384];
                        int got;
                        while ((got = in.read(chunk)) > 0 && buffer.size() < 4 * 1024 * 1024) {
                            buffer.write(chunk, 0, got);
                        }
                        in.close();
                        text = new String(buffer.toByteArray(), "UTF-8");
                    }
                } catch (Throwable bad) {
                    status = -1;
                    statusText = bad.getMessage() == null ? "request failed"
                            : bad.getMessage();
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                    }
                }
                final int code = status;
                final String reason = statusText;
                final String reply = text;
                final String at = finalUrl;
                final String headerText = responseHeaders.toString();
                host.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        host.evalScript("window.__emGmXhr&&window.__emGmXhr("
                                + org.json.JSONObject.quote(id) + "," + code + ","
                                + org.json.JSONObject.quote(reason) + ","
                                + org.json.JSONObject.quote(reply) + ","
                                + org.json.JSONObject.quote(at) + ","
                                + org.json.JSONObject.quote(headerText) + ");");
                    }
                });
            }
        }, "em-userscript-xhr").start();
    }

    @JavascriptInterface
    public String version() {
        return "2";
    }

    /** A source the page pointed a player at. */
    @JavascriptInterface
    public void media(final String url, final String mime, final String token) {
        if (!allow()) {
            return;
        }
        if (!host.validBridgeToken(token) || !host.httpUrl(url)
                || !host.httpUrl(host.pageUrl)) {
            return;
        }
        if (!Sniff.note(url, mime)) {
            return;
        }
        host.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (host.isFinishing()) {
                    return;
                }
                host.updateDownloadButton();
                Toast.makeText(host, "Video found - tap the download button",
                        Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** Age-gated X profiles open in the reader instead of the login wall. */
    @JavascriptInterface
    public void openX(final String handle, final String token) {
        if (!allow()) {
            return;
        }
        if (!host.validBridgeToken(token) || !XGate.matches(host.pageUrl)) {
            return;
        }
        if (handle == null) {
            return;
        }
        final String user = handle.trim();
        if (!user.matches("[A-Za-z0-9_]{1,20}")) {
            return;
        }
        host.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (host.isFinishing()) {
                    return;
                }
                Intent intent = new Intent(host, XViewerActivity.class);
                intent.putExtra(XViewerActivity.EXTRA_HANDLE, user);
                intent.putExtra(XViewerActivity.EXTRA_NAME, host.siteName);
                host.startActivity(intent);
                host.finish();
            }
        });
    }
}
