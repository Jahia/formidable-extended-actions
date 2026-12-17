package org.jahia.modules.formidable.drafts;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DraftTokenTest {

    @Test
    void aTokenCarries256BitsAsUrlSafeText() {
        String token = DraftToken.generate();
        assertEquals(DraftToken.LENGTH, token.length());
        assertTrue(DraftToken.isWellFormed(token));
        assertTrue(token.matches("[A-Za-z0-9_-]+"));
    }

    @Test
    void tokensDoNotRepeat() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            assertTrue(seen.add(DraftToken.generate()));
        }
    }

    @Test
    void refusesWhatIsNotAToken() {
        assertFalse(DraftToken.isWellFormed(null));
        assertFalse(DraftToken.isWellFormed(""));
        assertFalse(DraftToken.isWellFormed("short"));
        assertFalse(DraftToken.isWellFormed("a".repeat(44)));
        assertFalse(DraftToken.isWellFormed("a".repeat(42) + "/"));
        assertFalse(DraftToken.isWellFormed("a".repeat(42) + "\n"));
    }

    @Test
    void theKeyIsTheSha256OfTheTokenAndNeverTheToken() {
        String token = "A".repeat(43);
        String key = DraftToken.key(token);
        assertEquals(64, key.length());
        assertTrue(key.matches("[0-9a-f]{64}"));
        assertNotEquals(token, key);
        assertEquals(key, DraftToken.key(token));
    }

    @Test
    void knownSha256Vector() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", DraftToken.sha256Hex("abc"));
    }

    @Test
    void oneKeyPerUserAndForm() {
        String form = "6f1c9a4e-0000-4000-8000-000000000001";
        assertEquals(DraftToken.userKey("/users/a", form), DraftToken.userKey("/users/a", form));
        assertNotEquals(DraftToken.userKey("/users/a", form), DraftToken.userKey("/users/b", form));
        assertNotEquals(DraftToken.userKey("/users/a", form), DraftToken.userKey("/users/a", "6f1c9a4e-0000-4000-8000-000000000002"));
    }

    @Test
    void aUserKeyCannotBeAGuestKey() {
        // a token has no colon, a user key hashes "user:..:..": the inputs never coincide
        assertNotEquals(DraftToken.key("A".repeat(43)), DraftToken.userKey("A".repeat(10), "A".repeat(10)));
        assertFalse(DraftToken.isWellFormed("user:/users/a:form"));
    }
}
