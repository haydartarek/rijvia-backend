package com.readyroad.readyroadbackend.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Number agreement inside a translated message, for example
 * {@code "منذ {n:one=يوم;two=يومين;few=# أيام;many=# يومًا;other=# يوم}"}.
 *
 * <p>The form is chosen with the language's CLDR plural category and {@code #} stands for the
 * number. This is the same syntax and the same rules as {@code web_app/src/lib/plural-message.ts},
 * which the website uses for the in-app copy; keep the two in step. Text without the syntax is
 * returned unchanged.
 */
final class MessagePlurals {

    private static final Pattern EXPRESSION = Pattern.compile("\\{(\\w+):([^{}]*)}");

    private MessagePlurals() {
    }

    static String apply(String text, JsonNode params, String language) {
        if (text == null || params == null || !text.contains(":")) {
            return text;
        }
        Matcher matcher = EXPRESSION.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String replacement = matcher.group();
            JsonNode value = params.path(matcher.group(1));
            if (value.isNumber() || (value.isTextual() && value.asText().matches("\\d+"))) {
                long count = value.asLong();
                Map<String, String> forms = parseForms(matcher.group(2));
                String form = forms.getOrDefault(category(language, count), forms.get("other"));
                if (form != null) {
                    replacement = form.replace("#", Long.toString(count));
                }
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    static String category(String language, long count) {
        long n = Math.abs(count);
        return switch (language) {
            case "ar" -> {
                long rest = n % 100;
                if (n == 0) yield "zero";
                if (n == 1) yield "one";
                if (n == 2) yield "two";
                if (rest >= 3 && rest <= 10) yield "few";
                if (rest >= 11) yield "many";
                yield "other";
            }
            case "fr" -> n == 0 || n == 1 ? "one" : "other";
            default -> n == 1 ? "one" : "other";
        };
    }

    private static Map<String, String> parseForms(String body) {
        Map<String, String> forms = new HashMap<>();
        for (String part : body.split(";")) {
            int separator = part.indexOf('=');
            if (separator > 0) {
                forms.put(part.substring(0, separator).trim(), part.substring(separator + 1));
            }
        }
        return forms;
    }
}
