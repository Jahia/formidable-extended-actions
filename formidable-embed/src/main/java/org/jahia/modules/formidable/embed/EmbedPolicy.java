package org.jahia.modules.formidable.embed;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which websites may show a form in an iframe, and the header that says so.
 *
 * <p>A host is an <em>origin</em>: {@code https://host[:port]}, nothing else. {@code http} is accepted for
 * {@code localhost} only, so that a page can be tested before it goes online. Everything else is refused: a path, a
 * query, a user name, a wildcard, a space or a semicolon (which would end a CSP source and start another directive),
 * an {@code http} host. The same check runs when the header is built, whatever the repository holds, so a value
 * written around the editor (GraphQL, a script) cannot add a directive to the header.</p>
 *
 * <p>Stateless and thread-safe: static methods only.</p>
 */
public final class EmbedPolicy {

    /** The placeholder the embed view prints and {@link EmbedFilter} replaces after the cache. */
    static final String HOSTS_PLACEHOLDER = "@@FMDBEMB_HOSTS@@";

    private static final String LOCALHOST = "localhost";
    private static final int MAX_PORT = 65535;
    private static final int MAX_LABEL = 63;
    private static final Pattern ORIGIN = Pattern.compile("(https|http)://([a-z0-9.-]{1,253})(?::(\\d{1,5}))?");
    private static final Pattern LABEL = Pattern.compile("[a-z0-9]([a-z0-9-]*[a-z0-9])?");

    private EmbedPolicy() {
    }

    /**
     * Checks one configured value and returns it in its canonical form (lower case, no default port change).
     *
     * @param value what the site node holds, possibly {@code null} or padded with spaces
     * @return the origin, or empty when the value is not an origin this module accepts
     */
    public static Optional<String> normalize(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String candidate = value.trim().toLowerCase(Locale.ROOT);
        Matcher matcher = ORIGIN.matcher(candidate);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        boolean secure = "https".equals(matcher.group(1));
        String host = matcher.group(2);
        if ((!secure && !LOCALHOST.equals(host)) || !validHost(host)) {
            return Optional.empty();
        }
        String port = matcher.group(3);
        if (port != null && (Integer.parseInt(port) < 1 || Integer.parseInt(port) > MAX_PORT)) {
            return Optional.empty();
        }
        return Optional.of(candidate);
    }

    private static boolean validHost(String host) {
        for (String label : host.split("\\.", -1)) {
            if (label.length() > MAX_LABEL || !LABEL.matcher(label).matches()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Keeps the valid values, once each, in the order given.
     *
     * @param values the configured values
     * @return the canonical origins; never {@code null}
     */
    public static List<String> validOrigins(Collection<String> values) {
        Set<String> origins = new LinkedHashSet<>();
        if (values != null) {
            for (String value : values) {
                normalize(value).ifPresent(origins::add);
            }
        }
        return new ArrayList<>(origins);
    }

    /**
     * The value of the {@code Content-Security-Policy} header of an embed response: the site's own pages and the
     * allowed websites may frame it, nobody else.
     *
     * @param values the configured values (invalid ones are ignored)
     * @return {@code frame-ancestors 'self' <origin> ...}
     */
    public static String frameAncestors(Collection<String> values) {
        StringBuilder header = new StringBuilder("frame-ancestors 'self'");
        for (String origin : validOrigins(values)) {
            header.append(' ').append(origin);
        }
        return header.toString();
    }

    /**
     * Puts the {@code frame-ancestors} directive into a policy that may already exist (set by a proxy or another
     * module): the other directives are kept, an existing {@code frame-ancestors} is replaced.
     *
     * @param existing the current header value, possibly {@code null} or blank
     * @param frameAncestors the directive built by {@link #frameAncestors(Collection)}
     * @return the merged policy
     */
    public static String mergeFrameAncestors(String existing, String frameAncestors) {
        StringBuilder merged = new StringBuilder();
        if (existing != null) {
            for (String directive : existing.split(";")) {
                String trimmed = directive.trim();
                if (!trimmed.isEmpty() && !trimmed.toLowerCase(Locale.ROOT).startsWith("frame-ancestors")) {
                    merged.append(trimmed).append("; ");
                }
            }
        }
        return merged.append(frameAncestors).toString();
    }

    /**
     * The text that replaces {@link #HOSTS_PLACEHOLDER}: the valid origins separated by a space (an origin holds no
     * character that needs escaping in an HTML attribute).
     *
     * @param values the configured values
     * @return the origins, possibly empty
     */
    public static String hostsAttribute(Collection<String> values) {
        return String.join(" ", validOrigins(values));
    }
}
