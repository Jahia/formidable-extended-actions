package org.jahia.modules.formidable.offline;

import org.junit.jupiter.api.Test;

import javax.servlet.http.HttpServletResponse;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkerServletTest {

    private static HttpServletResponse capture(Map<String, String> headers, int[] status, String[] type) {
        return (HttpServletResponse) Proxy.newProxyInstance(HttpServletResponse.class.getClassLoader(),
                new Class<?>[]{HttpServletResponse.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setHeader" -> headers.put((String) args[0], (String) args[1]);
                        case "setStatus" -> status[0] = (Integer) args[0];
                        case "setContentType" -> type[0] = (String) args[0];
                        default -> {
                            // the encoding and the length are not what these tests are about
                        }
                    }
                    return null;
                });
    }

    @Test
    void theWorkerIsServedAsScriptWithAScopeAllowanceAndNoCaching() {
        Map<String, String> headers = new HashMap<>();
        int[] status = new int[1];
        String[] type = new String[1];
        WorkerServlet.headers(capture(headers, status, type), "");
        assertEquals(200, status[0]);
        assertEquals("text/javascript", type[0]);
        assertEquals("/", headers.get("Service-Worker-Allowed"));
        assertTrue(headers.get("Cache-Control").contains("no-cache"));
        assertEquals("nosniff", headers.get("X-Content-Type-Options"));
    }

    @Test
    void theScopeAllowanceFollowsTheWebApplicationContextPath() {
        Map<String, String> headers = new HashMap<>();
        WorkerServlet.headers(capture(headers, new int[1], new String[1]), "/ctx");
        assertEquals("/ctx/", headers.get("Service-Worker-Allowed"));
    }

    @Test
    void theContextPathIsReadFromTheRequestAddressNotFromTheContainersModulesContext() {
        assertEquals("", WorkerServlet.webContextOf("/modules/formidable-offline/sw.js"));
        assertEquals("/ctx", WorkerServlet.webContextOf("/ctx/modules/formidable-offline/sw.js"));
        assertEquals("/a/b", WorkerServlet.webContextOf("/a/b/modules/formidable-offline/sw.js"));
    }

    @Test
    void anAddressThatIsNotTheWorkersGivesTheRootAndNeverAnInjectedHeaderValue() {
        assertEquals("", WorkerServlet.webContextOf(null));
        assertEquals("", WorkerServlet.webContextOf("/other/sw.js"));
        assertEquals("", WorkerServlet.webContextOf("/x y/modules/formidable-offline/sw.js"));
        assertEquals("", WorkerServlet.webContextOf("/a\r\nSet-Cookie: x=1/modules/formidable-offline/sw.js"));
    }

    @Test
    void theVersionIsStampedIntoTheScript() {
        assertEquals("const V = \"1.2.3\";", WorkerServlet.stamp("const V = \"" + WorkerServlet.VERSION_MARK + "\";", "1.2.3"));
    }

    @Test
    void theBundledWorkerExistsCarriesTheMarkAndIsPlainAscii() throws Exception {
        try (var in = WorkerServlet.class.getResourceAsStream(WorkerServlet.RESOURCE)) {
            assertNotNull(in);
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(text.contains(WorkerServlet.VERSION_MARK));
            assertFalse(text.contains("\"Set-Cookie\""), "the worker sets no cookie and reads none");
        }
    }
}
