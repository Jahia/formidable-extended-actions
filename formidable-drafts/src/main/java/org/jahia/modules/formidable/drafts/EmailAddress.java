package org.jahia.modules.formidable.drafts;

import java.util.Locale;
import java.util.Optional;

/**
 * A deliberately narrow reading of an e-mail address typed by a visitor, for one purpose: sending them their resume
 * link. It accepts the everyday shape {@code local@domain.tld} and nothing that could change the message: no
 * whitespace or control character (so no header injection), no quotes, angle brackets, commas or semicolons (so no
 * second recipient, no display name), no IP-literal domain. A rare but legal address it refuses costs the visitor one
 * retry with the link copied instead. Read character by character (no regular expression), so no input can overflow
 * the stack.
 *
 * <p>Pure; thread-safe.</p>
 */
public final class EmailAddress {

    /** RFC 5321's limit on a whole address. */
    static final int MAX_LENGTH = 254;
    private static final int MAX_LOCAL = 64;
    private static final int MAX_LABEL = 63;
    private static final int MIN_TLD = 2;
    private static final int MAX_TLD = 24;
    private static final String LOCAL_SPECIALS = ".!#$%&'*+/=?^_`{|}~-";

    private EmailAddress() {
    }

    /**
     * @param raw what the visitor typed, may be {@code null}
     * @return the trimmed address, when it has the accepted shape
     */
    public static Optional<String> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String address = raw.trim();
        int at = address.indexOf('@');
        if (address.length() > MAX_LENGTH || at < 1 || at != address.lastIndexOf('@')
                || !validLocal(address.substring(0, at)) || !validDomain(address.substring(at + 1))) {
            return Optional.empty();
        }
        return Optional.of(address);
    }

    private static boolean validLocal(String local) {
        if (local.length() > MAX_LOCAL || local.charAt(0) == '.' || local.charAt(local.length() - 1) == '.'
                || local.contains("..")) {
            return false;
        }
        for (int i = 0; i < local.length(); i++) {
            char c = local.charAt(i);
            if (!isAsciiAlnum(c) && LOCAL_SPECIALS.indexOf(c) < 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean validDomain(String domain) {
        String[] labels = domain.split("\\.", -1);
        if (labels.length < 2) {
            return false;
        }
        for (int i = 0; i < labels.length; i++) {
            if (!validLabel(labels[i], i == labels.length - 1)) {
                return false;
            }
        }
        return true;
    }

    private static boolean validLabel(String label, boolean topLevel) {
        if (label.isEmpty() || label.length() > MAX_LABEL) {
            return false;
        }
        if (topLevel) {
            if (label.length() < MIN_TLD || label.length() > MAX_TLD) {
                return false;
            }
            return label.chars().allMatch(c -> isAsciiAlnum((char) c) && !(c >= '0' && c <= '9'));
        }
        if (label.charAt(0) == '-' || label.charAt(label.length() - 1) == '-') {
            return false;
        }
        return label.chars().allMatch(c -> isAsciiAlnum((char) c) || c == '-');
    }

    private static boolean isAsciiAlnum(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    /**
     * @param address an accepted address
     * @return its lower-case form, the one the per-recipient limit counts on
     */
    public static String normalized(String address) {
        return address.toLowerCase(Locale.ROOT);
    }
}
