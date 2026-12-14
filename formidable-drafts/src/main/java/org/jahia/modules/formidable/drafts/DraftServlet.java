package org.jahia.modules.formidable.drafts;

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
import javax.servlet.http.HttpSession;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * The draft endpoint: {@code POST /modules/formidable-drafts/api} with a JSON body {@code {"op": ..., "formId": ...}},
 * where {@code op} is {@code load}, {@code save}, {@code delete} or {@code mail}. It answers JSON and never caches.
 *
 * <h2>Who may call it, and the CSRF decision (CLAUDE.md rule 13)</h2>
 * Open to guests and signed-in visitors, as the form it serves is. It is <b>not under the CSRF guard's
 * {@code urlPatterns}</b> (the guard checks {@code *.do} by default and nothing under {@code /modules}), the same
 * choice as Formidable's own submit and field-action endpoints, which a published page, carrying no token, calls. Four
 * barriers stand in for the token, each refusing before any work and each tested:
 * <ol>
 * <li>the security-filter scope {@value #API}, auto-applied to the site's own pages ({@code origin: hosted}): a request
 * from another site is refused 403 (this is the same-origin check Formidable's submit endpoint uses);</li>
 * <li>a custom header ({@code X-Requested-With}), which a browser cannot add to a cross-site request without a
 * preflight this endpoint never grants (403);</li>
 * <li>the exact media type {@code application/json}, compared on its essence, because {@code text/plain;application/json}
 * is a "simple" cross-site content type (415);</li>
 * <li>only {@code POST}: a {@code GET} writes nothing and is refused 405.</li>
 * </ol>
 * What a forged request could still reach is the signed-in visitor's own draft of one form (overwrite or delete it);
 * the three barriers above make that need a same-origin script, and a same-origin script can submit the form as well.
 * The token is never accepted in a URL: it travels in the body and is never logged.
 *
 * <h2>What it checks, in order</h2>
 * scope, header, media type, the per-address budget (429), the body size (413), the form: read through <em>the
 * caller's own live session</em>, in the page's language (a visitor who cannot see the form gets 404), it must carry the
 * mixin, and the module must be enabled on its site; a guest on an authenticated-only form gets 401. The draft is then
 * stored by {@link DraftStore}, whose system session is the documented rule 1 exception.
 *
 * <h2>The e-mailed resume link</h2>
 * Built from the operator's {@code resumeLinkOrigin} only, never from a request header: a non-browser client sets
 * {@code Host}, {@code X-Forwarded-Host} and {@code Origin} to anything, so a link built from them would be a phishing
 * relay. The setting may list one origin per site host; the one whose host is the request's server name is used (the
 * server name {@link PageResolver} resolves the page with). While the origin is empty, or none has the request's host,
 * the {@code mail} op is refused (404 {@code off}). The page path the browser sends is
 * used only when {@link PageResolver} finds it to be a live page of the form's site that holds or references the form.
 *
 * <h2>The guest token is rotated</h2>
 * Every guest save returns a <em>new</em> token and deletes the previous draft key, so a token a visitor was handed (a
 * link an attacker gave them) never receives what they type afterwards: the attacker's link opens nothing once the
 * visitor has saved. A link e-mailed earlier stops working at the next save; the page then shows the new one.
 *
 * <p>Stateless: no field holds anything of a request; thread-safe.</p>
 */
@Component(service = {HttpServlet.class, Servlet.class}, property = {"alias=" + DraftServlet.ALIAS}, immediate = true)
public class DraftServlet extends HttpServlet {

    /** The servlet's path under {@code /modules}. */
    public static final String ALIAS = "/formidable-drafts/api";
    static final String API = "formidable-drafts";
    static final String MODULE = "formidable-drafts";
    static final String MIXIN = "fmdbdrmix:drafts";

    private static final long serialVersionUID = 1L;
    private static final Logger log = LoggerFactory.getLogger(DraftServlet.class);
    private static final String ERROR = "error";
    private static final String INVALID = "invalid";
    private static final String NOT_FOUND = "not-found";
    private static final String FORBIDDEN = "forbidden";
    private static final String RATE_LIMIT = "rate-limit";
    private static final String TOO_LARGE = "too-large";
    private static final String UNAVAILABLE = "unavailable";
    private static final String GUESTS_OFF = "guests";
    private static final String MIXIN_ROOT = "fmdbmix:formRoot";
    private static final String OP = "op";
    private static final String FORM_ID = "formId";
    private static final String TOKEN = "token";
    private static final String SIGNED_IN = "signedIn";
    private static final String SAVED_AT = "savedAt";
    private static final Set<String> OPS = Set.of("load", "save", "delete", "mail");
    private static final int TOO_MANY = 429;
    private static final int BODY_OVERHEAD_CHARS = 8192;
    private static final Pattern LANG = Pattern.compile("[A-Za-z]{2,3}([_-][A-Za-z0-9]{2,8})?");

    /** Set by Declarative Services before the servlet is registered; the holders publish them to every request thread. */
    private final transient AtomicReference<DraftService> service = new AtomicReference<>();
    private final transient AtomicReference<DraftStore> store = new AtomicReference<>();
    private final transient AtomicReference<DraftMailer> mailer = new AtomicReference<>();
    private final transient AtomicReference<PermissionService> permissions = new AtomicReference<>();

    /** @param value the settings and rate limits */
    @Reference
    public void setService(DraftService value) {
        service.set(value);
    }

    /** @param value the draft store */
    @Reference
    public void setStore(DraftStore value) {
        store.set(value);
    }

    /** @param value the resume-link mailer */
    @Reference
    public void setMailer(DraftMailer value) {
        mailer.set(value);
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

    /** What the caller is: a signed-in user (with the key of the user) or a guest. */
    record Caller(boolean guest, String userKey) {
    }

    /** The form a request is about, as the caller's live session reads it. */
    record Target(String formId, String siteKey, boolean server, boolean guests, Set<String> fields) {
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
                log.debug("[formidable-drafts] Refused [{} {}]: {}", refusal.status, refusal.code, refusal.getMessage());
            }
            send(resp, refusal.status, errorBody(refusal.code));
        } catch (RepositoryException | RuntimeException e) {
            log.warn("[formidable-drafts] A draft request failed", e);
            send(resp, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, errorBody("server"));
        }
    }

    private JSONObject answer(HttpServletRequest req) throws Refusal, RepositoryException {
        if (!permissions.get().hasPermission(Map.of("api", API))) {
            throw new Refusal(HttpServletResponse.SC_FORBIDDEN, FORBIDDEN, "not in the security-filter scope");
        }
        if (req.getHeader("X-Requested-With") == null) {
            throw new Refusal(HttpServletResponse.SC_FORBIDDEN, "header", "no X-Requested-With");
        }
        if (!isJson(req.getContentType())) {
            throw new Refusal(HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE, "media-type", "not application/json");
        }
        DraftService drafts = service.get();
        DraftSettings settings = drafts.settings();
        if (settings.savesPerMinute() <= 0) {
            throw new Refusal(HttpServletResponse.SC_NOT_FOUND, "off", "savesPerMinute is 0");
        }
        JSONObject body = body(req, settings);
        String op = body.optString(OP, "");
        if (!OPS.contains(op)) {
            throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, INVALID, "unknown op");
        }
        String address = req.getRemoteAddr();
        boolean allowed = "load".equals(op) ? drafts.allowLoad(address) : drafts.allowSave(address);
        if (!allowed) {
            throw new Refusal(TOO_MANY, RATE_LIMIT, "address over its per-minute budget");
        }
        Caller caller = caller();
        Target target = target(body.optString(FORM_ID, ""), caller, body.optString("lang", ""));
        if (!"load".equals(op) && !target.server()) {
            throw new Refusal(HttpServletResponse.SC_NOT_FOUND, NOT_FOUND, "server drafts are off on this form");
        }
        return switch (op) {
            case "load" -> load(req, body, caller, target, settings);
            case "save" -> save(req, body, caller, target, settings);
            case "delete" -> delete(body, caller, target);
            case "mail" -> mail(req, body, caller, target, settings);
            default -> throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, INVALID, "unknown op");
        };
    }

    private JSONObject load(HttpServletRequest req, JSONObject body, Caller caller, Target target, DraftSettings settings) throws RepositoryException {
        JSONObject out = new JSONObject().put(SIGNED_IN, !caller.guest())
                .put("owner", ownerOf(caller))
                .put("canSave", target.server() && (!caller.guest() || target.guests()))
                // read at each load, not at render: the page HTML is cached and the operator may set the origin later
                .put("email", settings.emailEnabled()
                        && ResumeLink.originFor(settings.resumeLinkOrigin(), req.getServerName()).isPresent())
                .put("retentionDays", settings.retentionDays());
        Optional<String> key = target.server() ? keyOf(caller, target, body.optString(TOKEN, ""), false) : Optional.empty();
        if (key.isPresent()) {
            Optional<DraftStore.Draft> draft = store.get().find(target.siteKey(), key.get())
                    .filter(found -> target.formId().equals(found.formId()))
                    .filter(found -> !expired(found, settings));
            draft.ifPresent(found -> out.put("draft", new JSONObject().put("values", onlyDeclared(found.values(), target.fields()))
                    .put(SAVED_AT, found.savedAt().toString())));
        }
        return out;
    }

    /**
     * Who the answers kept in the browser belong to: a hash of the signed-in user, or {@code guest}. The page script keys
     * its local entries on it, so on a shared browser one visitor never reads another's answers. The hash is salted with
     * a fixed label only: it names a user to the same user, it is not a secret.
     */
    private static String ownerOf(Caller caller) {
        return caller.guest() ? "guest" : DraftToken.sha256Hex("owner:user:" + caller.userKey());
    }

    /** The answers of a stored draft that the form still declares: a field removed or made sensitive since is not served. */
    private static JSONObject onlyDeclared(JSONObject values, Set<String> declared) {
        JSONObject kept = new JSONObject();
        for (String name : values.keySet()) {
            if (declared.contains(name)) {
                kept.put(name, values.get(name));
            }
        }
        return kept;
    }

    private JSONObject save(HttpServletRequest req, JSONObject body, Caller caller, Target target, DraftSettings settings)
            throws Refusal, RepositoryException {
        if (caller.guest() && !target.guests()) {
            throw new Refusal(HttpServletResponse.SC_FORBIDDEN, GUESTS_OFF, "guest drafts are off on this form");
        }
        DraftFilter.Verdict verdict = DraftFilter.apply(body.opt("values"), target.fields(), settings);
        if (!verdict.isAccepted()) {
            throw new Refusal(verdict.status(), verdict.status() == HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE ? TOO_LARGE : INVALID, verdict.reason());
        }
        String token = null;
        String previousKey = null;
        String key;
        if (caller.guest()) {
            previousKey = ownedKey(target, body.optString(TOKEN, ""));
            if (previousKey == null) {
                admitNewGuestDraft(req, target, settings);
            }
            // a new secret on every save: the token the visitor arrived with is retired, whoever handed it to them
            token = DraftToken.generate();
            key = DraftToken.key(token);
        } else {
            key = DraftToken.userKey(caller.userKey(), target.formId());
        }
        Instant now = Instant.now();
        store.get().save(target.siteKey(), key, new DraftStore.Draft(target.formId(), caller.guest() ? "guest" : "user",
                verdict.values(), now));
        if (previousKey != null) {
            store.get().delete(target.siteKey(), previousKey);
        }
        JSONObject out = new JSONObject().put("saved", true).put(SAVED_AT, now.toString()).put(SIGNED_IN, !caller.guest())
                .put("retentionDays", settings.retentionDays());
        return token == null ? out : out.put(TOKEN, token);
    }

    /** Refuses a new guest draft over the per-address budget (429) or when the form already holds its cap (503). */
    private void admitNewGuestDraft(HttpServletRequest req, Target target, DraftSettings settings)
            throws Refusal, RepositoryException {
        if (!service.get().allowNewGuestDraft(req.getRemoteAddr())) {
            throw new Refusal(TOO_MANY, RATE_LIMIT, "address over its new-draft budget");
        }
        if (store.get().count(target.siteKey(), target.formId(), settings.maxDraftsPerForm(), retentionStart(settings)) >= settings.maxDraftsPerForm()) {
            throw new Refusal(HttpServletResponse.SC_SERVICE_UNAVAILABLE, "full", "the form holds maxDraftsPerForm drafts");
        }
    }

    /** The key of the guest draft this token opens on this form, or {@code null} when the token is none of this form's. */
    private String ownedKey(Target target, String token) throws RepositoryException {
        if (!DraftToken.isWellFormed(token)) {
            return null;
        }
        String key = DraftToken.key(token);
        return ownsDraft(target, key) ? key : null;
    }

    private JSONObject delete(JSONObject body, Caller caller, Target target) throws RepositoryException {
        // the draft must belong to this form: a token of another form's draft deletes nothing here
        Optional<String> key = keyOf(caller, target, body.optString(TOKEN, ""), true);
        boolean deleted = key.isPresent() && ownsDraft(target, key.get()) && store.get().delete(target.siteKey(), key.get());
        return new JSONObject().put("deleted", deleted);
    }

    private JSONObject mail(HttpServletRequest req, JSONObject body, Caller caller, Target target, DraftSettings settings)
            throws Refusal, RepositoryException {
        if (!caller.guest()) {
            throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, INVALID, "a signed-in visitor has no resume link");
        }
        if (!target.guests()) {
            throw new Refusal(HttpServletResponse.SC_FORBIDDEN, GUESTS_OFF, "guest drafts are off on this form");
        }
        if (!settings.emailEnabled()) {
            throw new Refusal(HttpServletResponse.SC_NOT_FOUND, "off", "no resumeLinkOrigin is configured, or the e-mail budgets are 0");
        }
        // the server name PageResolver checks the page path against: the link cannot name a host other than the page's
        Optional<String> origin = ResumeLink.originFor(settings.resumeLinkOrigin(), req.getServerName());
        if (origin.isEmpty()) {
            throw new Refusal(HttpServletResponse.SC_NOT_FOUND, "off", "no resumeLinkOrigin has the host " + req.getServerName());
        }
        String token = body.optString(TOKEN, "");
        if (!DraftToken.isWellFormed(token) || !ownsDraft(target, DraftToken.key(token))) {
            throw new Refusal(HttpServletResponse.SC_NOT_FOUND, NOT_FOUND, "no draft behind this token");
        }
        Optional<String> to = EmailAddress.parse(body.optString("email", ""));
        if (to.isEmpty()) {
            throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, INVALID, "address rejected");
        }
        Optional<String> path = PageResolver.resolve(req, body.optString("path", ""), target.formId(), target.siteKey());
        if (path.isEmpty()) {
            throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, INVALID, "the page is not a page of the form's site that shows the form");
        }
        DraftMailer sender = mailer.get();
        if (!sender.isAvailable()) {
            throw new Refusal(HttpServletResponse.SC_SERVICE_UNAVAILABLE, UNAVAILABLE, "the mail service is off");
        }
        HttpSession session = req.getSession(false);
        String sessionKey = DraftToken.sha256Hex(session == null ? "address:" + req.getRemoteAddr() : "session:" + session.getId());
        String recipientKey = DraftToken.sha256Hex(EmailAddress.normalized(to.get()));
        if (!service.get().allowEmail(req.getRemoteAddr(), sessionKey, recipientKey)) {
            throw new Refusal(TOO_MANY, RATE_LIMIT, "an e-mail budget is spent");
        }
        Locale locale = localeOf(body.optString("lang", ""), Locale.ENGLISH);
        String link = ResumeLink.build(origin.get(), path.get(), token);
        String text = Texts.fill(Texts.of(locale, "mail.body"),
                Map.of("link", link, "days", String.valueOf(settings.retentionDays())));
        if (!sender.send(to.get(), Texts.of(locale, "mail.subject"), text)) {
            throw new Refusal(HttpServletResponse.SC_SERVICE_UNAVAILABLE, UNAVAILABLE, "the mail service refused the message");
        }
        return new JSONObject().put("sent", true);
    }

    /** The draft key a load or a delete reads: the user's, or the one of a well-formed token; empty when there is none. */
    private static Optional<String> keyOf(Caller caller, Target target, String token, boolean forDelete) {
        if (!caller.guest()) {
            return Optional.of(DraftToken.userKey(caller.userKey(), target.formId()));
        }
        if (!target.guests() && !forDelete) {
            return Optional.empty();
        }
        return DraftToken.isWellFormed(token) ? Optional.of(DraftToken.key(token)) : Optional.empty();
    }

    /** Whether a draft with that key exists, is not expired and belongs to the form (a token of another form's draft opens nothing here). */
    private boolean ownsDraft(Target target, String key) throws RepositoryException {
        return store.get().find(target.siteKey(), key).filter(found -> target.formId().equals(found.formId()))
                .filter(found -> !expired(found, service.get().settings())).isPresent();
    }

    private static Instant retentionStart(DraftSettings settings) {
        return Instant.now().minus(Duration.ofDays(settings.retentionDays()));
    }

    private static boolean expired(DraftStore.Draft draft, DraftSettings settings) {
        return draft.savedAt().plus(Duration.ofDays(settings.retentionDays())).isBefore(Instant.now());
    }

    /** The caller of the current request; a seam the tests replace. */
    Caller caller() {
        JahiaUser user = JCRSessionFactory.getInstance().getCurrentUser();
        boolean guest = user == null || JahiaUserManagerService.isGuest(user);
        return new Caller(guest, guest ? "" : user.getUserKey());
    }

    /**
     * The form, read through the caller's own live session in the page's language: the validated {@code lang} of the
     * request, else the default language of the form's site.
     */
    Target target(String formId, Caller caller, String lang) throws Refusal, RepositoryException {
        try {
            UUID.fromString(formId);
        } catch (IllegalArgumentException e) {
            throw new Refusal(HttpServletResponse.SC_BAD_REQUEST, INVALID, "formId is not a UUID");
        }
        JCRNodeWrapper form = readForm(formId, localeOf(lang, null));
        if (!form.isNodeType(MIXIN_ROOT) || !form.isNodeType(MIXIN)
                || !form.getResolveSite().getInstalledModulesWithAllDependencies().contains(MODULE)) {
            throw new Refusal(HttpServletResponse.SC_NOT_FOUND, NOT_FOUND, "drafts are not on for this form");
        }
        boolean server = flag(form, "serverDrafts");
        if (!server && !flag(form, "browserDrafts")) {
            throw new Refusal(HttpServletResponse.SC_NOT_FOUND, NOT_FOUND, "drafts are off on this form");
        }
        if (form.isNodeType("fmdbmix:authenticatedOnlyForm") && caller.guest()) {
            throw new Refusal(HttpServletResponse.SC_UNAUTHORIZED, "unauthorized", "the form is for signed-in visitors");
        }
        return new Target(formId, form.getResolveSite().getSiteKey(), server, flag(form, "guestDrafts"), FormFields.draftable(form));
    }

    private static JCRNodeWrapper readForm(String formId, Locale requested) throws Refusal, RepositoryException {
        JCRSessionFactory sessions = JCRSessionFactory.getInstance();
        try {
            Locale locale = requested == null ? Locale.ENGLISH : requested;
            JCRNodeWrapper form = sessions.getCurrentUserSession(DraftStore.LIVE, locale).getNodeByIdentifier(formId);
            if (requested == null) {
                String language = form.getResolveSite().getDefaultLanguage();
                if (language != null && !language.isEmpty()) {
                    return sessions.getCurrentUserSession(DraftStore.LIVE, LanguageCodeConverters.languageCodeToLocale(language))
                            .getNodeByIdentifier(formId);
                }
            }
            return form;
        } catch (ItemNotFoundException e) {
            throw new Refusal(HttpServletResponse.SC_NOT_FOUND, NOT_FOUND, "no such form for this visitor");
        }
    }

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

    /** The JSON body, read up to twice the draft cap plus the envelope; anything longer is refused unread (413). */
    private static JSONObject body(HttpServletRequest req, DraftSettings settings) throws Refusal {
        int limit = 2 * settings.maxDraftBytes() + BODY_OVERHEAD_CHARS;
        StringBuilder text = new StringBuilder();
        try {
            req.setCharacterEncoding(StandardCharsets.UTF_8.name());
            try (Reader reader = req.getReader()) {
                char[] buffer = new char[2048];
                int read;
                while ((read = reader.read(buffer)) >= 0) {
                    text.append(buffer, 0, read);
                    if (text.length() > limit) {
                        throw new Refusal(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, TOO_LARGE, "the body exceeds " + limit);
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
            log.debug("[formidable-drafts] The browser went away before the answer: {}", e.getMessage());
        }
    }
}
