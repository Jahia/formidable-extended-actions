package org.jahia.modules.formidable.embed;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EmbedLookTest {

    @Test
    void keepsPathsOnTheServerOnceEach() {
        assertEquals(Arrays.asList("/modules/a/style.css", "/files/live/sites/s/files/x.css?v=2"),
                EmbedLook.validStylesheets(Arrays.asList(" /modules/a/style.css ", "/modules/a/style.css",
                        "/files/live/sites/s/files/x.css?v=2", null)));
    }

    @Test
    void refusesAnotherHostAndAnythingThatLeavesTheAttribute() {
        assertEquals(Collections.emptyList(), EmbedLook.validStylesheets(Arrays.asList("https://evil.example/x.css",
                "//evil.example/x.css", "javascript:alert(1)", "/x.css\"><script>", "/x.css onload=x", "",
                "modules/relative.css")));
    }

    @Test
    void linksCarryTheContextPathAndEscapeAmpersands() {
        assertEquals("<link rel=\"stylesheet\" href=\"/jahia/a.css?x=1&amp;y=2\">",
                EmbedLook.stylesheetLinks("/jahia", Collections.singletonList("/a.css?x=1&y=2")));
        assertEquals("", EmbedLook.stylesheetLinks(null, null));
    }

    @Test
    void keepsValidClassNamesOnly() {
        assertEquals("ctpl-addon my_form", EmbedLook.rootClasses("  ctpl-addon  my_form ctpl-addon \"x 1bad <b>"));
        assertEquals("", EmbedLook.rootClasses(null));
    }

    @Test
    void defersOnlyJahiasScripts() {
        assertEquals("<script defer id=\"staticAssetJavascript0\" src=\"/a.js\"></script><script>x()</script>",
                EmbedDocument.deferStaticScripts(
                        "<script id=\"staticAssetJavascript0\" src=\"/a.js\"></script><script>x()</script>"));
    }
}
