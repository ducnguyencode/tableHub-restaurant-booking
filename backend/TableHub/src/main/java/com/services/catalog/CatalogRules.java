package com.services.catalog;

import java.net.URI;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class CatalogRules {
    private CatalogRules() {}

    static void require(boolean valid, String message) {
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    static String text(String value, int limit, boolean required) {
        String clean = value == null || value.isBlank() ? null : value.strip();
        require(!required || clean != null, "Please fill in the required fields.");
        require(clean == null || clean.length() <= limit, "This field cannot exceed " + limit + " characters.");
        return clean;
    }

    static String option(String value, Set<String> choices) {
        require(value != null && choices.contains(value), "Invalid value.");
        return value;
    }

    static String slug(String value) {
        String clean = text(value, 200, true);
        require(clean.matches("[a-z0-9]+(?:-[a-z0-9]+)*"), "Use only lowercase letters, digits and hyphens in the URL slug.");
        return clean;
    }

    static String url(String value, boolean required) {
        String clean = text(value, 2048, required);
        if (clean == null) return null;
        try {
            URI uri = URI.create(clean);
            if (uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) {
                return clean;
            }
        } catch (IllegalArgumentException ignored) {
            // Report invalid and unsupported URLs the same way.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The image URL must use HTTP or HTTPS.");
    }

    static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "The requested resource was not found.");
    }
}
