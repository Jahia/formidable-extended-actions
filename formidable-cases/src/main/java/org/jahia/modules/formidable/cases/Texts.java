package org.jahia.modules.formidable.cases;

import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

/**
 * The module's visitor-facing texts, read from the same resource bundle Jahia reads the editor labels from
 * ({@code resources/formidable-cases*.properties}), in the language asked for: a language with no file of its own gets
 * the English base, never the JVM's default language. Stateless; thread-safe.
 */
public final class Texts {

    static final String BUNDLE = "resources.formidable-cases";

    private static final ResourceBundle.Control NO_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private Texts() {
    }

    /**
     * @param locale the language, may be {@code null} for English
     * @param key    the key after {@code fmdbcs.}
     * @return the text, or an empty string when the bundle lacks the key
     */
    public static String of(Locale locale, String key) {
        try {
            return ResourceBundle.getBundle(BUNDLE, locale == null ? Locale.ENGLISH : locale,
                    Texts.class.getClassLoader(), NO_FALLBACK).getString("fmdbcs." + key);
        } catch (MissingResourceException e) {
            return "";
        }
    }

    /**
     * @param template a text with {@code {name}} placeholders
     * @param values   the replacements
     * @return the text with each placeholder replaced
     */
    public static String fill(String template, Map<String, String> values) {
        String text = template;
        for (Map.Entry<String, String> value : values.entrySet()) {
            text = text.replace("{" + value.getKey() + "}", value.getValue());
        }
        return text;
    }

    /**
     * @param text a text that reaches a mail header or a one-line message
     * @return the text with every control character, line breaks included, turned into a space
     */
    public static String oneLine(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            out.append(c < 0x20 || c == 0x7F ? ' ' : c);
        }
        return out.toString().trim();
    }
}
