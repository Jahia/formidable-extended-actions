package org.jahia.modules.formidable.embed;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class EmbedDocumentTest {

    @Test
    void resourcesBeforeTheDoctypeMoveToTheStartOfTheHead() {
        String html = """
                <script src="a.js"></script>
                <link rel="stylesheet" href="a.css"/>
                <!DOCTYPE html>
                <html><head><title>T</title></head><body></body></html>""";
        String expected = """
                <!DOCTYPE html>
                <html><head><script src="a.js"></script>
                <link rel="stylesheet" href="a.css"/>
                <title>T</title></head><body></body></html>""";
        assertEquals(expected, EmbedDocument.resourcesIntoHead(html));
    }

    @Test
    void theDoctypeIsFoundInAnyCase() {
        assertEquals("<!doctype html><html><head><b></b></head></html>",
                EmbedDocument.resourcesIntoHead("<b></b><!doctype html><html><head></head></html>"));
    }

    @Test
    void aDocumentThatStartsWithItsDoctypeIsLeftAlone() {
        String html = "<!DOCTYPE html><html><head></head><body></body></html>";
        assertSame(html, EmbedDocument.resourcesIntoHead(html));
    }

    @Test
    void aDocumentWithoutDoctypeOrHeadIsLeftAlone() {
        String fragment = "<div>form</div>";
        assertSame(fragment, EmbedDocument.resourcesIntoHead(fragment));
        String noHead = "<script></script><!DOCTYPE html><html><body></body></html>";
        assertSame(noHead, EmbedDocument.resourcesIntoHead(noHead));
    }

    @Test
    void anImportMapWrittenAfterAModuleScriptMovesFirst() {
        String html = "<script type=\"module\" src=\"/a.js\"></script><link rel=\"stylesheet\" href=\"/a.css\">"
                + "<script type=\"importmap\">{\"imports\":{}}</script>"
                + "<!DOCTYPE html><html><head><title>t</title></head><body></body></html>";
        assertEquals("<!DOCTYPE html><html><head>"
                + "<script type=\"importmap\">{\"imports\":{}}</script>"
                + "<script type=\"module\" src=\"/a.js\"></script><link rel=\"stylesheet\" href=\"/a.css\">"
                + "<title>t</title></head><body></body></html>", EmbedDocument.resourcesIntoHead(html));
    }

    @Test
    void resourcesWithoutImportMapOrWithAnUnclosedScriptKeepTheirOrder() {
        String plain = "<script src=\"/a.js\"></script><script src=\"/b.js\"></script>";
        assertSame(plain, EmbedDocument.importMapsFirst(plain));
        String unclosed = "<script src=\"/a.js\"></script><script type=\"importmap\">{";
        assertSame(unclosed, EmbedDocument.importMapsFirst(unclosed));
    }
}
