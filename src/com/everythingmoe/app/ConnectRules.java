package com.everythingmoe.app;

import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The userscript @connect allowlist. A GM request may only go to the page's own host or
 * to a host named by an enabled script that runs on that page. No @connect lines means
 * same-host requests only. Private addresses are blocked separately by NetGuard.
 */
final class ConnectRules {

    private ConnectRules() {
    }

    static boolean allows(String pageUrl, String targetUrl, List<String> connects) {
        String pageHost = host(pageUrl);
        String targetHost = host(targetUrl);
        if (pageHost.length() == 0 || targetHost.length() == 0) {
            return false;
        }
        if (connects == null || connects.isEmpty()) {
            return sameHost(pageHost, targetHost);
        }
        for (String raw : connects) {
            if (matchesRule(raw, pageHost, targetHost)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesRule(String raw, String pageHost, String targetHost) {
        if (raw == null) {
            return false;
        }
        String rule = raw.trim().toLowerCase(Locale.US);
        if (rule.length() == 0) {
            return false;
        }
        if (rule.equals("*")) {
            return true;
        }
        if (rule.equals("self")) {
            return sameHost(pageHost, targetHost);
        }
        if (rule.startsWith("http://") || rule.startsWith("https://")) {
            rule = host(rule);
        } else {
            int slash = rule.indexOf('/');
            if (slash >= 0) {
                rule = rule.substring(0, slash);
            }
            int colon = rule.indexOf(':');
            if (colon >= 0 && rule.indexOf(']') < 0) {
                rule = rule.substring(0, colon);
            }
        }
        if (rule.startsWith("*.")) {
            rule = rule.substring(2);
        }
        while (rule.startsWith(".")) {
            rule = rule.substring(1);
        }
        while (rule.endsWith(".")) {
            rule = rule.substring(0, rule.length() - 1);
        }
        if (rule.length() == 0) {
            return false;
        }
        if (rule.indexOf('*') >= 0) {
            return Pattern.compile(wildcard(rule)).matcher(targetHost).matches();
        }
        return targetHost.equals(rule) || targetHost.endsWith("." + rule);
    }

    private static boolean sameHost(String pageHost, String targetHost) {
        return pageHost.equals(targetHost)
                || bare(pageHost).equals(bare(targetHost));
    }

    private static String bare(String host) {
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    private static String wildcard(String rule) {
        StringBuilder regex = new StringBuilder("^");
        StringBuilder part = new StringBuilder();
        for (int i = 0; i < rule.length(); i++) {
            char c = rule.charAt(i);
            if (c == '*') {
                if (part.length() > 0) {
                    regex.append(Pattern.quote(part.toString()));
                    part.setLength(0);
                }
                regex.append(".*");
            } else {
                part.append(c);
            }
        }
        if (part.length() > 0) {
            regex.append(Pattern.quote(part.toString()));
        }
        return regex.append('$').toString();
    }

    private static String host(String url) {
        if (url == null) {
            return "";
        }
        try {
            String value = new URL(url).getHost();
            if (value == null) {
                return "";
            }
            value = value.toLowerCase(Locale.US);
            if (value.startsWith("[") && value.endsWith("]")) {
                value = value.substring(1, value.length() - 1);
            }
            while (value.endsWith(".")) {
                value = value.substring(0, value.length() - 1);
            }
            return value;
        } catch (Exception bad) {
            return "";
        }
    }
}
