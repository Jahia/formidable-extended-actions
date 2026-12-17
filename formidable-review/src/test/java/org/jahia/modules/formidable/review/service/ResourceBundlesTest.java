package org.jahia.modules.formidable.review.service;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The resource bundles are ASCII (every other character a {@code \\uXXXX} escape: the parent pom reads them as
 * ISO-8859-1), the three languages hold the same keys, and every type and property of the CND has its label and
 * tooltip (and every value of a choice list its label).
 */
class ResourceBundlesTest {

    private static final Path DIR = Path.of("src/main/resources/resources");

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
        Set<Object> english = load("formidable-review.properties").keySet();
        assertEquals(english, load("formidable-review_fr.properties").keySet());
        assertEquals(english, load("formidable-review_pt.properties").keySet());
    }

    @Test
    void frenchAndPortugueseAreTranslatedNotCopied() throws IOException {
        Properties english = load("formidable-review.properties");
        for (String name : List.of("formidable-review_fr.properties", "formidable-review_pt.properties")) {
            Properties other = load(name);
            for (String key : List.of("fmdbrvmix_review.reviewStatus.approved", "fmdbrvmix_review.ui.tooltip", "fmdbrv_approvalActionList")) {
                assertNotEquals(english.getProperty(key), other.getProperty(key), key + " in " + name);
            }
        }
    }

    @Test
    void everyTypeAndPropertyOfTheCndHasALabelAndATooltip() throws IOException {
        Set<Object> keys = load("formidable-review.properties").keySet();
        List<String> expected = new ArrayList<>();
        String current = null;
        String cnd;
        try (InputStream in = ResourceBundlesTest.class.getResourceAsStream("/META-INF/definitions.cnd")) {
            cnd = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Pattern type = Pattern.compile("^\\[(\\w+):(\\w+)]");
        Pattern property = Pattern.compile("^\\s*[-+]\\s*(?:\\w+:)?(\\w+|\\*)\\s*\\(");
        Pattern choices = Pattern.compile("<\\s*((?:'[^']*'\\s*,?\\s*)+)");
        for (String line : cnd.split("\n")) {
            Matcher t = type.matcher(line);
            if (t.find()) {
                current = t.group(1) + "_" + t.group(2);
                expected.add(current);
                continue;
            }
            Matcher p = property.matcher(line);
            if (current != null && p.find() && !p.group(1).equals("*") && !line.contains("jcr:title")) {
                String key = current + "." + p.group(1);
                expected.add(key);
                Matcher c = choices.matcher(line);
                if (c.find() && line.contains("choicelist[resourceBundle]")) {
                    for (String value : c.group(1).split(",")) {
                        String clean = value.trim().replace("'", "");
                        assertTrue(keys.contains(key + "." + clean), key + "." + clean + " (choice list value)");
                    }
                }
            }
        }
        assertTrue(expected.size() > 15, "the CND was read");
        for (String key : expected) {
            assertTrue(keys.contains(key), key);
            assertTrue(keys.contains(key + ".ui.tooltip"), key + ".ui.tooltip");
        }
    }

    @Test
    void theApprovalListTitleDefaultIsLabelled() throws IOException {
        assertTrue(load("formidable-review.properties").containsKey("fmdbrv_approvalActionList"));
    }

    private static Properties load(String name) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(DIR.resolve(name))) {
            properties.load(in);
        }
        return properties;
    }
}
