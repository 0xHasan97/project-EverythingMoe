package com.everythingmoe.app;

import java.util.List;

/** Builds the message after an extract-all run, including skipped entries. */
final class ArchiveReport {

    private ArchiveReport() {
    }

    static String done(int count, String base, List<String> skipped, String error) {
        if (error != null) {
            return error;
        }
        String done = "Extracted " + count + (count == 1 ? " file" : " files")
                + " to Download/" + base;
        if (skipped == null || skipped.isEmpty()) {
            return done;
        }
        StringBuilder names = new StringBuilder();
        int limit = Math.min(3, skipped.size());
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                names.append(", ");
            }
            names.append(skipped.get(i));
        }
        if (skipped.size() > limit) {
            names.append(" and ").append(skipped.size() - limit).append(" more");
        }
        return done + "; " + skipped.size() + (skipped.size() == 1
                ? " file could not be read: "
                : " files could not be read: ") + names;
    }
}
