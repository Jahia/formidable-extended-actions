package org.jahia.modules.formidable.offline;

import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.securityfilter.PermissionService;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OfflineServletTest {

    /** What a forged request looks like to the servlet, and what it answered. */
    private static final class Exchange {
        int status;
        final StringWriter body = new StringWriter();
        String allow;
        String cacheControl;
    }

    private static OfflineServlet servlet(boolean inScope, OfflineService service) {
        OfflineServlet servlet = new OfflineServlet();
        servlet.setService(service);
        servlet.setPermissions((PermissionService) Proxy.newProxyInstance(PermissionService.class.getClassLoader(),
                new Class<?>[]{PermissionService.class}, (proxy, method, args) -> "hasPermission".equals(method.getName()) ? inScope : null));
        return servlet;
    }

    private static OfflineServlet servlet(boolean inScope) {
        return servlet(inScope, new OfflineService(Clock.systemUTC()));
    }

    private static HttpServletRequest request(String requestedWith, String contentType, String body) {
        return (HttpServletRequest) Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(),
                new Class<?>[]{HttpServletRequest.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getHeader" -> "X-Requested-With".equals(args[0]) ? requestedWith : null;
                    case "getContentType" -> contentType;
                    case "getReader" -> new java.io.BufferedReader(new StringReader(body));
                    case "getRemoteAddr" -> "203.0.113.7";
                    default -> null;
                });
    }

    private static HttpServletResponse response(Exchange exchange) {
        return (HttpServletResponse) Proxy.newProxyInstance(HttpServletResponse.class.getClassLoader(),
                new Class<?>[]{HttpServletResponse.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setStatus" -> exchange.status = (Integer) args[0];
                        case "setHeader" -> {
                            if ("Allow".equals(args[0])) {
                                exchange.allow = (String) args[1];
                            } else if ("Cache-Control".equals(args[0])) {
                                exchange.cacheControl = (String) args[1];
                            }
                        }
                        case "getWriter" -> {
                            return new PrintWriter(exchange.body, true);
                        }
                        default -> {
                            // content type, encoding and the other headers are not what these tests are about
                        }
                    }
                    return null;
                });
    }

    private static Exchange post(OfflineServlet servlet, String requestedWith, String contentType, String body) {
        Exchange exchange = new Exchange();
        servlet.doPost(request(requestedWith, contentType, body), response(exchange));
        return exchange;
    }

    @Test
    void aRequestOutsideTheSecurityFilterScopeIsRefused() {
        Exchange answer = post(servlet(false), "XMLHttpRequest", "application/json", "{\"op\":\"owner\"}");
        assertEquals(403, answer.status);
        assertTrue(answer.body.toString().contains("forbidden"));
    }

    @Test
    void aRequestWithoutTheCustomHeaderIsRefused() {
        Exchange answer = post(servlet(true), null, "application/json", "{\"op\":\"owner\"}");
        assertEquals(403, answer.status);
        assertTrue(answer.body.toString().contains("header"));
    }

    @Test
    void aGetIsRefusedAndWritesNothing() {
        Exchange exchange = new Exchange();
        servlet(true).doGet(request("XMLHttpRequest", null, ""), response(exchange));
        assertEquals(405, exchange.status);
        assertEquals("POST", exchange.allow);
    }

    @Test
    void aSimpleCrossSiteMediaTypeIsRefused() {
        for (String type : new String[]{"text/plain", "text/plain;application/json", "application/x-www-form-urlencoded", null}) {
            assertEquals(415, post(servlet(true), "XMLHttpRequest", type, "{\"op\":\"owner\"}").status, String.valueOf(type));
        }
    }

    @Test
    void anUnknownOpIsRefusedBeforeAnyWork() {
        for (String op : new String[]{"export", "", "OWNER", "owner; drop"}) {
            Exchange answer = post(servlet(true), "XMLHttpRequest", "application/json", "{\"op\":\"" + op + "\",\"formId\":\"x\"}");
            assertEquals(400, answer.status, op);
            assertTrue(answer.body.toString().contains("invalid"));
        }
        assertEquals(400, post(servlet(true), "XMLHttpRequest", "application/json", "{}").status);
    }

    @Test
    void aFormIdThatIsNotAUuidIsRefused() {
        assertEquals(400, post(servlet(true), "XMLHttpRequest", "application/json", "{\"op\":\"owner\",\"formId\":\"../../x\"}").status);
    }

    @Test
    void aBodyThatIsNotAJsonObjectIsRefusedAndAnOversizeOneUnread() {
        assertEquals(400, post(servlet(true), "XMLHttpRequest", "application/json", "not json").status);
        assertEquals(413, post(servlet(true), "XMLHttpRequest", "application/json", "{\"op\":\"owner\",\"x\":\"" + "a".repeat(5000) + "\"}").status);
    }

    @Test
    void theEndpointCanBeSwitchedOffAndIsRateLimited() {
        OfflineService off = new OfflineService(Clock.systemUTC());
        off.apply(config(0));
        assertEquals(404, post(servlet(true, off), "XMLHttpRequest", "application/json", "{\"op\":\"owner\"}").status);
        OfflineService one = new OfflineService(Clock.systemUTC());
        one.apply(config(1));
        OfflineServlet servlet = servlet(true, one);
        assertEquals(400, post(servlet, "XMLHttpRequest", "application/json", "{\"op\":\"owner\",\"formId\":\"x\"}").status);
        assertEquals(429, post(servlet, "XMLHttpRequest", "application/json", "{\"op\":\"owner\",\"formId\":\"x\"}").status);
    }

    @Test
    void theBudgetIsCheckedBeforeTheBodyIsRead() {
        OfflineService one = new OfflineService(Clock.systemUTC());
        one.apply(config(1));
        OfflineServlet servlet = servlet(true, one);
        String oversize = "{\"op\":\"owner\",\"x\":\"" + "a".repeat(5000) + "\"}";
        assertEquals(413, post(servlet, "XMLHttpRequest", "application/json", oversize).status);
        assertEquals(429, post(servlet, "XMLHttpRequest", "application/json", oversize).status, "over its budget: refused 429 before the 413");
    }

    @Test
    void withNoLanguageTheFormIsReadInTheLanguageOfItsSite() {
        assertEquals(Locale.ENGLISH, OfflineServlet.fallbackLocale(null));
        assertEquals(Locale.ENGLISH, OfflineServlet.fallbackLocale(""));
        assertEquals(Locale.ENGLISH, OfflineServlet.fallbackLocale("../x"));
        assertEquals("fr", OfflineServlet.fallbackLocale("fr").toString());
        assertEquals("zh_CN", OfflineServlet.fallbackLocale("zh_CN").toString());
    }

    @Test
    void anErrorAnswerCarriesNothingButItsCodeAndIsNeverCached() {
        Exchange answer = post(servlet(true), "XMLHttpRequest", "application/json", "{\"op\":\"nope\",\"token\":\"secret-token\"}");
        assertEquals("{\"error\":\"invalid\"}", answer.body.toString());
        assertFalse(answer.body.toString().contains("secret-token"));
        assertTrue(answer.cacheControl.contains("no-store"));
    }

    private static final String FORM_ID = "df5fad09-9c7e-4edd-b5e3-4b33c31af8fe";

    private static FakeNodes.Builder form(String... types) {
        return new FakeNodes.Builder("form", FORM_ID, types);
    }

    @Test
    void aSignedInPersonOnAnOfflineFormGetsAnOwnerHashAndOk() throws Exception {
        JSONObject answer = OfflineServlet.describe(form(OfflineServlet.SIGNED_IN_ONLY).build(), "/users/alice");
        assertTrue(answer.getBoolean("signedIn"));
        assertEquals(OwnerHash.of("/users/alice"), answer.getString("owner"));
        assertTrue(answer.getBoolean("enabled"));
        assertEquals("ok", answer.getString("reason"));
    }

    @Test
    void aGuestIsToldItIsAGuestAndGivenNoOwner() throws Exception {
        JSONObject answer = OfflineServlet.describe(form(OfflineServlet.SIGNED_IN_ONLY).build(), null);
        assertFalse(answer.getBoolean("signedIn"));
        assertEquals(OwnerHash.GUEST, answer.getString("owner"));
        assertTrue(answer.getBoolean("enabled"));
    }

    @Test
    void aCaptchaFormAndAGuestFormAreNotEnabledAndSayWhy() throws Exception {
        JSONObject captcha = OfflineServlet.describe(form(OfflineServlet.SIGNED_IN_ONLY, OfflineServlet.CAPTCHA).build(), "/users/alice");
        assertFalse(captcha.getBoolean("enabled"));
        assertEquals("captcha", captcha.getString("reason"));
        JSONObject guests = OfflineServlet.describe(form().build(), "/users/alice");
        assertFalse(guests.getBoolean("enabled"));
        assertEquals("guests", guests.getString("reason"));
    }

    @Test
    void aFormOfAnotherKindOrOnASiteWithoutTheModuleIsNotFound() throws Exception {
        OfflineServlet.verify(form("fmdbmix:formRoot", OfflineServlet.MIXIN).build(), true);
        for (boolean enabled : new boolean[]{true, false}) {
            JCRNodeWrapper notOffline = form("fmdbmix:formRoot").build();
            OfflineServlet.Refusal refusal = org.junit.jupiter.api.Assertions.assertThrows(OfflineServlet.Refusal.class,
                    () -> OfflineServlet.verify(notOffline, enabled));
            assertEquals(404, refusal.status);
        }
        OfflineServlet.Refusal disabled = org.junit.jupiter.api.Assertions.assertThrows(OfflineServlet.Refusal.class,
                () -> OfflineServlet.verify(form("fmdbmix:formRoot", OfflineServlet.MIXIN).build(), false));
        assertEquals(404, disabled.status);
        OfflineServlet.Refusal notAForm = org.junit.jupiter.api.Assertions.assertThrows(OfflineServlet.Refusal.class,
                () -> OfflineServlet.verify(form(OfflineServlet.MIXIN).build(), true));
        assertEquals(404, notAForm.status);
    }

    @Test
    void aSwitchOfTheMixinIsOnUnlessThePropertySaysOtherwise() throws Exception {
        assertTrue(OfflineServlet.flag(form().build(), "keepFiles"));
        assertFalse(OfflineServlet.flag(form().flag("keepFiles", false).build(), "keepFiles"));
        assertTrue(OfflineServlet.flag(form().flag("keepFiles", true).build(), "keepFiles"));
    }

    @Test
    void onlyTheExactJsonMediaTypeIsAccepted() {
        assertTrue(OfflineServlet.isJson("application/json"));
        assertTrue(OfflineServlet.isJson("application/json; charset=UTF-8"));
        assertTrue(OfflineServlet.isJson(" Application/JSON ;charset=utf-8"));
        assertFalse(OfflineServlet.isJson("application/jsonp"));
    }

    private static OfflineConfig config(int requestsPerMinute) {
        return (OfflineConfig) Proxy.newProxyInstance(OfflineConfig.class.getClassLoader(), new Class<?>[]{OfflineConfig.class},
                (proxy, method, args) -> Map.of("requestsPerMinute", requestsPerMinute).containsKey(method.getName())
                        ? requestsPerMinute : method.getDefaultValue());
    }
}
