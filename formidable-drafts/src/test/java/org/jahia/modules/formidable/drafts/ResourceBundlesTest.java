package org.jahia.modules.formidable.drafts;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResourceBundlesTest {

    private static Properties load(String name) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = ResourceBundlesTest.class.getResourceAsStream("/resources/" + name + ".properties")) {
            properties.load(in);
        }
        return properties;
    }

    private static Set<String> keys(Properties properties) {
        return new TreeSet<>(properties.stringPropertyNames());
    }

    @Test
    void englishFrenchAndPortugueseHoldTheSameKeys() throws IOException {
        Set<String> english = keys(load("formidable-drafts"));
        assertEquals(english, keys(load("formidable-drafts_fr")));
        assertEquals(english, keys(load("formidable-drafts_pt")));
    }

    @Test
    void everyBundleFileIsAscii() throws IOException {
        for (String name : new String[]{"formidable-drafts", "formidable-drafts_fr", "formidable-drafts_pt"}) {
            try (InputStream in = ResourceBundlesTest.class.getResourceAsStream("/resources/" + name + ".properties")) {
                for (byte b : in.readAllBytes()) {
                    assertTrue(b >= 0, name + " holds a non-ASCII byte: use a \\uXXXX escape");
                }
            }
        }
    }

    @Test
    void everyKeyOfTheMixinHasItsTooltip() throws IOException {
        Properties english = load("formidable-drafts");
        for (String key : keys(english)) {
            if (key.startsWith("fmdbdr") && !key.startsWith("fmdbdr.") && !key.endsWith(".ui.tooltip")) {
                assertTrue(english.containsKey(key + ".ui.tooltip"), key + " has no tooltip");
            }
        }
    }

    @Test
    void theScriptTextsAndTheMailExistInEveryLanguage() {
        for (Locale locale : new Locale[]{Locale.ENGLISH, Locale.FRENCH, Locale.forLanguageTag("pt")}) {
            for (String key : Texts.SCRIPT_KEYS) {
                assertFalse(Texts.of(locale, key).isEmpty(), key + " in " + locale);
            }
            assertTrue(Texts.of(locale, "mail.body").contains("{link}"));
            assertFalse(Texts.of(locale, "mail.subject").isEmpty());
        }
    }

    @Test
    void anUnknownLanguageGetsEnglishNotTheDefaultLocale() {
        assertEquals(Texts.of(Locale.ENGLISH, "save"), Texts.of(Locale.GERMAN, "save"));
        assertNotEquals(Texts.of(Locale.ENGLISH, "save"), Texts.of(Locale.FRENCH, "save"));
    }

    @Test
    void fillsPlaceholders() {
        assertEquals("a 30 b", Texts.fill("a {days} b", java.util.Map.of("days", "30")));
        assertEquals("{x}", Texts.fill("{x}", java.util.Map.of("days", "30")));
    }
}
