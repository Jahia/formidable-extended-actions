package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ReviewRefusal;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.usermanager.JahiaUser;
import org.junit.jupiter.api.Test;

import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The permission check fails closed: a guest, a missing site, a missing permission, a failing repository. */
class ReviewPermissionTest {

    private static JahiaUser user(String name) {
        JahiaUser user = mock(JahiaUser.class);
        when(user.getUsername()).thenReturn(name);
        when(user.getName()).thenReturn(name);
        return user;
    }

    private static ReviewPermission with(JahiaUser user, JCRSessionWrapper session) {
        return new ReviewPermission(() -> user, () -> session, (n, s) -> true);
    }

    private static JCRSessionWrapper sessionWith(boolean virtualSite, boolean permission) throws RepositoryException {
        JCRSessionWrapper session = mock(JCRSessionWrapper.class);
        JCRNodeWrapper site = mock(JCRNodeWrapper.class);
        when(site.isNodeType("jnt:virtualsite")).thenReturn(virtualSite);
        when(site.hasPermission("formidableReviewResults")).thenReturn(permission);
        when(session.getNode("/sites/shop")).thenReturn(site);
        return session;
    }

    @Test
    void aHolderOfThePermissionIsNamed() throws Exception {
        assertEquals("alice", with(user("alice"), sessionWith(true, true)).requireReviewer("shop"));
        assertTrue(with(user("alice"), sessionWith(true, true)).mayReview("shop"));
    }

    @Test
    void aUserWithoutThePermissionIsRefused() throws Exception {
        ReviewPermission permission = with(user("bob"), sessionWith(true, false));
        assertFalse(permission.mayReview("shop"));
        assertEquals("Permission denied", assertThrows(ReviewRefusal.class, () -> permission.requireReviewer("shop")).getMessage());
    }

    @Test
    void aNodeThatIsNotASiteIsRefused() throws Exception {
        assertFalse(with(user("alice"), sessionWith(false, true)).mayReview("shop"));
    }

    @Test
    void aMissingSiteAndAMissingUserAreRefusedWithTheSameMessage() throws Exception {
        JCRSessionWrapper none = mock(JCRSessionWrapper.class);
        when(none.getNode("/sites/shop")).thenThrow(new PathNotFoundException());
        ReviewPermission missing = with(user("alice"), none);
        ReviewPermission anonymous = with(null, sessionWith(true, true));
        assertEquals("Permission denied", assertThrows(ReviewRefusal.class, () -> missing.requireReviewer("shop")).getMessage());
        assertEquals("Permission denied", assertThrows(ReviewRefusal.class, () -> anonymous.requireReviewer("shop")).getMessage());
    }

    @Test
    void aGuestIsRefusedEvenWhenTheSessionWouldAllow() throws Exception {
        assertFalse(with(user("guest"), sessionWith(true, true)).mayReview("shop"));
    }

    @Test
    void aFailingRepositoryRefuses() {
        ReviewPermission permission = new ReviewPermission(() -> user("alice"), () -> {
            throw new RepositoryException("down");
        }, (n, s) -> true);
        assertFalse(permission.mayReview("shop"));
        assertThrows(ReviewRefusal.class, () -> permission.requireReviewer("shop"));
    }

    @Test
    void anAssigneeCheckThatFailsRefuses() {
        ReviewPermission permission = new ReviewPermission(() -> user("alice"), () -> null, (n, s) -> {
            throw new RepositoryException("down");
        });
        assertFalse(permission.userMayReview("bob", "shop"));
    }
}
