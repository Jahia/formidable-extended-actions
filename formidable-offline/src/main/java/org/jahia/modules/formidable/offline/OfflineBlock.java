package org.jahia.modules.formidable.offline;

import org.jahia.services.content.JCRNodeWrapper;
import org.json.JSONArray;
import org.json.JSONObject;

import javax.jcr.RepositoryException;
import java.util.Locale;

/**
 * What {@link OfflineFilter} appends after a form: the settings block, the stylesheet and the script (live), or an
 * authoring note (edit mode) when the form cannot be offline. Separate from the filter so it needs no render chain.
 *
 * <p>The block depends on the form, the language and the settings, never on who views the page, so the output is the
 * same for every visitor and safe to cache. Pure; thread-safe.</p>
 */
final class OfflineBlock {

    /** Where the output is for. */
    enum Mode {
        /** The published site: the block is added. */
        LIVE,
        /** Content Editor or Page Builder: only the authoring note, when there is something to say. */
        EDIT,
        /** Preview and anything else: nothing, the worker must never be registered from a page that is not the live one. */
        OTHER
    }

    private static final String ASSETS = "/modules/" + OfflineServlet.MODULE;

    private OfflineBlock() {
    }

    /**
     * @param previousOut   what the chain rendered before
     * @param form          the form node
     * @param mode          live, edit or other
     * @param moduleEnabled whether the form's site has the module enabled
     * @param locale        the language of the page
     * @param context       the web application's context path ({@code ""} at the root)
     * @param settings      the module's settings
     * @return the output with the block or the note appended, or {@code previousOut} unchanged
     * @throws RepositoryException when the form cannot be read
     */
    static String render(String previousOut, JCRNodeWrapper form, Mode mode, boolean moduleEnabled, Locale locale, String context,
                         OfflineSettings settings) throws RepositoryException {
        if (!moduleEnabled || !form.isNodeType(OfflineServlet.MIXIN)) {
            return previousOut;
        }
        OfflineRules.Verdict verdict = OfflineRules.verdict(form.isNodeType(OfflineServlet.CAPTCHA), form.isNodeType(OfflineServlet.SIGNED_IN_ONLY));
        if (mode == Mode.EDIT) {
            return verdict.isOk() ? previousOut : previousOut + stylesheet(context) + authoringNote(Texts.of(locale, noteKey(verdict)));
        }
        if (mode != Mode.LIVE || !verdict.isOk()) {
            return previousOut;
        }
        // JSON inside a script element: a "<" could close it
        String json = configOf(form, locale, context, settings).toString().replace("<", "\\u003c");
        return previousOut + "<script type=\"application/json\" data-fmdboff=\"" + form.getIdentifier() + "\">" + json + "</script>"
                + stylesheet(context)
                + "<script src=\"" + context + ASSETS + "/javascript/formidable-offline.js\" defer></script>";
    }

    /**
     * The language the page script sends to the endpoint and formats dates in: the full locale of the page ({@code zh_CN},
     * not {@code zh}), else the default language of the form's site.
     *
     * @param locale              the language of the page, may be {@code null}
     * @param siteDefaultLanguage the default language of the form's site, read only when there is no locale
     * @return the locale as text
     */
    static String pageLanguage(Locale locale, String siteDefaultLanguage) {
        return (locale != null ? locale : OfflineServlet.fallbackLocale(siteDefaultLanguage)).toString();
    }

    static String noteKey(OfflineRules.Verdict verdict) {
        return verdict == OfflineRules.Verdict.GUESTS ? "authoringGuests" : "authoringCaptcha";
    }

    private static String stylesheet(String context) {
        return "<link rel=\"stylesheet\" href=\"" + context + ASSETS + "/javascript/formidable-offline.css\">";
    }

    /** The note an author reads next to a form that cannot be offline. */
    static String authoringNote(String text) {
        return "<p class=\"fmdboff-authoring-note\" role=\"note\">" + escape(text) + "</p>";
    }

    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static JSONObject configOf(JCRNodeWrapper form, Locale locale, String context, OfflineSettings settings)
            throws RepositoryException {
        JSONObject messages = new JSONObject();
        for (String key : Texts.SCRIPT_KEYS) {
            messages.put(key, Texts.of(locale, key));
        }
        return new JSONObject()
                .put("formId", form.getIdentifier())
                .put("endpoint", context + "/modules" + OfflineServlet.ALIAS)
                .put("worker", context + "/modules" + WorkerServlet.ALIAS)
                .put("loginUrl", context + settings.loginPath())
                .put("logoutPath", settings.logoutPath())
                .put("loginPath", settings.loginPath())
                .put("keepFiles", OfflineServlet.flag(form, "keepFiles"))
                .put("clearOnSignOut", OfflineServlet.flag(form, "clearOnSignOut"))
                .put("sensitive", new JSONArray(FormFields.sensitive(form)))
                .put("retentionDays", settings.retentionDays())
                .put("maxQueued", settings.maxQueuedAnswers())
                .put("maxAnswerBytes", settings.maxAnswerMegabytes() * 1024L * 1024L)
                .put("maxCacheBytes", settings.maxCacheMegabytes() * 1024L * 1024L)
                .put("lang", pageLanguage(locale, locale == null ? form.getResolveSite().getDefaultLanguage() : null))
                .put("messages", messages);
    }
}
