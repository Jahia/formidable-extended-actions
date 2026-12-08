package org.jahia.modules.formidable.embed;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The resource bundles are ASCII (every other character a {@code \\uXXXX} escape: the parent pom reads them as
 * ISO-8859-1), the three languages hold the same keys, and every property of the CND has its label and tooltip.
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
        Set<Object> english = load("formidable-embed.properties").keySet();
        assertEquals(english, load("formidable-embed_fr.properties").keySet());
        assertEquals(english, load("formidable-embed_pt.properties").keySet());
    }

    @Test
    void everyPropertyHasALabelAndATooltip() throws IOException {
        Set<Object> keys = load("formidable-embed.properties").keySet();
        for (String key : List.of("fmdbemb_embedSettings", "fmdbemb_embedSettings.allowedHosts")) {
            assertTrue(keys.contains(key), key);
            assertTrue(keys.contains(key + ".ui.tooltip"), key + ".ui.tooltip");
        }
    }

    private static Properties load(String name) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = Files.newInputStream(DIR.resolve(name))) {
            properties.load(in);
        }
        return properties;
    }
}
