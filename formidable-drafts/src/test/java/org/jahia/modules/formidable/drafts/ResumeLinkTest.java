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

    @Test
    void aListOfOriginsKeepsTheValidOnesInOrder() {
        assertEquals(java.util.List.of("https://a.example", "http://b.example:8080"),
                ResumeLink.configuredOrigins(" https://A.example/ , nonsense, http://b.example:8080 ,, https://a.example"));
        assertTrue(ResumeLink.configuredOrigins(null).isEmpty());
        assertTrue(ResumeLink.configuredOrigins("nonsense").isEmpty());
    }

    @Test
    void theOriginIsTheOneWhoseHostIsTheRequestsServerName() {
        String configured = "https://a.example,https://b.example:8443";
        assertEquals(Optional.of("https://a.example"), ResumeLink.originFor(configured, "a.example"));
        assertEquals(Optional.of("https://b.example:8443"), ResumeLink.originFor(configured, "B.EXAMPLE"));
        assertTrue(ResumeLink.originFor(configured, "c.example").isEmpty());
        assertTrue(ResumeLink.originFor(configured, "a.example.evil.test").isEmpty());
        assertTrue(ResumeLink.originFor(configured, null).isEmpty());
        assertTrue(ResumeLink.originFor("", "a.example").isEmpty());
    }

    @Test
    void aSingleOriginKeepsServingItsHostOnly() {
        assertEquals(Optional.of("https://a.example"), ResumeLink.originFor("https://a.example", "a.example"));
        assertTrue(ResumeLink.originFor("https://a.example", "b.example").isEmpty());
    }
}
