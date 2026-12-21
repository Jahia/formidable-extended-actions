package org.jahia.modules.formidable.embed;

import java.util.Locale;

/**
 * Fixes the one thing Jahia gets wrong for a view that writes a whole HTML document and is rendered without a
 * template (the {@code .ajax} address of a content node): the scripts and stylesheets the page asked for are put
 * before the document, ahead of {@code <!DOCTYPE html>}, which puts the browser in quirks mode. They belong in the
 * head.
 *
 * <p>Stateless and thread-safe: static methods only.</p>
 */
final class EmbedDocument {

    private static final String DOCTYPE = "<!doctype";
    private static final String HEAD = "<head>";
    private static final String SCRIPT = "<script";
    private static final String SCRIPT_END = "</script>";
    private static final String IMPORT_MAP = "importmap";
    private static final String STATIC_SCRIPT = "<script id=\"staticAssetJavascript";
    private static final String DEFERRED_STATIC_SCRIPT = "<script defer id=\"staticAssetJavascript";

    private EmbedDocument() {
    }

    /**
     * Moves what precedes the doctype to the start of the head, import maps first: Jahia writes the engine's module
     * script before its import map there, and a module script met before the import map fails to resolve its bare
     * imports on some loads.
     *
     * @param html the rendered document, possibly with resources before its doctype
     * @return the document with the doctype first; the input itself when nothing precedes it or it has no head
     */
    static String resourcesIntoHead(String html) {
        int doctype = html.toLowerCase(Locale.ROOT).indexOf(DOCTYPE);
        if (doctype <= 0) {
            return html;
        }
        String leading = html.substring(0, doctype);
        String document = html.substring(doctype);
        int head = document.indexOf(HEAD);
        if (head < 0) {
            return html;
        }
        int insertAt = head + HEAD.length();
        return document.substring(0, insertAt) + importMapsFirst(deferStaticScripts(leading))
                + document.substring(insertAt);
    }

    /**
     * Defers the scripts the form asked for. On a page Jahia writes them at the end of the body with their
     * {@code defer}; on an {@code .ajax} render (with {@code includeJavascripts}) it writes them without it, and moved
     * into the head they would run before the form exists. Deferred, they run once the document is parsed, in order.
     *
     * @param resources the scripts and styles Jahia wrote before the document
     * @return the same resources, Jahia's script elements deferred
     */
    static String deferStaticScripts(String resources) {
        return resources.replace(STATIC_SCRIPT, DEFERRED_STATIC_SCRIPT);
    }

    /**
     * Puts the import map scripts of a run of resources before everything else, keeping the order of the rest.
     *
     * @param resources the scripts and styles Jahia wrote before the document
     * @return the same resources, import maps first
     */
    static String importMapsFirst(String resources) {
        String lower = resources.toLowerCase(Locale.ROOT);
        StringBuilder maps = new StringBuilder();
        StringBuilder rest = new StringBuilder();
        int from = 0;
        int start = lower.indexOf(SCRIPT, from);
        while (start >= 0) {
            int openEnd = lower.indexOf('>', start);
            int close = openEnd < 0 ? -1 : lower.indexOf(SCRIPT_END, openEnd);
            if (close < 0) {
                break;
            }
            int end = close + SCRIPT_END.length();
            rest.append(resources, from, start);
            (lower.substring(start, openEnd).contains(IMPORT_MAP) ? maps : rest).append(resources, start, end);
            from = end;
            start = lower.indexOf(SCRIPT, from);
        }
        rest.append(resources.substring(from));
        return maps.isEmpty() ? resources : maps.append(rest).toString();
    }
}
