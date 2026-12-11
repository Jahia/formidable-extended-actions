package org.jahia.modules.formidable.offline;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnerHashTest {

    @Test
    void isTheSameForTheSameUserAndDiffersBetweenUsers() {
        assertEquals(OwnerHash.of("/users/alice"), OwnerHash.of("/users/alice"));
        assertNotEquals(OwnerHash.of("/users/alice"), OwnerHash.of("/users/bob"));
    }

    @Test
    void isSixtyFourLowerCaseHexCharactersTheWorkerAccepts() {
        String owner = OwnerHash.of("/users/alice");
        assertTrue(owner.matches("[a-f0-9]{64}"), owner);
    }

    @Test
    void neverContainsTheUserKeyAndNeverEqualsTheGuestOwner() {
        assertFalse(OwnerHash.of("/users/alice").contains("alice"));
        assertNotEquals(OwnerHash.GUEST, OwnerHash.of(OwnerHash.GUEST));
    }

    @Test
    void differsFromAPlainHashOfTheUserKeyThatOtherModulesCompute() {
        // a salt of its own: the value names the user to this module only
        assertNotEquals("2c26b46b68ffc68ff99b453c1d30413413422d706483bfa0f98a5e886266e7ae", OwnerHash.of("foo"));
    }
}
