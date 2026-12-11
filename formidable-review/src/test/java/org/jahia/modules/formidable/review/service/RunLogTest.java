package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.ActionOutcome;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import javax.jcr.InvalidItemStateException;
import javax.jcr.ItemExistsException;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The run runNode is the guard against a double run: a refused save means another call took the run. */
class RunLogTest {

    private final JCRSessionWrapper session = mock(JCRSessionWrapper.class);
    private final JCRNodeWrapper answer = mock(JCRNodeWrapper.class);
    private final JCRNodeWrapper runNode = mock(JCRNodeWrapper.class);

    @Test
    void theFirstCallTakesTheRun() throws Exception {
        when(answer.hasNode("run-abc")).thenReturn(false);
        when(answer.addNode("run-abc", "fmdbrv:actionRun")).thenReturn(runNode);
        assertTrue(new RunLog().begin(session, answer, "abc", "t", "n", "alice", Instant.now()));
        verify(session).save();
    }

    @Test
    void aSaveRefusedByTheRepositoryMeansAnotherCallTookIt() throws Exception {
        when(answer.hasNode("run-abc")).thenReturn(false);
        when(answer.addNode("run-abc", "fmdbrv:actionRun")).thenReturn(runNode);
        doThrow(new ItemExistsException()).when(session).save();
        assertFalse(new RunLog().begin(session, answer, "abc", "t", "n", "alice", Instant.now()));
        verify(session).refresh(false);
    }

    @Test
    void aStaleRecordIsAlsoALostRace() throws Exception {
        when(answer.hasNode("run-abc")).thenReturn(true);
        when(answer.getNode("run-abc")).thenReturn(runNode);
        doThrow(new InvalidItemStateException()).when(session).save();
        assertFalse(new RunLog().begin(session, answer, "abc", "t", "n", "alice", Instant.now()));
    }

    @Test
    void finishRecordsTheOutcomeAndTheMessage() throws Exception {
        when(answer.getNode("run-abc")).thenReturn(runNode);
        new RunLog().finish(session, answer, "abc", ActionOutcome.ERROR, "needsSensitive", "boom");
        verify(runNode).setProperty("outcome", "error");
        verify(runNode).setProperty("message", "boom");
        verify(runNode).setProperty("messageKey", "needsSensitive");
        verify(session).save();
    }

    @Test
    void aFailedRunDropsWhatTheSessionStillHoldsBeforeItIsRecorded() throws Exception {
        when(answer.getNode("run-abc")).thenReturn(runNode);
        InOrder order = inOrder(session, runNode);
        new RunLog().finish(session, answer, "abc", ActionOutcome.ERROR, null, "boom");
        order.verify(session).refresh(false);
        order.verify(runNode).setProperty("outcome", "error");
        order.verify(session).save();
    }

    @Test
    void aSuccessIsRecordedWithoutDroppingAnything() throws Exception {
        when(answer.getNode("run-abc")).thenReturn(runNode);
        new RunLog().finish(session, answer, "abc", ActionOutcome.SUCCESS, null, null);
        verify(session, never()).refresh(false);
        verify(runNode).setProperty("outcome", "success");
    }
}
