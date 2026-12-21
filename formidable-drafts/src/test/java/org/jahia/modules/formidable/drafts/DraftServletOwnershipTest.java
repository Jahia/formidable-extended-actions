package org.jahia.modules.formidable.drafts;

import org.jahia.services.securityfilter.PermissionService;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which draft a token or a signed-in visitor may read, replace, delete and mail, with an in-memory store. */
class DraftServletOwnershipTest {

    private static final String FORM = "11111111-1111-1111-1111-111111111111";
    private static final String OTHER_FORM = "22222222-2222-2222-2222-222222222222";
    private static final String SITE = "site";

    /** Keeps drafts in a map and counts like the real store: the drafts saved at or after {@code notBefore}. */
    static final class FakeStore extends DraftStore {
        final Map<String, Draft> drafts = new HashMap<>();
        final List<String> deleted = new ArrayList<>();

        @Override
        public void save(String siteKey, String key, Draft draft) {
            drafts.put(key, draft);
        }

        @Override
        public java.util.Optional<Draft> find(String siteKey, String key) {
            return java.util.Optional.ofNullable(drafts.get(key));
        }

        @Override
        public boolean delete(String siteKey, String key) {
            deleted.add(key);
            return drafts.remove(key) != null;
        }

        final Map<String, Map<String, StoredFile>> files = new HashMap<>();

        @Override
        public List<StoredFile> files(String siteKey, String key) {
            return new ArrayList<>(files.getOrDefault(key, Map.of()).values());
        }

        @Override
        public void retainFiles(String siteKey, String key, Set<String> keptFields) {
            files.getOrDefault(key, new HashMap<>()).values().removeIf(f -> !keptFields.contains(f.field()));
        }

        @Override
        public FileOutcome saveFile(String siteKey, String key, StoredFile file, java.io.InputStream data, int maxFiles, long maxBytes) {
            if (!drafts.containsKey(key)) {
                return FileOutcome.NO_DRAFT;
            }
            Map<String, StoredFile> held = files.computeIfAbsent(key, k -> new HashMap<>());
            String name = fileNodeName(file.field(), file.position());
            if (!held.containsKey(name) && held.size() >= maxFiles) {
                return FileOutcome.TOO_MANY;
            }
            held.put(name, file);
            return FileOutcome.SAVED;
        }

        @Override
        public int count(String siteKey, String formId, int limit, Instant notBefore) {
            long n = drafts.values().stream().filter(d -> d.formId().equals(formId) && !d.savedAt().isBefore(notBefore)).count();
            return (int) Math.min(n, limit);
        }
    }

    private static final class Exchange {
        int status;
        final StringWriter body = new StringWriter();

        JSONObject json() {
            return new JSONObject(body.toString());
        }
    }

    private static DraftsConfig config(Map<String, Object> overrides) {
        return (DraftsConfig) Proxy.newProxyInstance(DraftsConfig.class.getClassLoader(), new Class<?>[]{DraftsConfig.class},
                (proxy, method, args) -> overrides.containsKey(method.getName()) ? overrides.get(method.getName()) : method.getDefaultValue());
    }

    private static DraftServlet servlet(FakeStore store, DraftServlet.Caller caller, boolean guestDrafts, Map<String, Object> settings) {
        DraftService service = new DraftService();
        service.apply(config(settings));
        DraftServlet servlet = new DraftServlet() {
            @Override
            DraftServlet.Caller caller() {
                return caller;
            }

            @Override
            DraftServlet.Target target(String formId, DraftServlet.Caller who, String lang) {
                return new DraftServlet.Target(formId, SITE, true, guestDrafts, Set.of("name", "email"));
            }
        };
        servlet.setService(service);
        servlet.setStore(store);
        servlet.setPermissions((PermissionService) Proxy.newProxyInstance(PermissionService.class.getClassLoader(),
                new Class<?>[]{PermissionService.class}, (proxy, method, args) -> "hasPermission".equals(method.getName()) ? true : null));
        return servlet;
    }

    private static Exchange post(DraftServlet servlet, String serverName, JSONObject body) {
        HttpServletRequest req = (HttpServletRequest) Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(),
                new Class<?>[]{HttpServletRequest.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getHeader" -> "X-Requested-With".equals(args[0]) ? "XMLHttpRequest" : null;
                    case "getContentType" -> "application/json";
                    case "getReader" -> new java.io.BufferedReader(new StringReader(body.toString()));
                    case "getRemoteAddr" -> "203.0.113.7";
                    case "getServerName" -> serverName;
                    default -> null;
                });
        Exchange exchange = new Exchange();
        HttpServletResponse resp = (HttpServletResponse) Proxy.newProxyInstance(HttpServletResponse.class.getClassLoader(),
                new Class<?>[]{HttpServletResponse.class}, (proxy, method, args) -> {
                    if ("setStatus".equals(method.getName())) {
                        exchange.status = (Integer) args[0];
                    } else if ("getWriter".equals(method.getName())) {
                        return new PrintWriter(exchange.body, true);
                    }
                    return null;
                });
        servlet.doPost(req, resp);
        return exchange;
    }

    private static final DraftServlet.Caller GUEST = new DraftServlet.Caller(true, "");
    private static final DraftServlet.Caller USER = new DraftServlet.Caller(false, "/users/alice");

    private static JSONObject op(String op, String formId, String token) {
        JSONObject body = new JSONObject().put("op", op).put("formId", formId);
        return token == null ? body : body.put("token", token);
    }

    private static String store(FakeStore store, String formId, Instant savedAt, JSONObject values) {
        String token = DraftToken.generate();
        store.drafts.put(DraftToken.key(token), new DraftStore.Draft(formId, "guest", values, savedAt));
        return token;
    }

    @Test
    void aTokenOfAnotherFormsDraftOpensNothingOnLoad() {
        FakeStore store = new FakeStore();
        String token = store(store, OTHER_FORM, Instant.now(), new JSONObject().put("name", "x"));
        Exchange answer = post(servlet(store, GUEST, true, Map.of()), "a.example", op("load", FORM, token));
        assertEquals(200, answer.status);
        assertFalse(answer.json().has("draft"));
    }

    @Test
    void aTokenOfThisFormsDraftIsServed() {
        FakeStore store = new FakeStore();
        String token = store(store, FORM, Instant.now(), new JSONObject().put("name", "x"));
        Exchange answer = post(servlet(store, GUEST, true, Map.of()), "a.example", op("load", FORM, token));
        assertEquals("x", answer.json().getJSONObject("draft").getJSONObject("values").getString("name"));
    }

    @Test
    void anExpiredDraftIsNotServed() {
        FakeStore store = new FakeStore();
        String token = store(store, FORM, Instant.now().minus(Duration.ofDays(40)), new JSONObject().put("name", "x"));
        assertFalse(post(servlet(store, GUEST, true, Map.of()), "a.example", op("load", FORM, token)).json().has("draft"));
    }

    @Test
    void anAnswerTheFormNoLongerDeclaresIsNotServed() {
        FakeStore store = new FakeStore();
        String token = store(store, FORM, Instant.now(), new JSONObject().put("name", "x").put("removed", "secret"));
        JSONObject values = post(servlet(store, GUEST, true, Map.of()), "a.example", op("load", FORM, token))
                .json().getJSONObject("draft").getJSONObject("values");
        assertTrue(values.has("name"));
        assertFalse(values.has("removed"));
    }

    @Test
    void aTokenOfAnotherFormsDraftDeletesNothing() {
        FakeStore store = new FakeStore();
        String token = store(store, OTHER_FORM, Instant.now(), new JSONObject());
        Exchange answer = post(servlet(store, GUEST, true, Map.of()), "a.example", op("delete", FORM, token));
        assertFalse(answer.json().getBoolean("deleted"));
        assertTrue(store.deleted.isEmpty());
        assertTrue(store.drafts.containsKey(DraftToken.key(token)));
    }

    @Test
    void aTokenOfThisFormsDraftDeletesIt() {
        FakeStore store = new FakeStore();
        String token = store(store, FORM, Instant.now(), new JSONObject());
        assertTrue(post(servlet(store, GUEST, true, Map.of()), "a.example", op("delete", FORM, token)).json().getBoolean("deleted"));
        assertTrue(store.drafts.isEmpty());
    }

    @Test
    void anExpiredButUnpurgedDraftIsNotOwned() {
        FakeStore store = new FakeStore();
        String token = store(store, FORM, Instant.now().minus(Duration.ofDays(40)), new JSONObject());
        assertFalse(post(servlet(store, GUEST, true, Map.of()), "a.example", op("delete", FORM, token)).json().getBoolean("deleted"));
        assertTrue(store.deleted.isEmpty());
        Exchange mail = post(servlet(store, GUEST, true, Map.of("resumeLinkOrigin", "https://a.example")), "a.example",
                op("mail", FORM, token).put("email", "bob@example.com").put("path", "/p"));
        assertEquals(404, mail.status);
        assertEquals("not-found", mail.json().getString("error"));
    }

    @Test
    void aTokenOfAnotherFormsDraftIsNotMailed() {
        FakeStore store = new FakeStore();
        String token = store(store, OTHER_FORM, Instant.now(), new JSONObject());
        Exchange mail = post(servlet(store, GUEST, true, Map.of("resumeLinkOrigin", "https://a.example")), "a.example",
                op("mail", FORM, token).put("email", "bob@example.com").put("path", "/p"));
        assertEquals(404, mail.status);
        assertEquals("not-found", mail.json().getString("error"));
    }

    @Test
    void aGuestSaveRotatesTheTokenAndDeletesThePreviousKey() {
        FakeStore store = new FakeStore();
        String token = store(store, FORM, Instant.now(), new JSONObject().put("name", "old"));
        Exchange answer = post(servlet(store, GUEST, true, Map.of()), "a.example",
                op("save", FORM, token).put("values", new JSONObject().put("name", "new")));
        assertEquals(200, answer.status);
        String fresh = answer.json().getString("token");
        assertNotEquals(token, fresh);
        assertFalse(store.drafts.containsKey(DraftToken.key(token)));
        assertEquals("new", store.drafts.get(DraftToken.key(fresh)).values().getString("name"));
        assertEquals(1, store.drafts.size());
    }

    @Test
    void aGuestSaveWithAnotherFormsTokenKeepsThatDraft() {
        FakeStore store = new FakeStore();
        String token = store(store, OTHER_FORM, Instant.now(), new JSONObject());
        post(servlet(store, GUEST, true, Map.of()), "a.example", op("save", FORM, token).put("values", new JSONObject().put("name", "n")));
        assertTrue(store.drafts.containsKey(DraftToken.key(token)));
        assertEquals(2, store.drafts.size());
    }

    @Test
    void aGuestSaveIsRefusedWhenGuestDraftsAreOff() {
        FakeStore store = new FakeStore();
        Exchange answer = post(servlet(store, GUEST, false, Map.of()), "a.example",
                op("save", FORM, null).put("values", new JSONObject().put("name", "n")));
        assertEquals(403, answer.status);
        assertEquals("guests", answer.json().getString("error"));
        assertTrue(store.drafts.isEmpty());
    }

    @Test
    void aSignedInSaveKeepsItsOwnKeyAndReturnsNoToken() {
        FakeStore store = new FakeStore();
        Exchange answer = post(servlet(store, USER, false, Map.of()), "a.example",
                op("save", FORM, null).put("values", new JSONObject().put("name", "n")));
        assertEquals(200, answer.status);
        assertFalse(answer.json().has("token"));
        assertTrue(store.drafts.containsKey(DraftToken.userKey(USER.userKey(), FORM)));
    }

    @Test
    void anExpiredDraftDoesNotCountAgainstTheFormsCap() {
        FakeStore store = new FakeStore();
        store(store, FORM, Instant.now().minus(Duration.ofDays(40)), new JSONObject());
        Exchange answer = post(servlet(store, GUEST, true, Map.of("maxDraftsPerForm", 1)), "a.example",
                op("save", FORM, null).put("values", new JSONObject().put("name", "n")));
        assertEquals(200, answer.status);
    }

    @Test
    void aLiveDraftCountsAgainstTheFormsCap() {
        FakeStore store = new FakeStore();
        store(store, FORM, Instant.now(), new JSONObject());
        Exchange answer = post(servlet(store, GUEST, true, Map.of("maxDraftsPerForm", 1)), "a.example",
                op("save", FORM, null).put("values", new JSONObject().put("name", "n")));
        assertEquals(503, answer.status);
    }

    @Test
    void theMailIsRefusedOnAHostNoConfiguredOriginServes() {
        FakeStore store = new FakeStore();
        String token = store(store, FORM, Instant.now(), new JSONObject());
        JSONObject body = op("mail", FORM, token).put("email", "bob@example.com").put("path", "/p");
        Map<String, Object> origins = Map.of("resumeLinkOrigin", "https://a.example, https://b.example");
        Exchange other = post(servlet(store, GUEST, true, origins), "c.example", body);
        assertEquals(404, other.status);
        assertEquals("off", other.json().getString("error"));
    }

    @Test
    void theMailGoesOnWhenAConfiguredOriginServesTheHost() {
        FakeStore store = new FakeStore();
        String token = store(store, OTHER_FORM, Instant.now(), new JSONObject());
        JSONObject body = op("mail", FORM, token).put("email", "bob@example.com").put("path", "/p");
        Exchange served = post(servlet(store, GUEST, true, Map.of("resumeLinkOrigin", "https://a.example, https://b.example")), "B.example", body);
        assertEquals("not-found", served.json().getString("error"));
    }

    @Test
    void loadOffersTheEmailOnlyOnAHostAConfiguredOriginServes() {
        Map<String, Object> origins = Map.of("resumeLinkOrigin", "https://a.example,https://b.example");
        DraftServlet servlet = servlet(new FakeStore(), GUEST, true, origins);
        assertTrue(post(servlet, "b.example", op("load", FORM, null)).json().getBoolean("email"));
        assertFalse(post(servlet, "c.example", op("load", FORM, null)).json().getBoolean("email"));
        assertFalse(post(servlet(new FakeStore(), GUEST, true, Map.of()), "a.example", op("load", FORM, null)).json().getBoolean("email"));
    }
}
