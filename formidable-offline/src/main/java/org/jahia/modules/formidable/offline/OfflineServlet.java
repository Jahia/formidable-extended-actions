package org.jahia.modules.formidable.offline;

import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.securityfilter.PermissionService;
import org.jahia.services.usermanager.JahiaUser;
import org.jahia.services.usermanager.JahiaUserManagerService;
import org.jahia.utils.LanguageCodeConverters;
import org.json.JSONException;
import org.json.JSONObject;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.ItemNotFoundException;
import javax.jcr.RepositoryException;
import javax.servlet.Servlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * The module's endpoint: {@code POST /modules/formidable-offline/api} with a JSON body
 * {@code {"op": "owner", "formId": ..., "lang": ...}}. It tells the page script who the person is (a hash that keys
 * every cache entry and answer kept in the browser) and whether the form can be offline. It answers JSON and never
 * caches. It stores nothing and changes nothing.
 *
 * <h2>Who may call it, and the CSRF decision (CLAUDE.md rule 13)</h2>
 * Open to guests and signed-in visitors, as the form it serves is; a guest is told it is a guest and given no owner. It
 * is <b>not under the CSRF guard's {@code urlPatterns}</b> (the guard checks {@code *.do} by default and nothing under
 * {@code /modules}), the same choice as Formidable's own submit endpoint, which a published page, carrying no token,
 * calls. It changes no state, and four barriers stand in for the token, each refusing before any work and each tested:
 * <ol>
 * <li>the security-filter scope {@value #API}, auto-applied to the site's own pages ({@code origin: hosted}): a request
 * from another site is refused 403;</li>
 * <li>a custom header ({@code X-Requested-With}), which a browser cannot add to a cross-site request without a
 * preflight this endpoint never grants (403);</li>
 * <li>the exact media type {@code application/json}, compared on its essence, because {@code text/plain;application/json}
 * is a "simple" cross-site content type (415);</li>
 * <li>only {@code POST}: a {@code GET} is refused 405.</li>
 * </ol>
 * What a forged request could learn is the caller's own owner hash, which is not a secret; the hash is of no use
 * without the browser's storage. No session, token or user name is in the answer.
 *
 * <p>What it checks, in order: scope, header, media type, the per-address budget (429), the body size (413), then the
 * form, read through <em>the caller's own live session</em> (a visitor who cannot see the form gets 404): it must carry
 * the mixin, and the module must be enabled on its site. Stateless: no field holds anything of a request;
 * thread-safe.</p>
 */
@Component(service = {HttpServlet.class, Servlet.class}, property = {"alias=" + OfflineServlet.ALIAS}, immediate = true)
public class OfflineServlet extends HttpServlet {

    /** The servlet's path under {@code /modules}. */
    public static final String ALIAS = "/formidable-offline/api";
    static final String API = "formidable-offline";
    static final String MODULE = "formidable-offline";
    static final String MIXIN = "fmdboffmix:offline";
    static final String CAPTCHA = "fmdbmix:captchaProtectedForm";
    static final String SIGNED_IN_ONLY = "fmdbmix:authenticatedOnlyForm";
    static final String LIVE = "live";

    private static final long serialVersionUID = 1L;
    private static final Logger log = LoggerFactory.getLogger(OfflineServlet.class);
    private static final String ERROR = "error";
    private static final String INVALID = "invalid";
    private static final String NOT_FOUND = "not-found";
    private static final int TOO_MANY = 429;
    private static final int MAX_BODY_CHARS = 4096;
    private static final Pattern LANG = Pattern.compile("[A-Za-z]{2,3}([_-][A-Za-z0-9]{2,8})?");

    /** Set by Declarative Services before the servlet is registered; the holders publish them to every request thread. */
    private final transient AtomicReference<OfflineService> service = new AtomicReference<>();
    private final transient AtomicReference<PermissionService> permissions = new AtomicReference<>();

    /** @param value the settings and the rate limit */
    @Reference
    public void setService(OfflineService value) {
        service.set(value);
    }

    /** @param value Jahia's security filter, which knows the scopes of the request */
    @Reference
    public void setPermissions(PermissionService value) {
        permissions.set(value);
    }

    /** A refusal: the status and the error code the browser reads, the reason for the logs (never a value). */
    static final class Refusal extends Exception {
        private static final long serialVersionUID = 1L;
        final int status;
        final String code;

        Refusal(int status, String code, String reason) {
            super(reason);
            this.status = status;
            this.code = code;
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        resp.setHeader("Allow", "POST");
        send(resp, HttpServletResponse.SC_METHOD_NOT_ALLOWED, errorBody("method"));
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) {
        try {
            send(resp, HttpServletResponse.SC_OK, answer(req));
        } catch (Refusal refusal) {
            if (log.isDebugEnabled()) {
                log.debug("[formidable-offline] Refused [{} {}]: {}", refusal.status, refusal.code, refusal.getMessage());
            }
            send(resp, refusal.status, errorBody(refusal.code));
        } catch (RepositoryException | RuntimeException e) {
            log.warn("[formidable-offline] A request failed", e);
            send(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, errorBody("server"));
        }
    }

    private JSONObject answer(HttpServletRequest req) throws Refusal, RepositoryException {
        if (!permissions.get().hasPermission(Map.of("api", API))) {
            throw new Refusal(HttpServletResponse.SC_FORBIDDEN, "forbidden", "not in the security-filter scope");
        }
        if (req.getHeader("X-Requested-With") == null) {
            throw new Refusal(HttpServletResponse.SC_FORBIDDEN, "header", "no X-Requested-With");
        }
        if (!isJson(req.getContentType())) {
            throw new Refusal(HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE, "media-type", "not application/json");
        }
        OfflineService offline = service.get();
        if (offline.settings().requestsPerMinute() <= 0) {
            throw new Refusal(HttpServletResponse.SC_NOT_FOUND, "off", "requestsPerMinute is 0");
        }
        if (!offline.allowCall(req.getRemoteAddr())) {
            throw new Refusal(TOO_MANY, "rate-limit", "address over its per-minute budget");
        }
        JSONObject body = body(req);
        if (!"owner".equals(body.optString("op", ""))) {
            throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, INVALID, "unknown op");
        }
        JCRNodeWrapper form = form(body.optString("formId", ""), localeOf(body.optString("lang", ""), null));
        JahiaUser user = JCRSessionFactory.getInstance().getCurrentUser();
        return describe(form, user != null && !JahiaUserManagerService.isGuest(user) ? user.getUserKey() : null);
    }

    /**
     * What the endpoint answers for a form the caller can read.
     *
     * @param form    the form, read through the caller's session
     * @param userKey the signed-in user's key, or {@code null} for a guest
     * @return {@code signedIn}, {@code owner} (a hash, or {@code guest}), {@code enabled} and {@code reason}
     * @throws RepositoryException when the form's types cannot be read
     */
    static JSONObject describe(JCRNodeWrapper form, String userKey) throws RepositoryException {
        OfflineRules.Verdict verdict = OfflineRules.verdict(form.isNodeType(CAPTCHA), form.isNodeType(SIGNED_IN_ONLY));
        return new JSONObject()
                .put("signedIn", userKey != null)
                .put("owner", userKey == null ? OwnerHash.GUEST : OwnerHash.of(userKey))
                .put("enabled", verdict.isOk())
                .put("reason", verdict.code());
    }

    /**
     * The form, read through the caller's own live session in the page's language: the validated {@code lang} of the
     * request, else the default language of the form's site.
     */
    private static JCRNodeWrapper form(String formId, Locale requested) throws Refusal, RepositoryException {
        try {
            UUID.fromString(formId);
        } catch (IllegalArgumentException e) {
            throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, INVALID, "formId is not a UUID");
        }
        JCRNodeWrapper form = read(formId, requested == null ? Locale.ENGLISH : requested);
        if (requested == null) {
            Locale siteDefault = fallbackLocale(form.getResolveSite().getDefaultLanguage());
            if (!Locale.ENGLISH.equals(siteDefault)) {
                form = read(formId, siteDefault);
            }
        }
        verify(form, form.getResolveSite().getInstalledModulesWithAllDependencies().contains(MODULE));
        return form;
    }

    /**
     * The language to read a form in when the request names none: the default language of the form's site.
     *
     * @param siteDefaultLanguage the site's default language code, may be {@code null}
     * @return its locale, or English when the site names none or the code is not a language code
     */
    static Locale fallbackLocale(String siteDefaultLanguage) {
        return siteDefaultLanguage != null && LANG.matcher(siteDefaultLanguage).matches()
                ? LanguageCodeConverters.languageCodeToLocale(siteDefaultLanguage) : Locale.ENGLISH;
    }

    /** A form the caller can read is a form of this module only when it is a form, has the mixin and the site enables the module. */
    static void verify(JCRNodeWrapper form, boolean moduleEnabled) throws Refusal, RepositoryException {
        if (!form.isNodeType("fmdbmix:formRoot") || !form.isNodeType(MIXIN) || !moduleEnabled) {
            throw new Refusal(HttpServletResponse.SC_NOT_FOUND, NOT_FOUND, "offline use is not on for this form");
        }
    }

    private static JCRNodeWrapper read(String formId, Locale locale) throws Refusal, RepositoryException {
        try {
            return JCRSessionFactory.getInstance().getCurrentUserSession(LIVE, locale).getNodeByIdentifier(formId);
        } catch (ItemNotFoundException e) {
            throw new Refusal(HttpServletResponse.SC_NOT_FOUND, NOT_FOUND, "no such form for this visitor");
        }
    }

    /** A switch of the mixin: on unless the property says otherwise. */
    static boolean flag(JCRNodeWrapper form, String name) throws RepositoryException {
        return !form.hasProperty(name) || form.getProperty(name).getBoolean();
    }

    /** The exact media type: the token before the first semicolon, trimmed and lower-cased. */
    static boolean isJson(String contentType) {
        return contentType != null && "application/json".equals(contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT));
    }

    private static Locale localeOf(String language, Locale fallback) {
        return LANG.matcher(language).matches() ? LanguageCodeConverters.languageCodeToLocale(language) : fallback;
    }

    /** The JSON body, read up to a small cap; anything longer is refused unread (413). */
    private static JSONObject body(HttpServletRequest req) throws Refusal {
        StringBuilder text = new StringBuilder();
        try {
            req.setCharacterEncoding(StandardCharsets.UTF_8.name());
            try (Reader reader = req.getReader()) {
                char[] buffer = new char[1024];
                int read;
                while ((read = reader.read(buffer)) >= 0) {
                    text.append(buffer, 0, read);
                    if (text.length() > MAX_BODY_CHARS) {
                        throw new Refusal(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "too-large", "the body exceeds " + MAX_BODY_CHARS);
                    }
                }
            }
            return new JSONObject(text.toString());
        } catch (IOException | JSONException e) {
            throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, INVALID, "the body is not a JSON object");
        }
    }

    /** {@code {"error": code}}, built from a map so no checked JSON exception can reach a servlet method. */
    private static JSONObject errorBody(String code) {
        return new JSONObject(Map.of(ERROR, code));
    }

    private static void send(HttpServletResponse resp, int status, JSONObject body) {
        try {
            resp.setStatus(status);
            resp.setContentType("application/json");
            resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
            resp.setHeader("Cache-Control", "no-store, private, max-age=0");
            resp.setHeader("Referrer-Policy", "no-referrer");
            resp.setHeader("X-Content-Type-Options", "nosniff");
            resp.getWriter().write(body.toString());
        } catch (IOException e) {
            log.debug("[formidable-offline] The browser went away before the answer: {}", e.getMessage());
        }
    }
}
