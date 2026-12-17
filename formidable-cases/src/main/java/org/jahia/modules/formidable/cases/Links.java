package org.jahia.modules.formidable.cases;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;

/**
 * The links in the e-mails. A link is built on the server from things the caller does not control: the <b>origin the
 * operator configured</b> ({@code linkOrigin} in the {@code .cfg}), the path of a page the content editor chose on the
 * step's configuration, and a case reference the server generated. No request header ({@code Host},
 * {@code X-Forwarded-Host}, {@code Origin}) takes part: a non-browser client sets every one of them, and an origin read from
 * the request would make the site e-mail a link to a host of the caller's choice. While no origin is configured the
 * mails carry no link. Pure; thread-safe.
 */
public final class Links {

    private static final int MAX_PATH = 512;
    private static final int MAX_ORIGIN = 255;

    private Links() {
    }

    /**
     * @param configured the {@code linkOrigin} value, may be {@code null} or blank
     * @return {@code scheme://authority} in lower case (no trailing slash) when it is a plain http(s) origin: a host, an
     *         optional port, no user info, path, query or fragment; empty otherwise (the mails then carry no link)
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
     * @param path a path the platform printed for a page
     * @return the path when it is safe after an origin: one leading slash, no scheme or host, no backslash, control
     *         character, quote, angle bracket, query or fragment, at most 512 characters
     */
    public static Optional<String> pathOf(String path) {
        if (path == null || path.isEmpty() || path.length() > MAX_PATH || path.charAt(0) != '/'
                || path.startsWith("//") || path.indexOf('\\') >= 0 || path.indexOf('?') >= 0 || path.indexOf('#') >= 0) {
            return Optional.empty();
        }
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c < 0x21 || c == 0x7F || c == '<' || c == '>' || c == '"' || c == '\'') {
                return Optional.empty();
            }
        }
        return Optional.of(path);
    }

    /**
     * @param origin a configured origin ({@link #configuredOrigin})
     * @param path   a checked path ({@link #pathOf})
     * @param ref    a valid case reference
     * @return {@code origin + path + "?case=" + ref}
     */
    public static String caseLink(String origin, String path, String ref) {
        return origin + path + "?case=" + ref;
    }
}
