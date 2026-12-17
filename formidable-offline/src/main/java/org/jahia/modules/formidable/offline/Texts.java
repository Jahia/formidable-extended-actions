package org.jahia.modules.formidable.offline;

import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

/**
 * The module's visitor-facing texts, read from the same resource bundle Jahia reads the editor labels from
 * ({@code resources/formidable-offline*.properties}), in the page's language. A language with no file of its own gets
 * the English base, never the JVM's default language.
 *
 * <p>Stateless; thread-safe.</p>
 */
public final class Texts {

    static final String BUNDLE = "resources.formidable-offline";
    /** The keys the page script needs, sent in the settings block. */
    static final String[] SCRIPT_KEYS = {"ready", "offline", "unsupported", "signInNeeded", "notReady", "waitingOne", "waitingMany",
            "saved", "stateWaiting", "stateRefused", "stateSignIn", "stateInForm", "send", "discard", "confirmDiscard", "clearAll",
            "confirmClear", "cleared", "queued", "sentOk", "signInToSend", "signIn", "refused", "unreachable", "tooLarge",
            "queueFull", "storageFailed", "filesNotKept", "sensitiveNote", "retention", "restored", "signOutConfirm", "loadedInForm", "loadedReview", "loadedReviewSteps", "wrongOwner", "ownerUnknown", "unreachableTab",
            "statePartial", "confirmPartial", "partial", "lockedElsewhere"};

    private static final ResourceBundle.Control NO_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private Texts() {
    }

    /**
     * @param locale the language, may be {@code null} for English
     * @param key    the key after {@code fmdboff.}
     * @return the text, or an empty string when the bundle lacks the key
     */
    public static String of(Locale locale, String key) {
        try {
            return ResourceBundle.getBundle(BUNDLE, locale == null ? Locale.ENGLISH : locale,
                    Texts.class.getClassLoader(), NO_FALLBACK).getString("fmdboff." + key);
        } catch (MissingResourceException e) {
            return "";
        }
    }
}
