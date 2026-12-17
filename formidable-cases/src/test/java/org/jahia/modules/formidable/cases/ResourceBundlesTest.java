package org.jahia.modules.formidable.cases;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The resource bundles are ASCII (every other character a {@code \\uXXXX} escape: the parent pom reads them as
 * ISO-8859-1), the three languages hold the same keys, and every type and property of the CND has its label and tooltip.
 */
class ResourceBundlesTest {

    private static final Path DIR = Path.of("src/main/resources/resources");
    private static final Path CND = Path.of("src/main/resources/META-INF/definitions.cnd");
    private static final List<String> FILES = List.of("formidable-cases.properties", "formidable-cases_fr.properties",
            "formidable-cases_pt.properties");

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
        Set<Object> english = load(FILES.get(0)).keySet();
        assertEquals(english, load(FILES.get(1)).keySet());
        assertEquals(english, load(FILES.get(2)).keySet());
    }

    @Test
    void everyTypeAndPropertyOfTheCndHasALabelAndATooltip() throws IOException {
        List<String> declared = declaredKeys();
        assertTrue(declared.size() > 30, "the CND was read: " + declared.size());
        for (String file : FILES) {
            Set<Object> keys = load(file).keySet();
            for (String key : declared) {
                assertTrue(keys.contains(key), file + " lacks " + key);
                assertTrue(keys.contains(key + ".ui.tooltip"), file + " lacks " + key + ".ui.tooltip");
            }
        }
    }

    @Test
    void everyTextTheCodeAsksForExists() throws IOException {
        Set<Object> keys = load(FILES.get(0)).keySet();
        for (CaseStatus status : CaseStatus.values()) {
            assertTrue(keys.contains("fmdbcs.status." + status.code()), status.code());
            assertTrue(keys.contains("fmdbcs.mail." + status.code() + ".subject"), status.code());
            assertTrue(keys.contains("fmdbcs.mail." + status.code() + ".body"), status.code());
        }
        for (String key : List.of("submitted", "stepRecorded", "decisionRecorded", "decision.approve", "decision.reject",
                "mail.link", "summary.heading", "summary.authoring", "summary.warn.noAction", "summary.warn.notFirst", "summary.warn.problem", "summary.signIn", "summary.openFromList",
                "summary.unavailable", "summary.notConfigured", "summary.notInForm", "applications.mine",
                "applications.waiting", "applications.signIn", "applications.none", "applications.noneWaiting",
                "applications.reference", "applications.form", "applications.status", "applications.date",
                "applications.open", "applications.fill", "applications.detail", "applications.back", "applications.error",
                "summary.by")) {
            assertTrue(keys.contains("fmdbcs." + key), key);
        }
    }

    /** {@code fmdbcs_type} for each type and {@code fmdbcs_type.property} for each property declared under it. */
    private static List<String> declaredKeys() throws IOException {
        List<String> keys = new java.util.ArrayList<>();
        String type = null;
        Pattern typeLine = Pattern.compile("^\\[(fmdbcs):([A-Za-z]+)\\].*");
        Pattern propLine = Pattern.compile("^\\s+-\\s+([A-Za-z:]+)\\s.*");
        for (String line : Files.readAllLines(CND)) {
            Matcher t = typeLine.matcher(line);
            if (t.matches()) {
                type = "fmdbcs_" + t.group(2);
                keys.add(type);
                continue;
            }
            Matcher p = propLine.matcher(line);
            // jcr:title is labelled by the platform; a core property is not ours
            if (type != null && p.matches() && !p.group(1).contains(":")) {
                keys.add(type + "." + p.group(1));
            }
        }
        return keys;
    }

    private static Properties load(String name) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(DIR.resolve(name))) {
            properties.load(in);
        }
        return properties;
    }
}
