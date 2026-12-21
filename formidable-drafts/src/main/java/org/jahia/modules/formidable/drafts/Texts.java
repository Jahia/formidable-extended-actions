package org.jahia.modules.formidable.drafts;

import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

/**
 * The module's visitor-facing texts, read from the same resource bundle Jahia reads the editor labels from
 * ({@code resources/formidable-drafts*.properties}), in the page's language: the messages the script shows and the
 * resume-link e-mail. A language with no file of its own gets the English base, never the JVM's default language.
 *
 * <p>Stateless; thread-safe.</p>
 */
public final class Texts {

    static final String BUNDLE = "resources.formidable-drafts";
    /** The keys the page script needs, sent in the settings block. */
    static final String[] SCRIPT_KEYS = {"save", "saving", "savedUser", "savedGuestTitle", "savedGuestText", "linkLabel", "copy",
            "copied", "copyFailed", "emailLabel", "emailSend", "emailSent", "emailInvalid", "emailLimit", "emailUnavailable",
            "error", "tooLarge", "restoredBrowser", "restoredServer", "startAgain", "startedAgain", "fileNotKept", "filesRestored"};

    private static final ResourceBundle.Control NO_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private Texts() {
    }

    /**
     * @param locale the language, may be {@code null} for English
     * @param key    the key after {@code fmdbdr.}
     * @return the text, or an empty string when the bundle lacks the key
     */
    public static String of(Locale locale, String key) {
        try {
            return ResourceBundle.getBundle(BUNDLE, locale == null ? Locale.ENGLISH : locale,
                    Texts.class.getClassLoader(), NO_FALLBACK).getString("fmdbdr." + key);
        } catch (MissingResourceException e) {
            return "";
        }
    }

    /**
     * @param template a text with {@code {name}} placeholders
     * @param values   the replacements
     * @return the text with each placeholder replaced; an unknown placeholder is left as it is
     */
    public static String fill(String template, Map<String, String> values) {
        String text = template;
        for (Map.Entry<String, String> value : values.entrySet()) {
            text = text.replace("{" + value.getKey() + "}", value.getValue());
        }
        return text;
    }
}
