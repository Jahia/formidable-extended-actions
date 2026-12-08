package org.jahia.modules.formidable.drafts;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResumeLinkTest {

    @Test
    void theConfiguredOriginIsNormalised() {
        assertEquals(Optional.of("https://site.example"), ResumeLink.configuredOrigin("https://site.example"));
        assertEquals(Optional.of("https://site.example"), ResumeLink.configuredOrigin(" https://Site.Example/ "));
        assertEquals(Optional.of("http://localhost:8090"), ResumeLink.configuredOrigin("http://localhost:8090"));
    }

    @Test
    void noOriginMeansNoLink() {
        assertTrue(ResumeLink.configuredOrigin(null).isEmpty());
        assertTrue(ResumeLink.configuredOrigin("").isEmpty());
        assertTrue(ResumeLink.configuredOrigin("   ").isEmpty());
    }

    @Test
    void onlyAPlainHttpOriginIsAccepted() {
        for (String bad : new String[]{"javascript://site.example", "ftp://site.example", "site.example", "//site.example",
                "https://u:p@site.example", "https://site.example/path", "https://site.example?x=1", "https://site.example#f",
                "null", "https://", "https://exa mple.com", "https://" + "a".repeat(300) + ".example"}) {
            assertTrue(ResumeLink.configuredOrigin(bad).isEmpty(), "accepted: " + bad);
        }
    }

    @Test
    void aPathIsASitePath() {
        assertEquals(Optional.of("/sites/forms/home/contact-us.html"), ResumeLink.pathOf("/sites/forms/home/contact-us.html"));
        assertEquals(Optional.of("/fr/contact"), ResumeLink.pathOf("/fr/contact"));
    }

    @Test
    void aPathThatCouldLeaveTheSiteIsRefused() {
        for (String bad : new String[]{null, "", "contact", "//evil.example/x", "/\\evil.example", "http://evil.example/",
                "/a?b=1", "/a#b", "/a b", "/a\r\nBcc: x", "/<script>", "/" + "a".repeat(600)}) {
            assertTrue(ResumeLink.pathOf(bad).isEmpty(), "accepted: " + bad);
        }
    }

    @Test
    void theTokenGoesInTheFragment() {
        assertEquals("https://site.example/contact#fmdbdr=TOKEN", ResumeLink.build("https://site.example", "/contact", "TOKEN"));
    }
}
