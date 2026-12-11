package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ReviewRefusal;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.junit.jupiter.api.Test;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.PathNotFoundException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** An identifier from the caller reaches only an answer under the results root of the site, in the session it is read in. */
class AnswersTest {

    private static final String ID = "11111111-1111-1111-1111-111111111111";

    private final JCRSessionWrapper session = mock(JCRSessionWrapper.class);
    private final Answers answers = new Answers();

    private JCRNodeWrapper node(String path, boolean submission) throws Exception {
        JCRNodeWrapper node = mock(JCRNodeWrapper.class);
        when(node.getPath()).thenReturn(path);
        when(node.isNodeType("fmdb:formSubmission")).thenReturn(submission);
        when(session.getNodeByIdentifier(ID)).thenReturn(node);
        return node;
    }

    @Test
    void anAnswerOfTheSiteIsReturned() throws Exception {
        JCRNodeWrapper node = node("/sites/shop/formidable-results/entry/2026/a1", true);
        assertSame(node, answers.answer(session, "shop", ID));
    }

    @Test
    void anAnswerOfAnotherSiteIsDenied() throws Exception {
        node("/sites/other/formidable-results/entry/2026/a1", true);
        assertEquals(ReviewRefusal.DENIED, assertThrows(ReviewRefusal.class, () -> answers.answer(session, "shop", ID)).getMessage());
    }

    @Test
    void aSiteWhoseNameStartsLikeTheOtherIsDenied() throws Exception {
        node("/sites/shop2/formidable-results/entry/a1", true);
        assertThrows(ReviewRefusal.class, () -> answers.answer(session, "shop", ID));
    }

    @Test
    void aNodeOfAnotherTypeIsDenied() throws Exception {
        node("/sites/shop/formidable-results/entry/2026/a1", false);
        assertThrows(ReviewRefusal.class, () -> answers.answer(session, "shop", ID));
    }

    @Test
    void aSubmissionOutsideTheResultsRootIsDenied() throws Exception {
        node("/sites/shop/contents/a1", true);
        assertThrows(ReviewRefusal.class, () -> answers.answer(session, "shop", ID));
    }

    @Test
    void aNodeTheSessionCannotSeeIsDeniedWhateverTheWay() throws Exception {
        for (Exception hidden : new Exception[] {new ItemNotFoundException(), new PathNotFoundException(), new AccessDeniedException()}) {
            JCRSessionWrapper other = mock(JCRSessionWrapper.class);
            when(other.getNodeByIdentifier(ID)).thenThrow(hidden);
            ReviewRefusal refused = assertThrows(ReviewRefusal.class, () -> answers.answer(other, "shop", ID));
            assertEquals("denied", refused.code(), hidden.getClass().getSimpleName());
        }
    }
}
