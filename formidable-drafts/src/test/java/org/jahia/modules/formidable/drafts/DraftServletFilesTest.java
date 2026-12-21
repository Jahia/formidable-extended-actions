package org.jahia.modules.formidable.drafts;

import org.jahia.services.securityfilter.PermissionService;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who may store and read back the attachments of a draft, with an in-memory store. */
class DraftServletFilesTest {

    private static final String FORM = "11111111-1111-1111-1111-111111111111";
    private static final DraftServlet.Caller GUEST = new DraftServlet.Caller(true, "");
    private static final DraftServlet.Caller USER = new DraftServlet.Caller(false, "/users/alice");

    private static final class Exchange {
        int status;
        final StringWriter body = new StringWriter();

        JSONObject json() {
            return new JSONObject(body.toString());
        }
    }

    private static DraftServlet servlet(DraftServletOwnershipTest.FakeStore store, DraftServlet.Caller caller, Map<String, Object> settings) {
        DraftService service = new DraftService();
        service.apply((DraftsConfig) Proxy.newProxyInstance(DraftsConfig.class.getClassLoader(), new Class<?>[]{DraftsConfig.class},
                (proxy, method, args) -> settings.containsKey(method.getName()) ? settings.get(method.getName()) : method.getDefaultValue()));
        DraftServlet servlet = new DraftServlet() {
            @Override
            DraftServlet.Caller caller() {
                return caller;
            }

            @Override
            DraftServlet.Target target(String formId, DraftServlet.Caller who, String lang) {
                return new DraftServlet.Target(formId, "site", true, true, Set.of("name"), Set.of("passport"));
            }
        };
        servlet.setService(service);
        servlet.setStore(store);
        servlet.setPermissions((PermissionService) Proxy.newProxyInstance(PermissionService.class.getClassLoader(),
                new Class<?>[]{PermissionService.class}, (proxy, method, args) -> "hasPermission".equals(method.getName()) ? true : null));
        return servlet;
    }

    private static Exchange exchange(DraftServlet servlet, String contentType, Map<String, String> headers, long length, String json) {
        Map<String, String> all = new HashMap<>(headers);
        all.put("X-Requested-With", "XMLHttpRequest");
        HttpServletRequest req = (HttpServletRequest) Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(),
                new Class<?>[]{HttpServletRequest.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getHeader" -> all.get((String) args[0]);
                    case "getContentType" -> contentType;
                    case "getContentLengthLong" -> length;
                    case "getReader" -> new java.io.BufferedReader(new StringReader(json));
                    case "getRemoteAddr" -> "203.0.113.7";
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

    private static Exchange json(DraftServlet servlet, JSONObject body) {
        return exchange(servlet, "application/json", Map.of(), -1, body.put("formId", FORM).toString());
    }

    private static Exchange upload(DraftServlet servlet, String field, String position, long length) {
        return exchange(servlet, "application/octet-stream", Map.of("X-Fmdbdr-Form", FORM, "X-Fmdbdr-Field", field,
                "X-Fmdbdr-Position", position, "X-Fmdbdr-Name", "scan.pdf", "X-Fmdbdr-Type", "application/pdf"), length, "");
    }

    private static JSONObject save(JSONArray keep) {
        JSONObject body = new JSONObject().put("op", "save").put("values", new JSONObject().put("name", "Alice"));
        return keep == null ? body : body.put("keepFiles", keep);
    }

    @Test
    void aGuestCanNeitherStoreNorBeOfferedAttachments() {
        DraftServletOwnershipTest.FakeStore store = new DraftServletOwnershipTest.FakeStore();
        DraftServlet servlet = servlet(store, GUEST, Map.of());
        assertFalse(json(servlet, new JSONObject().put("op", "load")).json().getBoolean("files"));
        assertEquals(401, upload(servlet, "passport", "0", 10).status);
        assertTrue(store.files.isEmpty());
    }

    @Test
    void anAttachmentNeedsTheDraftFirst() {
        DraftServlet servlet = servlet(new DraftServletOwnershipTest.FakeStore(), USER, Map.of());
        assertEquals(404, upload(servlet, "passport", "0", 10).status);
    }

    @Test
    void aSavedAttachmentIsListedOnLoad() {
        DraftServletOwnershipTest.FakeStore store = new DraftServletOwnershipTest.FakeStore();
        DraftServlet servlet = servlet(store, USER, Map.of());
        Exchange saved = json(servlet, save(null));
        assertEquals(200, saved.status);
        assertTrue(saved.json().getBoolean("files"));
        assertEquals(200, upload(servlet, "passport", "0", 10).status);
        JSONObject load = json(servlet, new JSONObject().put("op", "load")).json();
        assertTrue(load.getBoolean("files"));
        JSONArray files = load.getJSONObject("draft").getJSONArray("files");
        assertEquals(1, files.length());
        assertEquals("passport", files.getJSONObject(0).getString("field"));
        assertEquals("scan.pdf", files.getJSONObject(0).getString("name"));
    }

    @Test
    void onlyAFileFieldOfTheFormAtAPositionInRangeIsAccepted() {
        DraftServletOwnershipTest.FakeStore store = new DraftServletOwnershipTest.FakeStore();
        DraftServlet servlet = servlet(store, USER, Map.of("maxDraftFiles", 2));
        json(servlet, save(null));
        assertEquals(400, upload(servlet, "name", "0", 10).status);
        assertEquals(400, upload(servlet, "passport", "2", 10).status);
        assertEquals(400, upload(servlet, "passport", "-1", 10).status);
        assertEquals(400, upload(servlet, "passport", "x", 10).status);
        assertEquals(413, upload(servlet, "passport", "0", 20_000_000).status);
        assertTrue(store.files.isEmpty());
    }

    @Test
    void aSaveKeepsOnlyTheAttachmentsOfTheFieldsItNames() {
        DraftServletOwnershipTest.FakeStore store = new DraftServletOwnershipTest.FakeStore();
        DraftServlet servlet = servlet(store, USER, Map.of());
        json(servlet, save(null));
        upload(servlet, "passport", "0", 10);
        json(servlet, save(new JSONArray().put("passport").put("name")));
        assertEquals(1, json(servlet, new JSONObject().put("op", "load")).json().getJSONObject("draft").getJSONArray("files").length());
        json(servlet, save(new JSONArray()));
        assertEquals(0, json(servlet, new JSONObject().put("op", "load")).json().getJSONObject("draft").getJSONArray("files").length());
    }

    @Test
    void attachmentsCanBeSwitchedOff() {
        DraftServletOwnershipTest.FakeStore store = new DraftServletOwnershipTest.FakeStore();
        DraftServlet servlet = servlet(store, USER, Map.of("maxDraftFiles", 0));
        assertFalse(json(servlet, save(null)).json().getBoolean("files"));
        assertEquals(404, upload(servlet, "passport", "0", 10).status);
        assertEquals(404, json(servlet, new JSONObject().put("op", "file").put("field", "passport").put("position", 0)).status);
    }

    @Test
    void anUploadStillNeedsTheCustomHeaderAndTheScope() {
        assertTrue(DraftServlet.isMediaType("application/octet-stream", "application/octet-stream"));
        assertFalse(DraftServlet.isMediaType("application/octet-streamx", "application/octet-stream"));
        assertEquals(-1, DraftServlet.positionOf("1000"));
        assertEquals(3, DraftServlet.positionOf("3"));
    }
}
