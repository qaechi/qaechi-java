package io.github.qaechi.contracts;

import java.util.Collection;

/** Validation with the limits of the JSON Schema. */
final class Checks {

    private Checks() {
    }

    static String required(String name, String value, int max) {
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return max(name, value, max);
    }

    static String optional(String name, String value, int min, int max) {
        if (value == null) {
            return null;
        }
        if (value.length() < min) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
        return max(name, value, max);
    }

    static String max(String name, String value, int max) {
        if (value != null && value.length() > max) {
            throw new IllegalArgumentException(name + " is longer than " + max + " characters");
        }
        return value;
    }

    static <T> T notNull(String name, T value) {
        if (value == null) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value;
    }

    static void maxItems(String name, Collection<?> items, int max) {
        if (items.size() > max) {
            throw new IllegalArgumentException(name + " has more than " + max + " items");
        }
    }
}
