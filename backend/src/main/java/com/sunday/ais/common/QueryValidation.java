package com.sunday.ais.common;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class QueryValidation {
    private static final Set<String> CATEGORIES = Set.of(
            "CARGO", "TANKER", "PASSENGER", "TUG_SERVICE", "FISHING", "PLEASURE", "OTHER");

    private QueryValidation() {
    }

    public static String category(String value) {
        value = optional(value);
        if (value != null && !CATEGORIES.contains(value)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "category must be one of " + CATEGORIES);
        }
        return value;
    }

    public static String optional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public static List<String> categories(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        LinkedHashSet<String> values = new LinkedHashSet<>();
        Arrays.stream(text.split(",", -1)).map(String::trim).forEach(value -> {
            if (value.isEmpty()) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                        "categories contains an empty value");
            }
            values.add(category(value));
        });
        return List.copyOf(values);
    }

    public static void page(int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "page must be >= 1 and size must be between 1 and 100");
        }
    }
}
