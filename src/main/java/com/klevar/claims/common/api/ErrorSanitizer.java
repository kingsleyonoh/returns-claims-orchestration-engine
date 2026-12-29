package com.klevar.claims.common.api;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ErrorSanitizer {

    private static final int DEFAULT_MAX_LENGTH = 500;

    private static final Pattern API_KEY_TOKEN = Pattern.compile("\\brce_[A-Za-z0-9_-]{8,}\\b");
    private static final Pattern BEARER_TOKEN = Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern BASIC_AUTH = Pattern.compile("(?i)\\bBasic\\s+[A-Za-z0-9+/=._-]+");
    private static final Pattern KEY_VALUE_SECRET = Pattern.compile(
            "(?i)([\"']?)\\b(api[_-]?key|x-api-key|secret|password|passwd|pepper|token|authorization)\\b([\"']?)\\s*+([:=])\\s*+"
                    + "(?:(\"[^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+\")"
                    + "|('[^'\\\\]*+(?:\\\\.[^'\\\\]*+)*+')"
                    + "|([\"']?)(?:(?:Bearer|Basic)\\s++)?[^\"',;\\s}]+)");
    private static final Pattern URL_CREDENTIALS = Pattern.compile(
            "([a-zA-Z][a-zA-Z0-9+.-]*://)([^/\\s\"'?,#}\\])<>]+)@");
    private static final Pattern JDBC_URL = Pattern.compile("jdbc:[a-zA-Z0-9+.-]+://[^\\s\"']+");
    private static final Pattern WINDOWS_PATH = Pattern.compile("[A-Za-z]:\\\\[^\\s\"']+");
    private static final Pattern UNIX_INTERNAL_PATH = Pattern.compile(
            "(?<![A-Za-z0-9_])/(?:app|var|tmp|home|etc|usr|opt|Users)/[^\\s\"']+");
    private static final Pattern CONTROL_WHITESPACE = Pattern.compile("[\\x00-\\x1F\\x7F]+");

    private ErrorSanitizer() {
    }

    public static String sanitize(String message, String fallback) {
        return sanitize(message, fallback, DEFAULT_MAX_LENGTH);
    }

    public static String sanitize(String message, String fallback, int maxLength) {
        if (message == null || message.isBlank()) {
            return fallback;
        }
        String sanitized = CONTROL_WHITESPACE.matcher(message).replaceAll(" ").strip();
        sanitized = API_KEY_TOKEN.matcher(sanitized).replaceAll("[REDACTED]");
        sanitized = BEARER_TOKEN.matcher(sanitized).replaceAll("Bearer [REDACTED]");
        sanitized = BASIC_AUTH.matcher(sanitized).replaceAll("Basic [REDACTED]");
        sanitized = URL_CREDENTIALS.matcher(sanitized).replaceAll("$1[REDACTED]@");
        sanitized = redactKeyValueSecrets(sanitized);
        sanitized = JDBC_URL.matcher(sanitized).replaceAll("jdbc:[REDACTED]");
        sanitized = WINDOWS_PATH.matcher(sanitized).replaceAll("[PATH]");
        sanitized = UNIX_INTERNAL_PATH.matcher(sanitized).replaceAll("[PATH]");
        if (sanitized.isBlank()) {
            return fallback;
        }
        int effectiveMax = Math.max(1, maxLength);
        return sanitized.length() > effectiveMax ? sanitized.substring(0, effectiveMax) : sanitized;
    }

    private static String redactKeyValueSecrets(String input) {
        Matcher matcher = KEY_VALUE_SECRET.matcher(input);
        if (!matcher.find()) {
            return input;
        }
        StringBuilder sb = new StringBuilder(input.length());
        do {
            String prefix = matcher.group(1) + matcher.group(2) + matcher.group(3) + matcher.group(4);
            String replacement;
            if (matcher.group(5) != null) {
                replacement = prefix + "\"[REDACTED]\"";
            } else if (matcher.group(6) != null) {
                replacement = prefix + "'[REDACTED]'";
            } else {
                String openQuote = matcher.group(7) != null ? matcher.group(7) : "";
                replacement = prefix + openQuote + "[REDACTED]";
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        } while (matcher.find());
        matcher.appendTail(sb);
        return sb.toString();
    }

    public static String safeExceptionMessage(Throwable ex, String fallback) {
        if (ex == null) {
            return fallback;
        }
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return fallback != null && !fallback.isBlank() ? fallback : ex.getClass().getSimpleName();
        }
        return sanitize(message, fallback);
    }
}
