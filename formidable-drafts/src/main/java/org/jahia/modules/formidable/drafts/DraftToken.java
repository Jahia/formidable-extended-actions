package org.jahia.modules.formidable.drafts;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

/**
 * The secrets and keys of the drafts. A guest's resume token is 256 random bits, handed to the browser once and never
 * stored: the repository keeps only {@link #key its SHA-256}, so a read of the repository cannot resume a draft. A
 * signed-in visitor's draft has no secret: its key is the SHA-256 of the user and the form, so there is one draft per
 * user per form. The two key spaces cannot meet: a user key hashes a string that is not a token (it holds a colon).
 *
 * <p>Stateless apart from the shared {@link SecureRandom}, which is thread-safe.</p>
 */
public final class DraftToken {

    /** Random bytes of a token: 256 bits. */
    static final int BYTES = 32;
    /** Length of a token: 32 bytes, base64url without padding. */
    static final int LENGTH = 43;

    private static final Pattern WELL_FORMED = Pattern.compile("[A-Za-z0-9_-]{" + LENGTH + "}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private DraftToken() {
    }

    /** @return a new token, URL-safe: 43 characters of 256 random bits */
    public static String generate() {
        byte[] bytes = new byte[BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * @param token a candidate token, may be {@code null}
     * @return whether it has the shape of a token: anything else is refused without a lookup
     */
    public static boolean isWellFormed(String token) {
        return token != null && WELL_FORMED.matcher(token).matches();
    }

    /**
     * @param token a well-formed token
     * @return the key of the guest draft it opens: its SHA-256, in lower-case hex
     */
    public static String key(String token) {
        return sha256Hex(token);
    }

    /**
     * @param userKey the signed-in user's Jahia user key
     * @param formId  the form's identifier
     * @return the key of that user's draft of that form: one per user and form
     */
    public static String userKey(String userKey, String formId) {
        return sha256Hex("user:" + userKey + ":" + formId);
    }

    /**
     * @param value any text
     * @return its SHA-256 in lower-case hex (64 characters)
     */
    public static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is required of every Java platform
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
