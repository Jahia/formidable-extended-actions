package org.jahia.modules.formidable.drafts;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * What the browser says about an attachment, made safe to store and to hand back: the file name (sent URI-encoded in a
 * header) and the media type. Neither is trusted for anything but putting the file back into the form: the bytes are
 * always served as {@code application/octet-stream}, as a download. Pure functions; thread-safe.
 */
public final class FileNames {

    /** What a name that is empty once cleaned becomes. */
    static final String FALLBACK_NAME = "file";
    /** What a media type that is not one becomes. */
    static final String FALLBACK_TYPE = "application/octet-stream";
    private static final int MAX_NAME = 200;
    private static final Pattern TYPE = Pattern.compile("[a-z0-9][a-z0-9!#$&^_.+-]{0,126}/[a-z0-9][a-z0-9!#$&^_.+-]{0,126}");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}\\p{Zl}\\p{Zp}]");

    private FileNames() {
    }

    /**
     * @param encoded the name as the page sent it, URI-encoded; may be null
     * @return the last path segment, without control characters, at most 200 characters; {@value #FALLBACK_NAME} when nothing is left
     */
    public static String name(String encoded) {
        if (encoded == null) {
            return FALLBACK_NAME;
        }
        String name;
        try {
            name = URLDecoder.decode(encoded, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return FALLBACK_NAME;
        }
        name = CONTROL.matcher(name).replaceAll("");
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1).trim();
        if (name.length() > MAX_NAME) {
            name = name.substring(name.length() - MAX_NAME);
        }
        return name.isEmpty() || ".".equals(name) || "..".equals(name) ? FALLBACK_NAME : name;
    }

    /**
     * @param type the media type the browser reported; may be null
     * @return it lower-cased when it has the shape of a media type, else {@value #FALLBACK_TYPE}
     */
    public static String type(String type) {
        if (type == null) {
            return FALLBACK_TYPE;
        }
        String lower = type.trim().toLowerCase(Locale.ROOT);
        return TYPE.matcher(lower).matches() ? lower : FALLBACK_TYPE;
    }
}
