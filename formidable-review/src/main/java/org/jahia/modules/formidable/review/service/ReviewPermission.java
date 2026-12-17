package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ReviewNodes;
import org.jahia.modules.formidable.review.model.ReviewRefusal;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.content.JCRTemplate;
import org.jahia.services.content.decorator.JCRUserNode;
import org.jahia.services.usermanager.JahiaUser;
import org.jahia.services.usermanager.JahiaUserManagerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import java.util.function.Supplier;

/**
 * Who may review the answers of a site: the users holding {@value ReviewNodes#PERMISSION} on the site node (declared
 * in {@code permissions.xml} under {@code site-admin}, granted through the "Form results reviewer" role or any role
 * an administrator gives it to). The check is made in the code, on the site node, with the session of the calling
 * user: {@code @GraphQLRequiresPermission} would check the root node. Every failure refuses: a check that cannot be
 * made never lets a caller through. A missing site, a guest and a missing permission read the same.
 *
 * <p>Threading: stateless; the user and the session come from the current request.</p>
 */
final class ReviewPermission {

    private static final Logger LOG = LoggerFactory.getLogger(ReviewPermission.class);

    /** Opens the session of the calling user on the default workspace. */
    @FunctionalInterface
    interface SessionSource {
        JCRSessionWrapper open() throws RepositoryException;
    }

    /** Tells whether a named user holds the permission on a site (the assignee of an answer). */
    @FunctionalInterface
    interface UserCheck {
        boolean holds(String username, String siteKey) throws RepositoryException;
    }

    private final Supplier<JahiaUser> currentUser;
    private final SessionSource sessions;
    private final UserCheck userCheck;

    ReviewPermission(Supplier<JahiaUser> currentUser, SessionSource sessions, UserCheck userCheck) {
        this.currentUser = currentUser;
        this.sessions = sessions;
        this.userCheck = userCheck;
    }

    /** The check the module runs: the platform's current user and the sessions of the platform. */
    static ReviewPermission platform() {
        return new ReviewPermission(
                () -> JCRSessionFactory.getInstance().getCurrentUser(),
                () -> JCRSessionFactory.getInstance().getCurrentUserSession("default"),
                (username, siteKey) -> {
                    JCRUserNode user = JahiaUserManagerService.getInstance().lookupUser(username);
                    return user != null && JCRTemplate.getInstance().doExecute(user.getJahiaUser(), "default", null,
                            session -> holds(session, siteKey));
                });
    }

    /**
     * Requires the calling user to review on the site.
     *
     * @param siteKey a validated site key
     * @return the username of the caller, to record on what it does
     * @throws ReviewRefusal "Permission denied" for a guest, a missing site and a missing permission alike
     */
    String requireReviewer(String siteKey) {
        JahiaUser user = currentUser.get();
        if (user == null || JahiaUserManagerService.isGuest(user)) {
            throw ReviewRefusal.permissionDenied();
        }
        if (!mayReview(siteKey)) {
            throw ReviewRefusal.permissionDenied();
        }
        return user.getUsername();
    }

    /** Whether the calling user reviews on the site; false for anything that stops the check. */
    boolean mayReview(String siteKey) {
        JahiaUser user = currentUser.get();
        if (user == null || JahiaUserManagerService.isGuest(user)) {
            return false;
        }
        try {
            return holds(sessions.open(), siteKey);
        } catch (RepositoryException e) {
            LOG.warn("[formidable-review] The review permission could not be checked on site {}: {}", siteKey, e.toString());
            return false;
        }
    }

    /** Whether a named user may review on the site, for an assignment; false when it cannot be told. */
    boolean userMayReview(String username, String siteKey) {
        try {
            return userCheck.holds(username, siteKey);
        } catch (RepositoryException e) {
            LOG.warn("[formidable-review] The review permission of an assignee could not be checked on site {}: {}", siteKey, e.toString());
            return false;
        }
    }

    private static boolean holds(JCRSessionWrapper session, String siteKey) throws RepositoryException {
        JCRNodeWrapper site;
        try {
            site = session.getNode("/sites/" + siteKey);
        } catch (PathNotFoundException e) {
            return false;
        }
        return site.isNodeType("jnt:virtualsite") && site.hasPermission(ReviewNodes.PERMISSION);
    }
}
