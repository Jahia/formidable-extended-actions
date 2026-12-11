package org.jahia.modules.formidable.offline;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The resource bundles are ASCII (every other character a {@code \\uXXXX} escape: the parent pom reads them as
 * ISO-8859-1), the three languages hold the same keys, every property of the CND has its label and tooltip, and every text
 * the page script needs exists in every language.
 */
class ResourceBundlesTest {

    private static final Path DIR = Path.of("src/main/resources/resources");
    private static final Path CND = Path.of("src/main/resources/META-INF/definitions.cnd");

    @Test
    void resourceBundlesAreAscii() throws IOException {
        List<Path> bundles;
        try (Stream<Path> files = Files.list(DIR)) {
            bundles = files.filter(p -> p.toString().endsWith(".properties")).toList();
        }
        assertEquals(3, bundles.size(), "EN, FR and PT");
        for (Path bundle : bundles) {
            List<String> lines = Files.readAllLines(bundle, StandardCharsets.ISO_8859_1);
            for (int i = 0; i < lines.size(); i++) {
                if (!lines.get(i).chars().allMatch(c -> c < 128)) {
                    fail(bundle.getFileName() + ":" + (i + 1) + " is not ASCII: write \\uXXXX escapes");
                }
            }
        }
    }

    @Test
    void everyLanguageHoldsTheSameKeys() throws IOException {
        Set<Object> english = load("formidable-offline.properties").keySet();
        assertEquals(english, load("formidable-offline_fr.properties").keySet());
        assertEquals(english, load("formidable-offline_pt.properties").keySet());
    }

    @Test
    void theMixinAndEveryPropertyOfTheCndHaveALabelAndATooltipInEveryLanguage() throws IOException {
        String cnd = Files.readString(CND);
        Matcher mixin = Pattern.compile("\\[(\\w+):(\\w+)\\] mixin").matcher(cnd);
        assertTrue(mixin.find());
        String prefix = mixin.group(1) + "_" + mixin.group(2);
        Set<String> keys = new TreeSet<>();
        keys.add(prefix);
        Matcher property = Pattern.compile("^ - (\\w+) ", Pattern.MULTILINE).matcher(cnd);
        int found = 0;
        while (property.find()) {
            keys.add(prefix + "." + property.group(1));
            found++;
        }
        assertTrue(found >= 2, "the mixin's properties were not found");
        for (String name : List.of("formidable-offline.properties", "formidable-offline_fr.properties", "formidable-offline_pt.properties")) {
            Properties bundle = load(name);
            for (String key : keys) {
                assertTrue(bundle.containsKey(key), name + " lacks " + key);
                assertTrue(bundle.containsKey(key + ".ui.tooltip"), name + " lacks " + key + ".ui.tooltip");
            }
        }
    }

    @Test
    void theScriptTextsAndTheAuthoringNoteExistInEveryLanguage() {
        for (Locale locale : new Locale[]{Locale.ENGLISH, Locale.FRENCH, Locale.forLanguageTag("pt")}) {
            for (String key : Texts.SCRIPT_KEYS) {
                assertFalse(Texts.of(locale, key).isEmpty(), key + " in " + locale);
            }
            assertFalse(Texts.of(locale, "authoringCaptcha").isEmpty(), "authoringCaptcha in " + locale);
        }
    }

    @Test
    void everyPlaceholderTheScriptFillsIsInTheTextOfEveryLanguage() {
        for (Locale locale : new Locale[]{Locale.ENGLISH, Locale.FRENCH, Locale.forLanguageTag("pt")}) {
            assertTrue(Texts.of(locale, "waitingMany").contains("{count}"), locale.toString());
            assertTrue(Texts.of(locale, "saved").contains("{date}"), locale.toString());
            assertTrue(Texts.of(locale, "retention").contains("{days}"), locale.toString());
            assertTrue(Texts.of(locale, "tooLarge").contains("{mb}"), locale.toString());
            assertTrue(Texts.of(locale, "queueFull").contains("{max}"), locale.toString());
            assertTrue(Texts.of(locale, "signOutConfirm").contains("{count}"), locale.toString());
            assertTrue(Texts.of(locale, "restored").contains("{date}"), locale.toString());
        }
    }

    @Test
    void anUnknownLanguageGetsEnglishNotTheDefaultLocale() {
        assertEquals(Texts.of(Locale.ENGLISH, "send"), Texts.of(Locale.GERMAN, "send"));
        assertNotEquals(Texts.of(Locale.ENGLISH, "send"), Texts.of(Locale.FRENCH, "send"));
    }

    private static Properties load(String name) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(DIR.resolve(name))) {
            properties.load(in);
        }
        return properties;
    }
}
