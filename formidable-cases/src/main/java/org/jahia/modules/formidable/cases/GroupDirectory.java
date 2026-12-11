package org.jahia.modules.formidable.cases;

import org.jahia.services.usermanager.JahiaUser;

import java.util.List;
import java.util.Optional;

/**
 * What the module asks the platform about users and groups: who someone is and which groups they are in, and where to
 * mail a group or a user. Stateless singletons; thread-safe.
 */
public interface GroupDirectory {

    /**
     * @param user    the calling user, may be {@code null}
     * @param siteKey the form's site
     * @return the actor: a guest when the user is {@code null} or the platform's guest, else the user name and the paths
     *         of the groups the user is in, nested groups included, with a group name meaning the global group when
     *         there is one, else the site's ({@link Actor#resolved})
     */
    Actor actorOf(JahiaUser user, String siteKey);

    /**
     * @param siteKey the form's site
     * @param group   a group name: the global group of that name, else the site's
     * @param max     the most addresses to return
     * @return the e-mail addresses of the group's members, nested groups included, each one checked, at most {@code max}
     */
    List<String> emailsOfGroup(String siteKey, String group, int max);

    /**
     * @param username a user name
     * @return the user's checked e-mail address, or empty
     */
    Optional<String> emailOfUser(String username);
}
