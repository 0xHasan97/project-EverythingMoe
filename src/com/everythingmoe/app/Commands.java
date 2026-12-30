package com.everythingmoe.app;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a typed or spoken sentence into one phone action. Plain Java only (no Android
 * types), so the parser is covered by the desktop tests in run-tests.ps1.
 */
final class Commands {

    enum Kind {
        TORCH_ON, TORCH_OFF, TORCH_TOGGLE,
        VOLUME_UP, VOLUME_DOWN, VOLUME_SET,
        BATTERY, TIMER, ALARM, OPEN_APP, WAKE, SCAN, HELP, UNKNOWN,
        PILOT_TAP, PILOT_SWIPE, PILOT_SCROLL, PILOT_BACK, PILOT_HOME, PILOT_RECENTS,
        PILOT_TYPE, PILOT_WAIT
    }

    static final class Command {
        final Kind kind;
        final int value;
        final int value2;
        final String text;

        Command(Kind kind, int value, String text) {
            this(kind, value, 0, text);
        }

        Command(Kind kind, int value, int value2, String text) {
            this.kind = kind;
            this.value = value;
            this.value2 = value2;
            this.text = text == null ? "" : text;
        }
    }

    private static final Pattern NUMBER = Pattern.compile("\\d+");
    private static final Pattern DURATION = Pattern.compile(
            "(\\d+)\\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s)\\b");
    private static final Pattern CLOCK_AMPM = Pattern.compile(
            "(\\d{1,2})(?:\\s*[:.]\\s*(\\d{1,2}))?\\s*(am|pm)\\b");
    private static final Pattern CLOCK_COLON = Pattern.compile(
            "(\\d{1,2})\\s*[:.]\\s*(\\d{2})\\b");
    private static final Pattern CLOCK_SPACE = Pattern.compile(
            "\\b(\\d{1,2})\\s+(\\d{2})\\b");
    private static final Pattern CLOCK_AT = Pattern.compile("\\bat\\s+(\\d{1,2})\\b");
    private static final Pattern MAC_IN_TEXT = Pattern.compile(
            "[0-9a-f]{2}(?:[:.\\- ]?[0-9a-f]{2}){5}");
    private static final Pattern TAP_PATTERN = Pattern.compile("\\b(?:tap|click) (\\d{1,5}) (\\d{1,5})\\b");
    private static final Pattern SWIPE_PATTERN = Pattern.compile(
            "\\b(?:swipe|drag) (\\d{1,5}) (\\d{1,5}) (\\d{1,5}) (\\d{1,5})\\b");

    private Commands() {
    }

    static Command parse(String input) {
        String raw = input == null ? "" : input.trim().toLowerCase(Locale.US);
        if (raw.length() == 0) {
            return new Command(Kind.UNKNOWN, 0, "");
        }
        String norm = raw.replace('\u2019', ' ').replace('\'', ' ')
                .replaceAll("[^a-z0-9:.\\- ]", " ")
                .replaceAll("\\s+", " ").trim();
        if (norm.length() == 0) {
            return new Command(Kind.UNKNOWN, 0, "");
        }
        if (norm.equals("help") || norm.equals("commands") || norm.startsWith("what can you do")
                || norm.startsWith("what can i say") || norm.startsWith("list commands")) {
            return new Command(Kind.HELP, 0, "");
        }

        if (norm.startsWith("type ") || norm.startsWith("write ")) {
            String body = norm.substring(norm.indexOf(' ') + 1).trim();
            if (body.length() > 0) {
                return new Command(Kind.PILOT_TYPE, 0, body);
            }
        }

        Matcher macMatcher = MAC_IN_TEXT.matcher(norm);
        String mac = macMatcher.find() ? normalizeMac(macMatcher.group()) : null;
        if (mac != null && (hasWord(norm, "wake") || hasWord(norm, "lan") || norm.contains("wake on")
                || norm.contains("magic packet"))) {
            return new Command(Kind.WAKE, 0, mac);
        }

        if (norm.contains("torch") || norm.contains("flashlight") || norm.contains("flash light")) {
            if (hasWord(norm, "off") || hasWord(norm, "stop") || hasWord(norm, "close")
                    || hasWord(norm, "disable") || norm.contains("turn off")) {
                return new Command(Kind.TORCH_OFF, 0, "");
            }
            if (hasWord(norm, "on") || hasWord(norm, "enable") || hasWord(norm, "start")
                    || norm.contains("turn on")) {
                return new Command(Kind.TORCH_ON, 0, "");
            }
            return new Command(Kind.TORCH_TOGGLE, 0, "");
        }

        if (norm.equals("mute") || norm.equals("louder") || norm.equals("quieter")
                || norm.contains("volume") || hasWord(norm, "sound")) {
            if (norm.contains("mute")) {
                return new Command(Kind.VOLUME_SET, 0, "");
            }
            int number = firstNumber(norm);
            if (number >= 0) {
                return new Command(Kind.VOLUME_SET, Math.max(0, Math.min(100, number)), "");
            }
            if (hasWord(norm, "up") || hasWord(norm, "raise") || hasWord(norm, "increase")
                    || hasWord(norm, "louder") || hasWord(norm, "higher")) {
                return new Command(Kind.VOLUME_UP, 0, "");
            }
            if (hasWord(norm, "down") || hasWord(norm, "lower") || hasWord(norm, "decrease")
                    || hasWord(norm, "quieter") || hasWord(norm, "softer")) {
                return new Command(Kind.VOLUME_DOWN, 0, "");
            }
            return new Command(Kind.UNKNOWN, 0, "volume");
        }

        if (hasWord(norm, "battery") || hasWord(norm, "charging") || hasWord(norm, "charge")) {
            return new Command(Kind.BATTERY, 0, "");
        }

        if (norm.contains("timer") || norm.contains("countdown") || hasWord(norm, "remind")) {
            int seconds = durationSeconds(norm);
            return new Command(seconds > 0 ? Kind.TIMER : Kind.UNKNOWN, seconds, "timer");
        }

        if (norm.contains("alarm") || norm.contains("wake me")) {
            int minutes = timeOfDay(norm);
            return new Command(minutes >= 0 ? Kind.ALARM : Kind.UNKNOWN, minutes, "alarm");
        }

        Matcher tap = TAP_PATTERN.matcher(norm);
        if (tap.find()) {
            return new Command(Kind.PILOT_TAP, Integer.parseInt(tap.group(1)),
                    Integer.parseInt(tap.group(2)), "");
        }
        Matcher swipe = SWIPE_PATTERN.matcher(norm);
        if (swipe.find()) {
            return new Command(Kind.PILOT_SWIPE, 0, swipe.group(1) + " " + swipe.group(2)
                    + " " + swipe.group(3) + " " + swipe.group(4));
        }
        if (norm.equals("scroll down") || norm.equals("scroll up") || norm.equals("scroll")) {
            return new Command(Kind.PILOT_SCROLL, 0, norm.equals("scroll up") ? "up" : "down");
        }
        if (norm.equals("back") || norm.equals("go back")) {
            return new Command(Kind.PILOT_BACK, 0, "");
        }
        if (norm.equals("home") || norm.equals("go home")) {
            return new Command(Kind.PILOT_HOME, 0, "");
        }
        if (norm.equals("recents") || norm.equals("recent apps") || norm.equals("show recent apps")) {
            return new Command(Kind.PILOT_RECENTS, 0, "");
        }
        if (norm.startsWith("wait ")) {
            int wait = firstNumber(norm);
            if (wait > 0) {
                boolean millis = norm.contains("ms") || norm.contains("millisecond");
                return new Command(Kind.PILOT_WAIT,
                        (int) Math.min(millis ? wait : (long) wait * 1000L, 30000L), "");
            }
        }

        if ((norm.contains("scan") && (norm.equals("scan") || norm.contains("network")
                || hasWord(norm, "lan") || hasWord(norm, "wifi") || norm.contains("devices")))
                || norm.contains("find devices") || norm.contains("who is on")) {
            return new Command(Kind.SCAN, 0, "");
        }

        String[] openers = {"open ", "launch ", "start app ", "run app "};
        for (String opener : openers) {
            if (norm.startsWith(opener)) {
                String name = norm.substring(opener.length()).trim();
                if (name.startsWith("the ")) {
                    name = name.substring(4).trim();
                }
                if (name.length() > 0) {
                    return new Command(Kind.OPEN_APP, 0, name);
                }
            }
        }

        return new Command(Kind.UNKNOWN, 0, "");
    }

    /** The short command list shown for "help". */
    static String help() {
        return "Try: torch on, torch off, volume up, volume down, volume 50, mute, battery, "
                + "timer 5 minutes, alarm 7:30, open camera, scan network, "
                + "wake aa:bb:cc:dd:ee:ff. With the accessibility agent on: "
                + "tap 500 800, swipe 500 1200 500 400, scroll down, type hello, back, home, wait 2.";
    }

    /** The command text after a "CMD:" line in an AI reply, or null when there is none. */
    static String aiCommand(String reply) {
        if (reply == null) {
            return null;
        }
        String[] lines = reply.split("\\r?\\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.regionMatches(true, 0, "CMD:", 0, 4)) {
                String command = trimmed.substring(4).trim();
                if (command.length() > 0) {
                    return command;
                }
            }
        }
        return null;
    }

    /** Returns aa:bb:cc:dd:ee:ff for a MAC written with : - . or spaces, else null. */
    static String normalizeMac(String input) {
        if (input == null) {
            return null;
        }
        String lower = input.toLowerCase(Locale.US).trim();
        String[] parts = lower.split("[:.\\-\\s]+");
        if (parts.length == 6) {
            StringBuilder out = new StringBuilder();
            for (String part : parts) {
                if (!part.matches("[0-9a-f]{2}")) {
                    return null;
                }
                if (out.length() > 0) {
                    out.append(':');
                }
                out.append(part);
            }
            return out.toString();
        }
        String compact = lower.replaceAll("[:.\\-\\s]", "");
        if (!compact.matches("[0-9a-f]{12}")) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 12; i += 2) {
            if (i > 0) {
                out.append(':');
            }
            out.append(compact, i, i + 2);
        }
        return out.toString();
    }

    private static boolean hasWord(String text, String word) {
        return Pattern.compile("\\b" + Pattern.quote(word) + "\\b").matcher(text).find();
    }

    private static int firstNumber(String text) {
        Matcher m = NUMBER.matcher(text);
        if (!m.find()) {
            return -1;
        }
        try {
            return Integer.parseInt(m.group());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static int durationSeconds(String norm) {
        Matcher m = DURATION.matcher(norm);
        if (m.find()) {
            int amount;
            try {
                amount = Integer.parseInt(m.group(1));
            } catch (NumberFormatException e) {
                return -1;
            }
            String unit = m.group(2);
            int step = unit.startsWith("h") ? 3600 : (unit.startsWith("s") ? 1 : 60);
            long total = (long) amount * step;
            if (total <= 0) {
                return -1;
            }
            return (int) Math.min(total, 24 * 3600L);
        }
        int amount = firstNumber(norm);
        if (amount <= 0) {
            return -1;
        }
        return (int) Math.min((long) amount * 60L, 24 * 3600L);
    }

    private static int timeOfDay(String norm) {
        Matcher m = CLOCK_AMPM.matcher(norm);
        if (m.find()) {
            return toMinutes(m.group(1), m.group(2), m.group(3));
        }
        m = CLOCK_COLON.matcher(norm);
        if (m.find()) {
            return toMinutes(m.group(1), m.group(2), null);
        }
        m = CLOCK_SPACE.matcher(norm);
        if (m.find()) {
            return toMinutes(m.group(1), m.group(2), null);
        }
        m = CLOCK_AT.matcher(norm);
        if (m.find()) {
            return toMinutes(m.group(1), null, null);
        }
        return -1;
    }

    private static int toMinutes(String hourText, String minuteText, String half) {
        int hour;
        int minute = 0;
        try {
            hour = Integer.parseInt(hourText);
            if (minuteText != null) {
                minute = Integer.parseInt(minuteText);
            }
        } catch (NumberFormatException e) {
            return -1;
        }
        if (half != null) {
            if (hour < 1 || hour > 12) {
                return -1;
            }
            if ("am".equals(half)) {
                if (hour == 12) {
                    hour = 0;
                }
            } else if (hour != 12) {
                hour += 12;
            }
        }
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
            return -1;
        }
        return hour * 60 + minute;
    }
}
