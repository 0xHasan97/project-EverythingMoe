package com.everythingmoe.app;

import java.net.InetAddress;
import java.net.URL;
import java.util.Locale;

/**
 * Address checks for requests a web page can start through the userscript bridge. A page
 * must not be able to reach the phone itself, the home network or link-local services.
 */
final class NetGuard {

    private NetGuard() {
    }

    /** True for names that are local, single-label or reserved for private networks. */
    static boolean blockedHost(String rawHost) {
        if (rawHost == null) {
            return true;
        }
        String host = rawHost.trim().toLowerCase(Locale.US);
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.length() == 0) {
            return true;
        }
        if (host.equals("localhost") || host.endsWith(".localhost")
                || host.endsWith(".local") || host.endsWith(".internal")
                || host.endsWith(".lan") || host.endsWith(".home")
                || host.endsWith(".home.arpa") || host.endsWith(".localdomain")
                || host.endsWith(".intranet")) {
            return true;
        }
        // A single-label name can only be resolved by the local DNS search domains.
        return host.indexOf('.') < 0 && host.indexOf(':') < 0;
    }

    /** False for loopback, private, link-local, carrier-grade NAT and reserved addresses. */
    static boolean publicAddress(InetAddress address) {
        if (address == null || address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        if (bytes == null) {
            return false;
        }
        if (bytes.length == 4) {
            return !blocked4(bytes, 0);
        }
        if (bytes.length != 16) {
            return false;
        }
        int first = bytes[0] & 0xFF;
        int second = bytes[1] & 0xFF;
        // Unique local (fc00::/7), site local (fec0::/10) and multicast (ff00::/8).
        if ((first & 0xFE) == 0xFC || (first == 0xFE && (second & 0xC0) == 0xC0)
                || first == 0xFF) {
            return false;
        }
        boolean zeroPrefix = true;
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) {
                zeroPrefix = false;
                break;
            }
        }
        // IPv4-mapped (::ffff:a.b.c.d) and IPv4-compatible (::a.b.c.d) forms.
        if (zeroPrefix && ((bytes[10] == (byte) 0xFF && bytes[11] == (byte) 0xFF)
                || (bytes[10] == 0 && bytes[11] == 0))) {
            return !blocked4(bytes, 12);
        }
        // 6to4 (2002::/16) embeds an IPv4 address in bytes 2..5.
        if (first == 0x20 && second == 0x02) {
            byte[] embedded = {bytes[2], bytes[3], bytes[4], bytes[5]};
            if (blocked4(embedded, 0)) {
                return false;
            }
        }
        return true;
    }

    /** A URL and the one checked address a socket must connect to. */
    static final class Target {
        URL url;
        String host;
        int port;
        boolean https;
        InetAddress address;
    }

    /** Resolves a public HTTP(S) URL once and returns its first checked address. */
    static Target resolve(String text) {
        if (text == null || text.length() == 0) {
            return null;
        }
        try {
            URL url = new URL(text);
            String scheme = url.getProtocol();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                return null;
            }
            if (url.getUserInfo() != null) {
                return null;
            }
            String rawHost = url.getHost();
            if (rawHost == null || blockedHost(rawHost)) {
                return null;
            }
            String lookup = rawHost;
            if (lookup.startsWith("[") && lookup.endsWith("]")) {
                lookup = lookup.substring(1, lookup.length() - 1);
            }
            InetAddress[] all = InetAddress.getAllByName(lookup);
            if (all == null || all.length == 0) {
                return null;
            }
            for (InetAddress address : all) {
                if (!publicAddress(address)) {
                    return null;
                }
            }
            Target target = new Target();
            target.url = url;
            target.host = lookup.toLowerCase(Locale.US);
            target.https = "https".equalsIgnoreCase(scheme);
            target.port = url.getPort() > 0 ? url.getPort() : (target.https ? 443 : 80);
            target.address = all[0];
            return target;
        } catch (Exception bad) {
            return null;
        }
    }

    /** True when a URL is HTTP(S) to a public address, with no embedded credentials. */
    static boolean publicUrl(String text) {
        return resolve(text) != null;
    }

    private static boolean blocked4(byte[] bytes, int offset) {
        int a = bytes[offset] & 0xFF;
        int b = bytes[offset + 1] & 0xFF;
        int c = bytes[offset + 2] & 0xFF;
        return a == 0 || a == 10 || a == 127
                || (a == 100 && b >= 64 && b <= 127)
                || (a == 169 && b == 254)
                || (a == 172 && b >= 16 && b <= 31)
                || (a == 192 && b == 168)
                || (a == 192 && b == 0 && (c == 0 || c == 2))
                || (a == 198 && (b == 18 || b == 19))
                || (a == 198 && b == 51 && c == 100)
                || (a == 203 && b == 0 && c == 113)
                || a >= 224;
    }
}
