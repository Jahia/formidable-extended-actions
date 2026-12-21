package org.jahia.modules.formidable.drafts;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileNamesTest {

    @Test
    void aNameKeepsItsLastSegmentWithoutControlCharacters() {
        assertEquals("passport scan.pdf", FileNames.name("passport%20scan.pdf"));
        assertEquals("evil.pdf", FileNames.name("..%2F..%2Fetc%2Fevil.pdf"));
        assertEquals("evil.pdf", FileNames.name("C%3A%5Cdocs%5Cevil.pdf"));
        assertEquals("ab.pdf", FileNames.name("a%0D%0Ab.pdf"));
        assertEquals("r\u00e9sum\u00e9.pdf", FileNames.name("r%C3%A9sum%C3%A9.pdf"));
    }

    @Test
    void aNameThatIsNothingBecomesTheFallback() {
        for (String bad : new String[]{null, "", "%2F", "..", "%ZZ", "%0A"}) {
            assertEquals(FileNames.FALLBACK_NAME, FileNames.name(bad), String.valueOf(bad));
        }
    }

    @Test
    void aLongNameKeepsItsEnd() {
        String name = FileNames.name("a".repeat(500) + ".pdf");
        assertEquals(200, name.length());
        assertEquals(".pdf", name.substring(196));
    }

    @Test
    void onlyAMediaTypeIsKept() {
        assertEquals("application/pdf", FileNames.type("Application/PDF"));
        assertEquals("image/svg+xml", FileNames.type("image/svg+xml"));
        for (String bad : new String[]{null, "", "pdf", "text/html; charset=utf-8", "a/b/c", "text/<script>"}) {
            assertEquals(FileNames.FALLBACK_TYPE, FileNames.type(bad), String.valueOf(bad));
        }
    }
}
