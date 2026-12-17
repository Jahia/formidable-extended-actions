package org.jahia.modules.formidable.drafts;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * What a draft may hold. The server keeps only answers to fields the form declares and may save: a name outside the
 * allowed set (a field of another form, a password, a sensitive or a file field, anything invented) refuses the whole
 * save, so a forged request stores nothing. Each answer is a string or an array of strings (a checkbox group, a
 * multiple list); empty answers are dropped; the number of answers, the length of one and the size of the whole are
 * capped by the settings.
 *
 * <p>Pure: no I/O, no state; thread-safe.</p>
 */
public final class DraftFilter {

    /** The most values a multiple answer may hold. */
    static final int MAX_CHOICES = 200;

    private DraftFilter() {
    }

    /**
     * The verdict on a save: the cleaned answers, or why the save is refused.
     *
     * @param values  the answers to keep, as JSON; {@code null} when refused
     * @param status  0 when accepted, else the HTTP status to answer (400 or 413)
     * @param reason  a short reason for the logs, never sent back with a name in it
     */
    public record Verdict(JSONObject values, int status, String reason) {

        static Verdict accepted(JSONObject values) {
            return new Verdict(values, 0, "");
        }

        static Verdict refused(int status, String reason) {
            return new Verdict(null, status, reason);
        }

        /** @return whether the answers may be stored */
        public boolean isAccepted() {
            return status == 0;
        }
    }

    /**
     * @param submitted the {@code values} object of the request, may be {@code null}
     * @param allowed   the names of the fields a draft of the form may hold
     * @param settings  the size caps
     * @return the cleaned answers, or a refusal: 400 for a malformed or foreign answer, 413 for a draft over a cap
     */
    public static Verdict apply(Object submitted, Set<String> allowed, DraftSettings settings) {
        if (!(submitted instanceof JSONObject values)) {
            return Verdict.refused(400, "values is not an object");
        }
        if (values.length() > settings.maxFields()) {
            return Verdict.refused(413, "more answers than maxFields");
        }
        JSONObject kept = new JSONObject();
        for (String name : values.keySet()) {
            if (!allowed.contains(name)) {
                return Verdict.refused(400, "an answer names a field the draft may not hold");
            }
            Cleaned cleaned = clean(values.get(name), settings.maxValueLength());
            if (cleaned.refusal() != null) {
                return cleaned.refusal();
            }
            if (!isEmpty(cleaned.value())) {
                kept.put(name, cleaned.value());
            }
        }
        if (kept.toString().getBytes(StandardCharsets.UTF_8).length > settings.maxDraftBytes()) {
            return Verdict.refused(413, "the draft exceeds maxDraftBytes");
        }
        return Verdict.accepted(kept);
    }

    /** The cleaned answer, or the refusal that goes with what was wrong. */
    private record Cleaned(Object value, Verdict refusal) {
    }

    private static final Verdict NOT_TEXT = Verdict.refused(400, "an answer is not a string or a list of strings");
    private static final Verdict TOO_LONG = Verdict.refused(413, "an answer is longer than maxValueLength or has too many choices");

    /** A string within the cap, or an array of such strings. */
    private static Cleaned clean(Object answer, int maxValueLength) {
        if (answer instanceof String text) {
            return text.length() <= maxValueLength ? new Cleaned(text, null) : new Cleaned(null, TOO_LONG);
        }
        if (!(answer instanceof JSONArray array)) {
            return new Cleaned(null, NOT_TEXT);
        }
        if (array.length() > MAX_CHOICES) {
            return new Cleaned(null, TOO_LONG);
        }
        JSONArray out = new JSONArray();
        for (int i = 0; i < array.length(); i++) {
            if (!(array.get(i) instanceof String text)) {
                return new Cleaned(null, NOT_TEXT);
            }
            if (text.length() > maxValueLength) {
                return new Cleaned(null, TOO_LONG);
            }
            if (!text.isEmpty()) {
                out.put(text);
            }
        }
        return new Cleaned(out, null);
    }

    private static boolean isEmpty(Object cleaned) {
        return cleaned instanceof String text ? text.isEmpty() : ((JSONArray) cleaned).isEmpty();
    }
}
