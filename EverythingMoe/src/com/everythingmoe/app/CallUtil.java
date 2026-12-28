package com.everythingmoe.app;

import java.io.File;
import java.util.Locale;

/** Small names and formatting helpers shared by the offline call screens. */
final class CallUtil {

    private CallUtil() {
    }

    /** A name that is safe as one file name: no folders, control bytes or leading dots. */
    static String safeName(String raw, String fallback) {
        String value = raw == null ? "" : raw.replace('\\', '/');
        int slash = value.lastIndexOf('/');
        if (slash >= 0) {
            value = value.substring(slash + 1);
        }
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < value.length() && clean.length() < 96; i++) {
            char c = value.charAt(i);
            if (c == '\n' || c == '\r' || c == '\t' || c == 0) {
                clean.append('_');
            } else if (c == ':' || c == '*' || c == '?' || c == '"' || c == '<' || c == '>'
                    || c == '|') {
                clean.append('_');
            } else {
                clean.append(c);
            }
        }
        String result = clean.toString().trim();
        while (result.startsWith(".")) {
            result = result.substring(1);
        }
        if (result.length() == 0) {
            result = fallback == null ? "file" : fallback;
        }
        return result;
    }

    /** The id form used in chat file names and addresses. */
    static String safeId(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '-') {
                clean.append(c);
            }
        }
        return clean.toString();
    }

    /** A free file name in a folder: report.pdf, report-2.pdf, report-3.pdf. */
    static File unique(File folder, String name) {
        String clean = safeName(name, "file");
        File first = new File(folder, clean);
        if (!first.exists()) {
            return first;
        }
        String stem = clean;
        String ext = "";
        int dot = clean.lastIndexOf('.');
        if (dot > 0 && dot < clean.length() - 1) {
            stem = clean.substring(0, dot);
            ext = clean.substring(dot);
        }
        for (int n = 2; n < 10000; n++) {
            File next = new File(folder, stem + "-" + n + ext);
            if (!next.exists()) {
                return next;
            }
        }
        return new File(folder, System.currentTimeMillis() + "-" + clean);
    }

    /** The address saved without colons, which is what the peer file keys use. */
    static String addressKey(String address) {
        return address == null ? "" : address.replace(":", "").toLowerCase(Locale.US);
    }

    /** A short peer id: the last four characters, upper case, or the whole value. */
    static String shortId(String address) {
        String key = addressKey(address).toUpperCase(Locale.US);
        return key.length() > 4 ? key.substring(key.length() - 4) : key;
    }

    /** Parses the seconds out of a voice_<seconds>_<amps>_<stamp>.m4a name. */
    static String voiceSeconds(String name) {
        if (name == null) {
            return "0";
        }
        String[] parts = name.split("_");
        if (parts.length > 1 && parts[1].length() > 0) {
            return parts[1];
        }
        return "0";
    }

    /** Parses the waveform digits out of a voice file name. */
    static String voiceAmps(String name) {
        if (name == null) {
            return "";
        }
        String[] parts = name.split("_");
        return parts.length > 3 ? parts[2] : "";
    }
}
