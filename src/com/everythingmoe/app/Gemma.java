package com.everythingmoe.app;

import java.util.Locale;

/** Gemma model choices and small helpers for the on-phone Gemma page (plain Java). */
final class Gemma {

    static final class Choice {
        final String name;
        final String url;
        final long bytes;

        Choice(String name, String url, long bytes) {
            this.name = name;
            this.url = url;
            this.bytes = bytes;
        }
    }

    /** Gemma GGUF files on Hugging Face. No model is inside the APK. */
    static final Choice[] MODELS = {
            new Choice("Gemma 3 1B (Q4, about 0.8 GB)",
                    "https://huggingface.co/bartowski/google_gemma-3-1b-it-GGUF/resolve/main/google_gemma-3-1b-it-Q4_K_M.gguf",
                    806058496L),
            new Choice("Gemma 2 2B (Q4, about 1.7 GB)",
                    "https://huggingface.co/bartowski/gemma-2-2b-it-GGUF/resolve/main/gemma-2-2b-it-Q4_K_M.gguf",
                    1708582752L)
    };

    /** Free space kept after the model for the app and the runtime. */
    static final long BUFFER = 250L * 1024 * 1024;

    static final int DEFAULT_PORT = 8081;
    static final String DEFAULT_ENDPOINT = "http://127.0.0.1:8081/v1";

    private Gemma() {
    }

    static boolean fits(long freeBytes, long modelBytes) {
        return modelBytes > 0 && freeBytes >= modelBytes + BUFFER;
    }

    static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.US, "%.0f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.US, "%.0f MB", mb);
        }
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    /** File name part of a model URL, without query text. */
    static String fileName(String url) {
        if (url == null) {
            return "gemma.gguf";
        }
        String clean = url.trim();
        int q = clean.indexOf('?');
        if (q >= 0) {
            clean = clean.substring(0, q);
        }
        int slash = clean.lastIndexOf('/');
        String name = slash >= 0 ? clean.substring(slash + 1) : clean;
        name = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.length() == 0) {
            return "gemma.gguf";
        }
        return name;
    }

    /** Port of an http endpoint, or the default Gemma port. */
    static int portOf(String endpoint) {
        if (endpoint != null) {
            try {
                int scheme = endpoint.indexOf("://");
                int colon = endpoint.indexOf(':', scheme + 3);
                int slash = endpoint.indexOf('/', scheme + 3);
                if (colon > 0 && (slash < 0 || colon < slash)) {
                    int port = Integer.parseInt(endpoint.substring(colon + 1,
                            slash < 0 ? endpoint.length() : slash).trim());
                    if (port > 0 && port < 65536) {
                        return port;
                    }
                }
            } catch (Exception e) {
                // Fall through to the default port.
            }
        }
        return DEFAULT_PORT;
    }

    /** Server URL of an endpoint: the endpoint itself with /models added. */
    static String modelsUrl(String endpoint) {
        String base = endpoint == null ? "" : endpoint.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.length() == 0) {
            return "";
        }
        if (base.endsWith("/v1")) {
            return base + "/models";
        }
        return base + "/v1/models";
    }

    /** Command for Termux llama.cpp on this phone. */
    static String serverCommand(String modelPath, int port) {
        return "llama-server -m \"" + modelPath + "\" --host 127.0.0.1 --port " + port;
    }
}
