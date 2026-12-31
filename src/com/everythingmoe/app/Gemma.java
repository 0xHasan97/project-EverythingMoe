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

    /** LFM3 Omni 2B GGUF files on Hugging Face. No model is inside the APK. */
    static final Choice[] MODELS = {
            new Choice("LFM3 Omni 2B Q6_K (about 1.4 GB)",
                    "https://huggingface.co/abliter8-ai/lfm3-2b-omni-abliter8-gguf/resolve/main/LFM3-Omni-2B-Abliter8-Q6_K.gguf",
                    1427640256L),
            new Choice("LFM3 Omni 2B Q8_0 (about 1.8 GB)",
                    "https://huggingface.co/abliter8-ai/lfm3-2b-omni-abliter8-gguf/resolve/main/LFM3-Omni-2B-Abliter8-Q8_0.gguf",
                    1846240224L)
    };

    /** Image input component that is loaded with the model when you send pictures. */
    static final String MMPROJ_NAME = "mmproj-LFM3-Omni-2B-Abliter8-BF16.gguf";
    static final String MMPROJ_URL =
            "https://huggingface.co/abliter8-ai/lfm3-2b-omni-abliter8-gguf/resolve/main/" + MMPROJ_NAME;
    static final long MMPROJ_BYTES = 949840640L;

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
        return serverCommand(modelPath, "", port);
    }

    /**
     * Command with the image input file (mmproj) when it is on the phone. The LFM3 Omni
     * model card asks for --jinja and --reasoning off: the chat template needs jinja and
     * the model is not a reasoning model.
     */
    static String serverCommand(String modelPath, String mmprojPath, int port) {
        String command = "llama-server -m \"" + modelPath + "\" ";
        if (mmprojPath != null && mmprojPath.length() > 0) {
            command += "--mmproj \"" + mmprojPath + "\" ";
        }
        return command + "--jinja --reasoning off --host 127.0.0.1 --port " + port;
    }

    /** True for an image input file (mmproj) from the LFM3 Omni download or a pick. */
    static boolean isMmprojName(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.US);
        return lower.startsWith("mmproj") && lower.endsWith(".gguf");
    }

    /** The image input file in the model folder: the app's own file first, else any mmproj GGUF. */
    static String findMmproj(java.io.File dir) {
        if (dir == null) {
            return "";
        }
        java.io.File own = new java.io.File(dir, MMPROJ_NAME);
        if (own.isFile()) {
            return own.getAbsolutePath();
        }
        java.io.File[] files = dir.listFiles();
        if (files != null) {
            for (java.io.File file : files) {
                if (file.isFile() && isMmprojName(file.getName())) {
                    return file.getAbsolutePath();
                }
            }
        }
        return "";
    }
}
