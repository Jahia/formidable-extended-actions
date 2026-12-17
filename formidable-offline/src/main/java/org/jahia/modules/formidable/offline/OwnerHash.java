package org.jahia.modules.formidable.offline;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Who the data kept in a browser belongs to. The page script keys every cached page, working copy and waiting answer on
 * this value, so on a shared browser one signed-in user never reads another's. The hash is salted with a fixed label
 * only: it names a user to the same user and to nobody else on the device, it is not a secret (and it is a different
 * value from the one other modules compute for the same user).
 *
 * <p>Pure; thread-safe.</p>
 */
public final class OwnerHash {

    /** What a guest's owner reads: no data is kept for a guest. */
    public static final String GUEST = "guest";

    private static final String LABEL = "owner:offline:";

    private OwnerHash() {
    }

    /**
     * @param userKey the signed-in user's Jahia user key
     * @return the owner of that user's data: the SHA-256 of the label and the user key, lower-case hex, 64 characters
     */
    public static String of(String userKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest((LABEL + userKey).getBytes(StandardCharsets.UTF_8));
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
