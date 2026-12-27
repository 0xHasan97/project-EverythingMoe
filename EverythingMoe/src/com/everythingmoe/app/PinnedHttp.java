package com.everythingmoe.app;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * The HTTP client behind GM_xmlhttpRequest. Each hop resolves the host once, checks every
 * address with NetGuard, and opens the socket to that checked address, so a second DNS
 * answer cannot move the request onto the phone or the home network. HTTPS still checks
 * the certificate and host name for the original host.
 */
final class PinnedHttp {

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 20000;
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_HEADER_COUNT = 64;
    private static final int MAX_HEADER_BYTES = 32768;
    private static final int MAX_LINE = 16384;
    private static final String MOBILE_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";

    static final class Response {
        int status = -1;
        String reason = "";
        String finalUrl = "";
        final Map<String, List<String>> headers = new LinkedHashMap<String, List<String>>();
        byte[] body = new byte[0];
    }

    private PinnedHttp() {
    }

    static Response request(String method, String url, Map<String, String> headers,
                            byte[] body, int maxRedirects) throws Exception {
        String verb = method == null || method.length() == 0 ? "GET"
                : method.toUpperCase(Locale.US);
        if (!("GET".equals(verb) || "POST".equals(verb) || "PUT".equals(verb)
                || "DELETE".equals(verb) || "HEAD".equals(verb) || "OPTIONS".equals(verb))) {
            throw new IOException("Method not allowed");
        }
        Map<String, String> sent = new LinkedHashMap<String, String>();
        if (headers != null) {
            sent.putAll(headers);
        }
        String current = url;
        for (int hop = 0; ; hop++) {
            NetGuard.Target target = NetGuard.resolve(current);
            if (target == null) {
                throw new IOException("Blocked address");
            }
            Response response = once(verb, target, sent, body);
            boolean redirect = response.status == 301 || response.status == 302
                    || response.status == 303 || response.status == 307 || response.status == 308;
            if (!redirect) {
                response.finalUrl = current;
                return response;
            }
            List<String> locations = headerValues(response.headers, "Location");
            String location = locations.isEmpty() ? "" : locations.get(0);
            if (location.length() == 0) {
                response.finalUrl = current;
                return response;
            }
            if (hop >= maxRedirects) {
                throw new IOException("Too many redirects");
            }
            URL next = new URL(new URL(current), location);
            if (response.status == 303 || ((response.status == 301 || response.status == 302)
                    && "POST".equals(verb))) {
                verb = "GET";
                body = null;
            }
            if (!sameHost(target, next)) {
                removeHeader(sent, "Authorization");
                removeHeader(sent, "Cookie");
                removeHeader(sent, "Proxy-Authorization");
            }
            current = next.toString();
        }
    }

    private static Response once(String verb, NetGuard.Target target, Map<String, String> headers,
                                 byte[] body) throws Exception {
        Socket plain = new Socket();
        Socket socket = plain;
        try {
            plain.connect(new InetSocketAddress(target.address, target.port), CONNECT_TIMEOUT_MS);
            if (!NetGuard.publicAddress(plain.getInetAddress())) {
                throw new IOException("Blocked address");
            }
            plain.setSoTimeout(READ_TIMEOUT_MS);
            if (target.https) {
                SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
                SSLSocket ssl = (SSLSocket) factory.createSocket(plain, target.host,
                        target.port, true);
                socket = ssl;
                SSLParameters params = ssl.getSSLParameters();
                if (!isAddress(target.host)) {
                    try {
                        params.setServerNames(Collections.singletonList(
                                new SNIHostName(target.host)));
                    } catch (Throwable old) {
                        // Older TLS stacks do not expose SNI; the certificate check still runs.
                    }
                }
                try {
                    params.setEndpointIdentificationAlgorithm("HTTPS");
                } catch (Throwable old) {
                    // API 23 and some desktop stacks use the manual check below.
                }
                ssl.setSSLParameters(params);
                ssl.setSoTimeout(READ_TIMEOUT_MS);
                ssl.startHandshake();
                if (!verified(target, ssl.getSession())) {
                    throw new SSLPeerUnverifiedException("Hostname verification failed");
                }
            }

            StringBuilder head = new StringBuilder();
            URL url = target.url;
            String path = url.getFile();
            if (path == null || path.length() == 0) {
                path = "/";
            }
            head.append(verb).append(' ').append(path).append(" HTTP/1.1\r\n");
            head.append("Host: ").append(hostHeader(target)).append("\r\n");
            boolean hasAgent = false;
            boolean hasLength = false;
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                String low = entry.getKey().toLowerCase(Locale.US);
                if (low.equals("host") || low.equals("content-length")
                        || low.equals("connection") || low.equals("transfer-encoding")) {
                    continue;
                }
                if (low.equals("user-agent")) {
                    hasAgent = true;
                }
                head.append(entry.getKey()).append(": ").append(entry.getValue()).append("\r\n");
            }
            if (!hasAgent) {
                head.append("User-Agent: ").append(MOBILE_UA).append("\r\n");
                head.append("Accept-Encoding: identity\r\n");
            }
            if (body != null && body.length > 0 && !"GET".equals(verb) && !"HEAD".equals(verb)) {
                head.append("Content-Length: ").append(body.length).append("\r\n");
                hasLength = true;
            } else if ("POST".equals(verb) || "PUT".equals(verb)) {
                head.append("Content-Length: 0\r\n");
                hasLength = true;
            }
            head.append("Connection: close\r\n\r\n");
            OutputStream out = socket.getOutputStream();
            out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
            if (hasLength && body != null && body.length > 0 && !"GET".equals(verb)
                    && !"HEAD".equals(verb)) {
                out.write(body);
            }
            out.flush();

            InputStream in = new BufferedInputStream(socket.getInputStream(), 16384);
            Response response = new Response();
            String statusLine = readLine(in);
            if (statusLine == null || statusLine.length() == 0) {
                throw new IOException("Empty response");
            }
            String[] parts = statusLine.split(" ", 3);
            try {
                response.status = Integer.parseInt(parts.length > 1 ? parts[1] : "-1");
            } catch (NumberFormatException bad) {
                throw new IOException("Bad response");
            }
            response.reason = parts.length > 2 ? parts[2] : "";
            int headerCount = 0;
            int headerBytes = 0;
            String line;
            while ((line = readLine(in)) != null && line.length() > 0) {
                headerCount++;
                headerBytes += line.length();
                if (headerCount > MAX_HEADER_COUNT || headerBytes > MAX_HEADER_BYTES) {
                    throw new IOException("Response headers too large");
                }
                int colon = line.indexOf(':');
                if (colon <= 0) {
                    continue;
                }
                String name = line.substring(0, colon).trim();
                String value = line.substring(colon + 1).trim();
                List<String> values = response.headers.get(name);
                if (values == null) {
                    values = new ArrayList<String>();
                    response.headers.put(name, values);
                }
                values.add(value);
            }
            boolean noBody = "HEAD".equals(verb) || response.status == 204
                    || response.status == 304 || response.status < 200;
            if (!noBody) {
                String transfer = firstHeader(response.headers, "Transfer-Encoding");
                String lengthText = firstHeader(response.headers, "Content-Length");
                long wanted = -1;
                if (transfer != null && transfer.toLowerCase(Locale.US).contains("chunked")) {
                    response.body = readChunked(in);
                } else {
                    if (lengthText != null) {
                        try {
                            wanted = Long.parseLong(lengthText.trim());
                        } catch (NumberFormatException bad) {
                            wanted = -1;
                        }
                    }
                    response.body = readFixed(in, wanted);
                }
            }
            return response;
        } finally {
            try {
                socket.close();
            } catch (Throwable bad) {
                // Closing a failed connection has nothing left to report.
            }
            if (socket != plain) {
                try {
                    plain.close();
                } catch (Throwable bad) {
                    // Already closed by the TLS socket.
                }
            }
        }
    }

    private static boolean verified(NetGuard.Target target, SSLSession session) {
        try {
            javax.net.ssl.HostnameVerifier verifier =
                    HttpsURLConnection.getDefaultHostnameVerifier();
            if (verifier != null && verifier.verify(target.host, session)) {
                return true;
            }
        } catch (Throwable bad) {
            // Fall back to the certificate name check below.
        }
        try {
            Certificate[] chain = session.getPeerCertificates();
            if (chain == null || chain.length == 0 || !(chain[0] instanceof X509Certificate)) {
                return false;
            }
            X509Certificate cert = (X509Certificate) chain[0];
            Collection<List<?>> names = cert.getSubjectAlternativeNames();
            boolean sawDns = false;
            if (names != null) {
                for (List<?> entry : names) {
                    if (entry.size() < 2 || !(entry.get(0) instanceof Integer)) {
                        continue;
                    }
                    int type = (Integer) entry.get(0);
                    String value = String.valueOf(entry.get(1));
                    if (type == 2) {
                        sawDns = true;
                        if (nameMatches(value, target.host)) {
                            return true;
                        }
                    } else if (type == 7 && isAddress(target.host)
                            && value.equals(target.host)) {
                        return true;
                    }
                }
            }
            if (!sawDns && !isAddress(target.host)) {
                String subject = cert.getSubjectX500Principal().getName();
                int at = subject.indexOf("CN=");
                if (at >= 0) {
                    String cn = subject.substring(at + 3);
                    int comma = cn.indexOf(',');
                    if (comma >= 0) {
                        cn = cn.substring(0, comma);
                    }
                    return nameMatches(cn.trim(), target.host);
                }
            }
        } catch (Throwable bad) {
            return false;
        }
        return false;
    }

    private static boolean nameMatches(String pattern, String host) {
        String p = pattern.toLowerCase(Locale.US);
        String h = host.toLowerCase(Locale.US);
        if (p.startsWith("*.")) {
            String suffix = p.substring(1);
            return h.endsWith(suffix) && h.length() > suffix.length()
                    && h.indexOf('.', 0) == h.length() - suffix.length();
        }
        return p.equals(h);
    }

    private static boolean isAddress(String host) {
        if (host == null) {
            return false;
        }
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (!(c == '.' || c == ':' || (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F'))) {
                return false;
            }
        }
        return host.indexOf(':') >= 0 || host.indexOf('.') >= 0;
    }

    private static String hostHeader(NetGuard.Target target) {
        String host = target.url.getHost();
        if (host == null || host.length() == 0) {
            host = target.host;
        }
        int defaultPort = target.https ? 443 : 80;
        return target.port == defaultPort ? host : host + ":" + target.port;
    }

    private static boolean sameHost(NetGuard.Target target, URL next) {
        String host = next.getHost();
        if (host == null) {
            return false;
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        boolean https = "https".equalsIgnoreCase(next.getProtocol());
        int port = next.getPort() > 0 ? next.getPort() : (https ? 443 : 80);
        return host.equalsIgnoreCase(target.host) && https == target.https
                && port == target.port;
    }

    private static void removeHeader(Map<String, String> headers, String name) {
        List<String> remove = new ArrayList<String>();
        for (String key : headers.keySet()) {
            if (key.equalsIgnoreCase(name)) {
                remove.add(key);
            }
        }
        for (String key : remove) {
            headers.remove(key);
        }
    }

    private static String firstHeader(Map<String, List<String>> headers, String name) {
        List<String> values = headerValues(headers, name);
        return values.isEmpty() ? null : values.get(0);
    }

    private static List<String> headerValues(Map<String, List<String>> headers, String name) {
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return Collections.emptyList();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            int c = in.read();
            if (c < 0) {
                if (out.size() == 0) {
                    return null;
                }
                break;
            }
            if (c == '\n') {
                break;
            }
            if (out.size() >= MAX_LINE) {
                throw new IOException("Response line too long");
            }
            out.write(c);
        }
        byte[] bytes = out.toByteArray();
        int length = bytes.length;
        if (length > 0 && bytes[length - 1] == '\r') {
            length--;
        }
        return new String(bytes, 0, length, StandardCharsets.ISO_8859_1);
    }

    private static byte[] readFixed(InputStream in, long wanted) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[16384];
        long left = wanted < 0 ? Long.MAX_VALUE : wanted;
        while (left > 0 && out.size() < MAX_RESPONSE_BYTES) {
            int want = (int) Math.min(chunk.length, Math.min(left, MAX_RESPONSE_BYTES - out.size()));
            int got = in.read(chunk, 0, want);
            if (got <= 0) {
                break;
            }
            out.write(chunk, 0, got);
            left -= got;
        }
        return out.toByteArray();
    }

    private static byte[] readChunked(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[16384];
        while (out.size() < MAX_RESPONSE_BYTES) {
            String sizeLine = readLine(in);
            if (sizeLine == null) {
                break;
            }
            int semicolon = sizeLine.indexOf(';');
            if (semicolon >= 0) {
                sizeLine = sizeLine.substring(0, semicolon);
            }
            long size;
            try {
                size = Long.parseLong(sizeLine.trim(), 16);
            } catch (NumberFormatException bad) {
                throw new IOException("Bad chunked response");
            }
            if (size <= 0) {
                break;
            }
            long remaining = size;
            while (remaining > 0) {
                int want = (int) Math.min(chunk.length, remaining);
                int got = in.read(chunk, 0, want);
                if (got <= 0) {
                    return out.toByteArray();
                }
                remaining -= got;
                int room = MAX_RESPONSE_BYTES - out.size();
                if (room > 0) {
                    out.write(chunk, 0, Math.min(got, room));
                }
                if (out.size() >= MAX_RESPONSE_BYTES) {
                    return out.toByteArray();
                }
            }
            readLine(in);
        }
        return out.toByteArray();
    }
}
