package org.jahia.modules.formidable.offline;

import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkUtil;
import org.osgi.service.component.annotations.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.servlet.Servlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Serves the module's service worker at {@code /modules/formidable-offline/sw.js}.
 *
 * <h2>Why a servlet and not the static file</h2>
 * A worker script can control, by default, only the path it is served from ({@code /modules/formidable-offline/}).
 * The form's page lives under {@code /sites/...}, {@code /cms/render/live/<lang>/sites/...} or a mapped
 * {@code /<lang>/...} address, so the response must carry {@code Service-Worker-Allowed: /}: the header only
 * <em>allows</em> a wider scope, it grants none. Each opted-in page registers the worker with the narrowest scope that
 * covers it, its own path (a page whose path ends with a slash registers nothing). A browser matches a scope as a path
 * <em>prefix</em>, so the scope of {@code /a/p.html} also reaches {@code /a/p.html.print}: the worker itself answers a
 * navigation only when its path <em>equals</em> the scope path, and a script, style, font or image only when the page that
 * asked for it has that path. Everything else goes to the network as if there were no worker.
 *
 * <h2>Who may call it, and the CSRF decision (CLAUDE.md rule 13)</h2>
 * Open to everyone, read-only: the script is the same static text for every caller and holds no secret, no
 * configuration and nothing about the user. {@code GET} and {@code HEAD} only; it changes nothing, so there is no CSRF
 * question. The headers: {@code Content-Type: text/javascript}, {@code Cache-Control: no-cache} (the browser revalidates
 * the worker on every update check) and {@code X-Content-Type-Options: nosniff}.
 *
 * <p>Stateless: the script is read once per request from the bundle and stamped with the bundle's version, so a new
 * release changes the bytes and every browser updates its worker. Thread-safe.</p>
 */
@Component(service = {HttpServlet.class, Servlet.class}, property = {"alias=" + WorkerServlet.ALIAS}, immediate = true)
public class WorkerServlet extends HttpServlet {

    /** The servlet's path under {@code /modules}. */
    public static final String ALIAS = "/formidable-offline/sw.js";
    static final String RESOURCE = "/javascript/formidable-offline-sw.js";
    static final String VERSION_MARK = "__FMDBOFF_VERSION__";

    private static final long serialVersionUID = 1L;
    private static final Logger LOG = LoggerFactory.getLogger(WorkerServlet.class);

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
        serve(req, resp, true);
    }

    @Override
    protected void doHead(HttpServletRequest req, HttpServletResponse resp) {
        serve(req, resp, false);
    }

    private static void serve(HttpServletRequest req, HttpServletResponse resp, boolean withBody) {
        try {
            byte[] body = script();
            if (body.length == 0) {
                resp.sendError(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            headers(resp, webContextOf(req.getRequestURI()));
            resp.setContentLength(body.length);
            if (withBody) {
                resp.getOutputStream().write(body);
            }
        } catch (IOException e) {
            // the client went away or the bundle could not be read: nothing more can be sent
            LOG.debug("The worker could not be served", e);
        }
    }

    /**
     * The response headers of the worker: its type, its scope allowance and no caching.
     *
     * @param resp        the response
     * @param contextPath the web application's context path ({@code ""} for the root), the widest scope the worker may be given;
     *                    see {@link #webContextOf}
     */
    static void headers(HttpServletResponse resp, String contextPath) {
        resp.setStatus(HttpServletResponse.SC_OK);
        resp.setContentType("text/javascript");
        resp.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resp.setHeader("Service-Worker-Allowed", (contextPath == null ? "" : contextPath) + "/");
        resp.setHeader("Cache-Control", "no-cache, max-age=0");
        resp.setHeader("X-Content-Type-Options", "nosniff");
    }

    /**
     * The web application's context path, read from the request address: the servlet is registered under
     * {@code /modules}, so the container's own context path of the request is {@code /modules}, not the application's.
     *
     * @param requestUri the request address ({@code /modules/formidable-offline/sw.js}, or with a context path before it)
     * @return what comes before {@code /modules/formidable-offline/sw.js}: {@code ""} at the root, {@code /ctx} otherwise;
     *         {@code ""} when the address is not the worker's
     */
    static String webContextOf(String requestUri) {
        String tail = "/modules" + ALIAS;
        if (requestUri == null || !requestUri.endsWith(tail)) {
            return "";
        }
        String prefix = requestUri.substring(0, requestUri.length() - tail.length());
        return isPlainPath(prefix) ? prefix : "";
    }

    /** A path of plain segments ({@code /a/b}) or nothing: no space, no control character, no second slash in a row. */
    private static boolean isPlainPath(String path) {
        char previous = 0;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            boolean plain = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || "._~-".indexOf(c) > -1;
            if (c == '/' ? previous == '/' || i == path.length() - 1 : !plain || i == 0) {
                return false;
            }
            previous = c;
        }
        return true;
    }

    /** The stamped worker, or an empty array when the bundle does not hold it. */
    private static byte[] script() throws IOException {
        try (InputStream in = WorkerServlet.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return new byte[0];
            }
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return stamp(text, version()).getBytes(StandardCharsets.UTF_8);
        }
    }

    /** @param text the worker source; @param version the bundle version; @return the source with the version stamped in */
    static String stamp(String text, String version) {
        return text.replace(VERSION_MARK, version);
    }

    private static String version() {
        Bundle bundle = FrameworkUtil.getBundle(WorkerServlet.class);
        return bundle == null ? "dev" : bundle.getVersion().toString();
    }
}
