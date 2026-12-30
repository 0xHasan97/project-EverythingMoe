package com.everythingmoe.app;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;

import java.net.URLDecoder;
import java.util.EnumMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the PC pairing code from QR text and decodes QR codes from camera frames.
 * Plain Java only (ZXing core), so the parser and decoder can be unit tested.
 */
final class PcLink {

    static final class Link {
        final String host;
        final String code;

        Link(String host, String code) {
            this.host = host;
            this.code = code == null ? "" : code;
        }
    }

    private static final Pattern CODE = Pattern.compile(
            "(?i)[\"']?(?:code|token|pin|key|pair|secret)[\"']?\\s*[:=]\\s*[\"']?([A-Za-z0-9._~-]{2,128})");
    private static final Pattern URL = Pattern.compile("(?i)https?://[^\\s\"'<>,}\\]\\\\]+");

    private PcLink() {
    }

    /** Decodes a QR code from a YUV plane of the camera (luminance only). */
    static String decodeYuv(byte[] luminance, int width, int height) {
        if (luminance == null || width <= 0 || height <= 0 || luminance.length < width * height) {
            return null;
        }
        try {
            PlanarYUVLuminanceSource source = new PlanarYUVLuminanceSource(
                    luminance, width, height, 0, 0, width, height, false);
            return read(source);
        } catch (Exception e) {
            return null;
        }
    }

    /** Decodes a QR code from an image (ARGB pixels). */
    static String decodeRgb(int[] pixels, int width, int height) {
        if (pixels == null || width <= 0 || height <= 0 || pixels.length < width * height) {
            return null;
        }
        try {
            RGBLuminanceSource source = new RGBLuminanceSource(width, height, pixels);
            return read(source);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Tries the normal detector, then a clean-image decode (crop, no perspective) and a
     * second binarizer. Some crisp codes fail the normal detector but pass one of these.
     */
    private static String read(com.google.zxing.LuminanceSource source) {
        String text = attempt(new BinaryBitmap(new HybridBinarizer(source)), true);
        if (text != null) {
            return text;
        }
        text = attempt(new BinaryBitmap(new HybridBinarizer(source)), false);
        if (text != null) {
            return text;
        }
        return attempt(new BinaryBitmap(new GlobalHistogramBinarizer(source)), true);
    }

    private static String attempt(BinaryBitmap bitmap, boolean tryHarder) {
        MultiFormatReader reader = new MultiFormatReader();
        Map<DecodeHintType, Object> hints = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
        if (tryHarder) {
            hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        } else {
            hints.put(DecodeHintType.PURE_BARCODE, Boolean.TRUE);
        }
        try {
            Result result = reader.decode(bitmap, hints);
            return result == null ? null : result.getText();
        } catch (Exception e) {
            return null;
        } finally {
            reader.reset();
        }
    }

    /**
     * Turns QR text into a PC link. Accepts JSON (endpoint/address/url + code/token),
     * a URL with query parameters, two lines (address then code) or plain text with
     * an http(s) address and a code word.
     */
    static Link parse(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.length() == 0) {
            return null;
        }
        String code = firstGroup(CODE, text);
        String host = null;

        // JSON object: "endpoint"/"address"/"host"/"server"/"url"
        for (String key : new String[]{"endpoint", "address", "host", "server", "url", "baseUrl", "base_url"}) {
            Pattern p = Pattern.compile("(?i)\"" + key + "\"\\s*:\\s*\"([^\"]+)\"");
            String found = firstGroup(p, text);
            if (found != null) {
                host = found;
                break;
            }
        }

        // Two lines: first line has the address.
        if (host == null && text.contains("\n")) {
            String first = text.substring(0, text.indexOf('\n')).trim();
            if (first.toLowerCase().startsWith("http://") || first.toLowerCase().startsWith("https://")) {
                host = first;
            }
        }

        // Query parameters of any URL in the text.
        if (host == null) {
            Matcher m = URL.matcher(text);
            if (m.find()) {
                String url = m.group();
                String fromQuery = queryParam(url, "endpoint", "address", "host", "server", "url");
                if (fromQuery != null) {
                    host = fromQuery;
                }
                String codeFromQuery = queryParam(url, "code", "token", "pin", "key", "pair");
                if (codeFromQuery != null && code.length() == 0) {
                    code = codeFromQuery;
                }
                if (host == null) {
                    // The URL itself is the address when it has no endpoint parameter.
                    String base = url;
                    int cut = base.indexOf('?');
                    if (cut < 0) {
                        cut = base.indexOf('#');
                    }
                    if (cut >= 0) {
                        base = base.substring(0, cut);
                    }
                    host = base;
                }
            }
        }

        // Query text without a full URL (for example "ultron://pair?endpoint=...").
        if (host == null) {
            String fromQuery = queryParam(text, "endpoint", "address", "host", "server", "url");
            if (fromQuery != null) {
                host = fromQuery;
            }
        }

        if (host == null) {
            return null;
        }
        host = cleanHost(host);
        if (host == null) {
            return null;
        }
        return new Link(host, code);
    }

    private static String queryParam(String url, String... names) {
        int q = url.indexOf('?');
        if (q < 0) {
            return null;
        }
        String query = url.substring(q + 1);
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String name = pair.substring(0, eq);
            for (String wanted : names) {
                if (name.equalsIgnoreCase(wanted)) {
                    String value = pair.substring(eq + 1);
                    try {
                        value = URLDecoder.decode(value, "UTF-8");
                    } catch (Exception e) {
                        // Keep the raw value when it cannot be decoded.
                    }
                    if (value != null && value.trim().length() > 0) {
                        return value.trim();
                    }
                }
            }
        }
        return null;
    }

    private static String firstGroup(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        if (m.find()) {
            return m.groupCount() >= 1 && m.group(1) != null ? m.group(1).trim() : m.group().trim();
        }
        return null;
    }

    /** Cleans the endpoint: trims quotes and trailing slashes, adds /v1 when there is no path. */
    static String cleanHost(String value) {
        if (value == null) {
            return null;
        }
        String host = value.trim();
        while (host.endsWith("\"") || host.endsWith("'")) {
            host = host.substring(0, host.length() - 1).trim();
        }
        String lower = host.toLowerCase();
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            if (lower.contains("://")) {
                return null;
            }
            host = "http://" + host;
            lower = host.toLowerCase();
        }
        while (host.endsWith("/")) {
            host = host.substring(0, host.length() - 1);
        }
        int scheme = lower.indexOf("://") + 3;
        int slash = host.indexOf('/', scheme);
        if (slash < 0) {
            host = host + "/v1";
        }
        return host;
    }
}
