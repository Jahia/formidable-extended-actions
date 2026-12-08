package org.jahia.modules.formidable.drafts;

import org.jahia.services.securityfilter.PermissionService;
import org.junit.jupiter.api.Test;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Proxy;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DraftServletTest {

    /** What a forged request looks like to the servlet, and what it answered. */
    private static final class Exchange {
        int status;
        final StringWriter body = new StringWriter();
        String allow;
    }

    private static DraftServlet servlet(boolean inScope) {
        DraftServlet servlet = new DraftServlet();
        servlet.setService(new DraftService());
        servlet.setPermissions((PermissionService) Proxy.newProxyInstance(PermissionService.class.getClassLoader(),
                new Class<?>[]{PermissionService.class}, (proxy, method, args) -> "hasPermission".equals(method.getName()) ? inScope : null));
        return servlet;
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

    private static Exchange post(DraftServlet servlet, String requestedWith, String contentType, String body) {
        Exchange exchange = new Exchange();
        servlet.doPost(request(requestedWith, contentType, body), response(exchange));
        return exchange;
    }

    @Test
    void aRequestOutsideTheSecurityFilterScopeIsRefused() {
        Exchange answer = post(servlet(false), "XMLHttpRequest", "application/json", "{\"op\":\"load\"}");
        assertEquals(403, answer.status);
        assertTrue(answer.body.toString().contains("forbidden"));
    }

    @Test
    void aRequestWithoutTheCustomHeaderIsRefused() {
        Exchange answer = post(servlet(true), null, "application/json", "{\"op\":\"load\"}");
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
            assertEquals(415, post(servlet(true), "XMLHttpRequest", type, "{\"op\":\"load\"}").status, String.valueOf(type));
        }
    }

    @Test
    void anUnknownOpIsRefusedBeforeAnyWork() {
        for (String op : new String[]{"export", "", "LOAD", "load; drop"}) {
            Exchange answer = post(servlet(true), "XMLHttpRequest", "application/json", "{\"op\":\"" + op + "\",\"formId\":\"x\"}");
            assertEquals(400, answer.status, op);
            assertTrue(answer.body.toString().contains("invalid"));
        }
        assertEquals(400, post(servlet(true), "XMLHttpRequest", "application/json", "{}").status);
    }

    @Test
    void aBodyThatIsNotAJsonObjectIsRefused() {
        assertEquals(400, post(servlet(true), "XMLHttpRequest", "application/json", "not json").status);
        assertEquals(413, post(servlet(true), "XMLHttpRequest", "application/json", "{\"op\":\"save\",\"x\":\"" + "a".repeat(200000) + "\"}").status);
    }

    @Test
    void theEndpointCanBeSwitchedOff() {
        DraftServlet servlet = servlet(true);
        DraftService off = new DraftService();
        off.apply(configWith(0));
        servlet.setService(off);
        assertEquals(404, post(servlet, "XMLHttpRequest", "application/json", "{\"op\":\"load\"}").status);
    }

    @Test
    void anErrorAnswerCarriesNothingButItsCode() {
        Exchange answer = post(servlet(true), "XMLHttpRequest", "application/json", "{\"op\":\"nope\",\"token\":\"secret-token\"}");
        assertEquals("{\"error\":\"invalid\"}", answer.body.toString());
        assertFalse(answer.body.toString().contains("secret-token"));
    }

    private static DraftsConfig configWith(int savesPerMinute) {
        return (DraftsConfig) Proxy.newProxyInstance(DraftsConfig.class.getClassLoader(), new Class<?>[]{DraftsConfig.class},
                (proxy, method, args) -> Map.of("savesPerMinute", savesPerMinute).containsKey(method.getName())
                        ? savesPerMinute : method.getDefaultValue());
    }

    @Test
    void onlyTheExactJsonMediaTypeIsAccepted() {
        assertTrue(DraftServlet.isJson("application/json"));
        assertTrue(DraftServlet.isJson("application/json; charset=UTF-8"));
        assertTrue(DraftServlet.isJson(" Application/JSON ;charset=utf-8"));
        assertFalse(DraftServlet.isJson("application/jsonp"));
    }
}
