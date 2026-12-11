package org.jahia.modules.formidable.cases;

import java.util.Set;

/**
 * Who is acting: the user name and the paths of the groups the user belongs to, nested groups included (the platform's
 * membership list). A guest has no user name. Immutable; thread-safe.
 *
 * @param username   the user name, {@code null} for a guest
 * @param groupPaths the group paths, as {@code /groups/<name>} or {@code /sites/<site>/groups/<name>}
 */
public record Actor(String username, Set<String> groupPaths) {

    /** The user name of the platform's guest. */
    static final String GUEST = "guest";
    private static final String GLOBAL_GROUPS = "/groups/";
    private static final String SITES = "/sites/";

    /** An actor with a copy of the group paths. */
    public Actor {
        groupPaths = groupPaths == null ? Set.of() : Set.copyOf(groupPaths);
    }

    /**
     * Builds the actor of a site with one rule for the group names: a name is the <b>global group</b> of that name when
     * there is one, else the site's. A site group whose name a global group also has is dropped from the paths, so
     * membership, the waiting list and the mails (which list the members of that same group) all mean the same group.
     *
     * @param username     the user name, {@code null} for a guest
     * @param paths        every group path of the user, nested groups included
     * @param siteKey      the form's site
     * @param globalExists tells whether a global group of that name exists
     * @return the actor with the resolved group paths
     */
    public static Actor resolved(String username, java.util.Collection<String> paths, String siteKey,
                                 java.util.function.Predicate<String> globalExists) {
        Set<String> kept = new java.util.HashSet<>();
        String site = SITES + siteKey + GLOBAL_GROUPS;
        for (String path : paths == null ? java.util.List.<String>of() : paths) {
            if (siteKey != null && path.startsWith(site)) {
                String name = path.substring(site.length());
                if (!globalExists.test(name)) {
                    kept.add(path);
                }
            } else {
                kept.add(path);
            }
        }
        return new Actor(username, kept);
    }

    /** @return whether this is a signed-in user */
    public boolean signedIn() {
        return username != null && !username.isBlank() && !GUEST.equals(username);
    }

    /**
     * @param siteKey the site of the form
     * @param group   a group name, as configured on a step
     * @return whether the user is a member of the global group of that name, or of the group of that name of the site
     */
    public boolean isMember(String siteKey, String group) {
        if (!signedIn() || group == null || group.isBlank()) {
            return false;
        }
        return groupPaths.contains(GLOBAL_GROUPS + group) || (siteKey != null && !siteKey.isBlank()
                && groupPaths.contains(SITES + siteKey + GLOBAL_GROUPS + group));
    }

    /**
     * @param siteKey the site
     * @return the names of the groups the user belongs to that a step of this site may name: the global ones and those
     *         of the site
     */
    public Set<String> groupNames(String siteKey) {
        Set<String> names = new java.util.TreeSet<>();
        String site = SITES + siteKey + GLOBAL_GROUPS;
        for (String path : groupPaths) {
            if (path.startsWith(GLOBAL_GROUPS)) {
                names.add(path.substring(GLOBAL_GROUPS.length()));
            } else if (siteKey != null && path.startsWith(site)) {
                names.add(path.substring(site.length()));
            }
        }
        names.removeIf(name -> name.isEmpty() || name.indexOf('/') >= 0);
        return names;
    }
}
