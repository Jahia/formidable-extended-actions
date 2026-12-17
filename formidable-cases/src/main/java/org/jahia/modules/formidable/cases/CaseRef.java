package org.jahia.modules.formidable.cases;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The reference of a case: {@code PREFIX-YEAR-SEQUENCE}, for example {@code SR-2026-000012}. It is the node name of the
 * case and the only thing a browser sends to name one, so it is read with a strict pattern and never taken as a path.
 * Pure; thread-safe.
 */
public final class CaseRef {

    private static final Pattern REF = Pattern.compile("([A-Z]{1,8})-(\\d{4})-(\\d{6,9})");
    private static final Pattern PREFIX = Pattern.compile("[A-Z]{1,8}");

    private CaseRef() {
    }

    /**
     * @param raw what a request carried
     * @return the reference when the text, trimmed, is exactly one; empty otherwise
     */
    public static Optional<String> parse(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String text = raw.trim();
        return REF.matcher(text).matches() ? Optional.of(text) : Optional.empty();
    }

    /**
     * @param prefix a reference prefix as configured
     * @return whether it is one to eight capital letters
     */
    public static boolean validPrefix(String prefix) {
        return prefix != null && PREFIX.matcher(prefix).matches();
    }

    /**
     * @param prefix   a valid prefix
     * @param year     the year, four digits
     * @param sequence the number in that year, from 1
     * @return the reference, the sequence padded to six digits
     */
    public static String format(String prefix, int year, long sequence) {
        if (!validPrefix(prefix) || year < 1000 || year > 9999 || sequence < 1) {
            throw new IllegalArgumentException("not a case reference");
        }
        return prefix + "-" + year + "-" + String.format("%06d", sequence);
    }

    /**
     * @param ref a valid reference ({@link #parse})
     * @return its year, which names the folder it is in
     */
    public static String yearOf(String ref) {
        Matcher matcher = REF.matcher(ref);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("not a case reference");
        }
        return matcher.group(2);
    }
}
