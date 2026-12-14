package org.jahia.modules.formidable.embed;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The look of the embed page: the stylesheets of the site it loads (its template set's, so the form looks as on the
 * site) and the CSS classes of the element around the form (the class a template set's form rules hang on).
 *
 * <p>Both come from the site's options and are written after the cache, through placeholders, like the allowed
 * websites: a change applies as soon as the site is published. Each value is checked again here, whatever the
 * repository holds: a stylesheet is a path on the Jahia server ({@code /modules/...}, {@code /files/...}), never
 * another host; a class is a CSS identifier. A value that fails is left out.</p>
 *
 * <p>Stateless and thread-safe: static methods only.</p>
 */
final class EmbedLook {

    /** The placeholder the embed view prints in its head and {@link EmbedFilter} replaces after the cache. */
    static final String STYLES_PLACEHOLDER = "@@FMDBEMB_STYLES@@";
    /** The placeholder the embed view prints in the class attribute of the element around the form. */
    static final String CLASSES_PLACEHOLDER = "@@FMDBEMB_CLASSES@@";

    private static final Pattern PATH = Pattern.compile("/[A-Za-z0-9._~%+=&?-][A-Za-z0-9._~/%+=&?-]{0,1023}");
    private static final Pattern CLASS = Pattern.compile("-?[A-Za-z_][A-Za-z0-9_-]{0,127}");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private EmbedLook() {
    }

    /**
     * Keeps the stylesheet paths this module accepts, once each, in the order given.
     *
     * @param values the configured paths, possibly {@code null}
     * @return the valid paths; never {@code null}
     */
    static List<String> validStylesheets(Collection<String> values) {
        Set<String> paths = new LinkedHashSet<>();
        if (values != null) {
            for (String value : values) {
                String candidate = value == null ? "" : value.trim();
                if (PATH.matcher(candidate).matches()) {
                    paths.add(candidate);
                }
            }
        }
        return new ArrayList<>(paths);
    }

    /**
     * The text that replaces {@link #STYLES_PLACEHOLDER}: one stylesheet link per valid path.
     *
     * @param contextPath the context path of the Jahia web application ({@code ""} at the root)
     * @param values the configured paths
     * @return the link elements, possibly empty
     */
    static String stylesheetLinks(String contextPath, Collection<String> values) {
        String prefix = contextPath == null ? "" : contextPath;
        StringBuilder links = new StringBuilder();
        for (String path : validStylesheets(values)) {
            links.append("<link rel=\"stylesheet\" href=\"").append(prefix).append(path.replace("&", "&amp;"))
                    .append("\">");
        }
        return links.toString();
    }

    /**
     * The text that replaces {@link #CLASSES_PLACEHOLDER}: the valid class names of the configured value, once each,
     * separated by a space (a CSS identifier holds no character that needs escaping in an HTML attribute).
     *
     * @param value the configured classes, separated by spaces, possibly {@code null}
     * @return the class names, possibly empty
     */
    static String rootClasses(String value) {
        Set<String> classes = new LinkedHashSet<>();
        if (value != null) {
            for (String name : SPACES.split(value.trim())) {
                if (CLASS.matcher(name).matches()) {
                    classes.add(name);
                }
            }
        }
        return String.join(" ", classes);
    }
}
