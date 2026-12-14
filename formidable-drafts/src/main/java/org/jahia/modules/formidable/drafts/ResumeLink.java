package org.jahia.modules.formidable.drafts;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * The link e-mailed to a visitor to resume a draft. It is built on the server from three things the visitor does not
 * control: the <b>origin the operator configured</b> for the host the request came to ({@code resumeLinkOrigin} in the {@code .cfg}, one origin per site host, chosen by the request's server name, which the page path is checked against), a <b>page path
 * the server resolved</b> in the live workspace to a page of the form's site that holds or references the form
 * ({@link PageResolver}), and the secret token. No request header ({@code Host}, {@code X-Forwarded-Host},
 * {@code Origin}) takes part: a non-browser client sets every one of them, so an origin read from the request would let
 * anyone make the site e-mail a link to a host of their choice, the phishing relay a public form must never be. The
 * site's own server name is no fallback either; while no configured origin has the request's host the e-mail is off.
 *
 * <p>The secret goes in the URL fragment, which the browser never sends to a server or in a {@code Referer}, and which
 * the page script removes from the address bar once read. Pure; thread-safe.</p>
 */
public final class ResumeLink {

    /** The fragment parameter the page script reads. */
    public static final String FRAGMENT_KEY = "fmdbdr";
    private static final int MAX_PATH = 512;
    private static final int MAX_ORIGIN = 255;
    private static final int MAX_LIST = 4096;

    private ResumeLink() {
    }

    /**
     * Validates the operator's origin.
     *
     * @param configured the {@code resumeLinkOrigin} value, may be {@code null} or blank
     * @return {@code scheme://authority} in lower case (no trailing slash), when it is a plain http(s) origin: a host,
     *         an optional port, and no user info, path, query or fragment; empty otherwise (the e-mail is then off)
     */
    public static Optional<String> configuredOrigin(String configured) {
        if (configured == null || configured.isBlank() || configured.length() > MAX_ORIGIN) {
            return Optional.empty();
        }
        try {
            URI uri = new URI(configured.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            String path = uri.getPath() == null ? "" : uri.getPath();
            boolean plainPath = path.isEmpty() || "/".equals(path);
            if (!("http".equals(scheme) || "https".equals(scheme)) || uri.getHost() == null || !plainPath
                    || uri.getQuery() != null || uri.getFragment() != null || uri.getUserInfo() != null) {
                return Optional.empty();
            }
            return Optional.of(scheme + "://" + uri.getRawAuthority().toLowerCase(Locale.ROOT));
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }

    /**
     * Validates the operator's list of origins.
     *
     * @param configured the {@code resumeLinkOrigin} value: one origin or several separated by commas, may be {@code null}
     * @return each valid origin ({@link #configuredOrigin}), in order and without duplicates; an invalid entry is dropped
     */
    static List<String> configuredOrigins(String configured) {
        if (configured == null || configured.isBlank() || configured.length() > MAX_LIST) {
            return List.of();
        }
        Set<String> origins = new LinkedHashSet<>();
        for (String entry : configured.split(",")) {
            configuredOrigin(entry).ifPresent(origins::add);
        }
        return List.copyOf(origins);
    }

    /**
     * The origin to build a link on, for the host the request came to: the module is enabled per site, so each site's
     * host has its own origin in the list.
     *
     * @param configured the validated {@code resumeLinkOrigin} value (one origin or a comma-separated list)
     * @param serverName the request's server name, the one {@link PageResolver} resolves the page with
     * @return the first origin whose host equals the server name (case-insensitive, port ignored); empty when none does
     */
    static Optional<String> originFor(String configured, String serverName) {
        if (serverName == null || serverName.isBlank()) {
            return Optional.empty();
        }
        for (String origin : configuredOrigins(configured)) {
            if (URI.create(origin).getHost().equalsIgnoreCase(serverName.trim())) {
                return Optional.of(origin);
            }
        }
        return Optional.empty();
    }

    /**
     * @param path the page the visitor was on, as {@code location.pathname}: a site path
     * @return the path when it is safe to put after the origin: starts with a single slash, no scheme or host, no
     *         backslash, control character, query or fragment, at most 512 characters. A syntax check only: the path
     *         is also resolved to a page ({@link PageResolver}) before it is used.
     */
    public static Optional<String> pathOf(String path) {
        if (path == null || path.isEmpty() || path.length() > MAX_PATH || path.charAt(0) != '/'
                || path.startsWith("//") || path.indexOf('\\') >= 0 || path.indexOf('?') >= 0 || path.indexOf('#') >= 0) {
            return Optional.empty();
        }
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c < 0x21 || c == 0x7F || c == '<' || c == '>' || c == '"') {
                return Optional.empty();
            }
        }
        return Optional.of(path);
    }

    /**
     * @param origin the operator's origin ({@link #configuredOrigin})
     * @param path   a checked and resolved path ({@link #pathOf}, {@link PageResolver})
     * @param token  a well-formed token
     * @return {@code origin + path + "#fmdbdr=" + token}
     */
    public static String build(String origin, String path, String token) {
        return origin + path + "#" + FRAGMENT_KEY + "=" + token;
    }
}
