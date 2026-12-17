package org.jahia.modules.formidable.offline;

import org.jahia.services.content.JCRNodeWrapper;
import org.junit.jupiter.api.Test;

import javax.jcr.RepositoryException;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OfflineBlockTest {

    private static final String ID = "df5fad09-9c7e-4edd-b5e3-4b33c31af8fe";
    private static final String BEFORE = "<form></form>";

    private static FakeNodes.Builder form(String... types) {
        return new FakeNodes.Builder("form", ID, types);
    }

    private static JCRNodeWrapper offlineForm() {
        return form(OfflineServlet.MIXIN, OfflineServlet.SIGNED_IN_ONLY).build();
    }

    private static String render(JCRNodeWrapper form, OfflineBlock.Mode mode, boolean enabled) throws RepositoryException {
        return OfflineBlock.render(BEFORE, form, mode, enabled, Locale.ENGLISH, "/ctx", OfflineSettings.DEFAULTS);
    }

    @Test
    void aLiveFormOfAnEnabledSiteGetsTheBlockTheStylesheetAndTheScript() throws RepositoryException {
        String out = render(offlineForm(), OfflineBlock.Mode.LIVE, true);
        assertTrue(out.startsWith(BEFORE));
        assertTrue(out.contains("<script type=\"application/json\" data-fmdboff=\"" + ID + "\">"));
        assertTrue(out.contains("href=\"/ctx/modules/formidable-offline/javascript/formidable-offline.css\""));
        assertTrue(out.contains("src=\"/ctx/modules/formidable-offline/javascript/formidable-offline.js\" defer"));
        assertTrue(out.contains("\"endpoint\":\"/ctx/modules/formidable-offline/api\""));
        assertTrue(out.contains("\"worker\":\"/ctx/modules/formidable-offline/sw.js\""));
        assertTrue(out.contains("\"loginUrl\":\"/ctx/cms/login\""));
        assertTrue(out.contains("\"logoutPath\":\"/cms/logout\""));
    }

    @Test
    void theConfiguredSessionPathsReachThePage() throws RepositoryException {
        OfflineSettings custom = new OfflineSettings(14, 20, 50, 50, 60, "/portal/in", "/portal/out");
        String out = OfflineBlock.render(BEFORE, offlineForm(), OfflineBlock.Mode.LIVE, true, Locale.ENGLISH, "", custom);
        assertTrue(out.contains("\"loginUrl\":\"/portal/in\""));
        assertTrue(out.contains("\"logoutPath\":\"/portal/out\""));
    }

    @Test
    void theBlockCarriesTheSettingsTheTextsAndTheSwitches() throws RepositoryException {
        JCRNodeWrapper form = form(OfflineServlet.MIXIN, OfflineServlet.SIGNED_IN_ONLY).flag("keepFiles", false).build();
        String out = render(form, OfflineBlock.Mode.LIVE, true);
        assertTrue(out.contains("\"keepFiles\":false"));
        assertTrue(out.contains("\"clearOnSignOut\":true"));
        assertTrue(out.contains("\"retentionDays\":14"));
        assertTrue(out.contains("\"maxAnswerBytes\":52428800"));
        assertTrue(out.contains("\"ready\":\"This form is available offline on this device.\""));
        assertTrue(out.contains("\"lang\":\"en\""));
    }

    @Test
    void thePageIsToldTheFullLocaleNotOnlyTheLanguage() throws RepositoryException {
        String out = OfflineBlock.render(BEFORE, offlineForm(), OfflineBlock.Mode.LIVE, true, Locale.SIMPLIFIED_CHINESE, "", OfflineSettings.DEFAULTS);
        assertTrue(out.contains("\"lang\":\"zh_CN\""), out);
        assertEquals("pt_BR", OfflineBlock.pageLanguage(new Locale("pt", "BR"), "fr"));
        assertEquals("fr", OfflineBlock.pageLanguage(null, "fr"), "no locale: the default language of the form's site");
        assertEquals("en", OfflineBlock.pageLanguage(null, null));
    }

    @Test
    void theBlockIsInFrenchInAFrenchPage() throws RepositoryException {
        String out = OfflineBlock.render(BEFORE, offlineForm(), OfflineBlock.Mode.LIVE, true, Locale.FRENCH, "", OfflineSettings.DEFAULTS);
        assertTrue(out.contains("Ce formulaire est disponible hors ligne"));
    }

    @Test
    void aFormWithoutTheMixinOrOnASiteWithoutTheModuleIsLeftAlone() throws RepositoryException {
        assertEquals(BEFORE, render(form(OfflineServlet.SIGNED_IN_ONLY).build(), OfflineBlock.Mode.LIVE, true));
        assertEquals(BEFORE, render(offlineForm(), OfflineBlock.Mode.LIVE, false));
        assertEquals(BEFORE, render(offlineForm(), OfflineBlock.Mode.EDIT, false));
    }

    @Test
    void aFormWithACaptchaGetsNothingLiveAndANoteInEditMode() throws RepositoryException {
        JCRNodeWrapper form = form(OfflineServlet.MIXIN, OfflineServlet.SIGNED_IN_ONLY, OfflineServlet.CAPTCHA).build();
        assertEquals(BEFORE, render(form, OfflineBlock.Mode.LIVE, true));
        String edit = render(form, OfflineBlock.Mode.EDIT, true);
        assertTrue(edit.contains("fmdboff-authoring-note"));
        assertTrue(edit.contains("CAPTCHA"));
        assertFalse(edit.contains("data-fmdboff"));
    }

    @Test
    void aFormThatAcceptsGuestsGetsNothingLiveAndANoteInEditMode() throws RepositoryException {
        JCRNodeWrapper form = form(OfflineServlet.MIXIN).build();
        assertEquals(BEFORE, render(form, OfflineBlock.Mode.LIVE, true));
        String edit = render(form, OfflineBlock.Mode.EDIT, true);
        assertTrue(edit.contains("fmdboff-authoring-note"));
        assertTrue(edit.contains("accepts guests"));
        assertTrue(edit.contains("formidable-offline.css"), "the note brings its stylesheet");
    }

    @Test
    void aFormThatCanBeOfflineGetsNoNoteInEditModeAndNothingInPreview() throws RepositoryException {
        assertEquals(BEFORE, render(offlineForm(), OfflineBlock.Mode.EDIT, true));
        assertEquals(BEFORE, render(offlineForm(), OfflineBlock.Mode.OTHER, true));
        JCRNodeWrapper guests = form(OfflineServlet.MIXIN).build();
        assertEquals(BEFORE, render(guests, OfflineBlock.Mode.OTHER, true));
    }

    @Test
    void theAuthoringNoteEscapesItsText() {
        String note = OfflineBlock.authoringNote("a <b> & \"c\"");
        assertTrue(note.contains("a &lt;b&gt; &amp; &quot;c&quot;"));
        assertFalse(note.contains("<b>"));
        assertTrue(note.contains("role=\"note\""));
    }

    @Test
    void aMarkupCharacterInTheBlockCannotCloseTheScriptElement() throws RepositoryException {
        String out = OfflineBlock.render(BEFORE, offlineForm(), OfflineBlock.Mode.LIVE, true, Locale.ENGLISH, "/a<b", OfflineSettings.DEFAULTS);
        int start = out.indexOf("data-fmdboff");
        String json = out.substring(out.indexOf('>', start) + 1, out.indexOf("</script>", start));
        assertFalse(json.contains("<"), "the JSON holds no raw angle bracket");
        assertTrue(json.contains("/a\\u003cb/modules/formidable-offline/api"));
    }
}
