package org.jahia.modules.formidable.drafts;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailAddressTest {

    @Test
    void acceptsEverydayAddressesTrimmed() {
        assertEquals(Optional.of("ada.lovelace@example.co.uk"), EmailAddress.parse("  ada.lovelace@example.co.uk "));
        assertEquals(Optional.of("a+tag@example.org"), EmailAddress.parse("a+tag@example.org"));
    }

    @Test
    void refusesAnythingThatCouldChangeTheMessage() {
        for (String bad : new String[]{null, "", "plain", "a@b", "a@@b.com", "a b@c.com", "a@c.com\nBcc: x@y.com", 
                "\"a\"@c.com", "<a@c.com>", "a@c.com,b@c.com", "a@c.com;b@c.com", "a@[127.0.0.1]", "a..b@c.com", ".a@c.com",
                "a.@c.com", "a@-c.com", "a" + "b".repeat(300) + "@c.com", "x".repeat(65) + "@c.com"}) {
            assertTrue(EmailAddress.parse(bad).isEmpty(), "accepted: " + bad);
        }
    }

    @Test
    void normalisesForTheRecipientLimit() {
        assertEquals("ada@example.org", EmailAddress.normalized("Ada@Example.ORG"));
    }

    @Test
    void aVeryLongInputIsRefusedWithoutWalkingIt() {
        assertTrue(EmailAddress.parse("a@" + "b.".repeat(200000) + "com").isEmpty());
        assertTrue(EmailAddress.parse("a@" + "-".repeat(100000)).isEmpty());
    }

    @Test
    void readsTheDomainLabelByLabel() {
        assertEquals(Optional.of("a@x-y.example.org"), EmailAddress.parse("a@x-y.example.org"));
        assertTrue(EmailAddress.parse("a@example.c").isEmpty());
        assertTrue(EmailAddress.parse("a@example.123").isEmpty());
        assertTrue(EmailAddress.parse("a@.example.com").isEmpty());
        assertTrue(EmailAddress.parse("a@example..com").isEmpty());
        assertTrue(EmailAddress.parse("a@exa_mple.com").isEmpty());
        assertTrue(EmailAddress.parse("a@" + "x".repeat(64) + ".com").isEmpty());
    }
}
