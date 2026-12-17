package org.jahia.modules.formidable.cases;

import org.jahia.modules.formidable.cases.CaseRecords.CaseRecord;
import org.jahia.modules.formidable.cases.CaseRecords.NewCase;
import org.jahia.modules.formidable.cases.CaseRecords.StepEntry;
import org.jahia.modules.formidable.cases.CaseRecords.Transition;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRPropertyWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.jcr.ItemExistsException;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The JCR store's reference allocation and its race guard, on mocked nodes (the flow tests run on a memory store). */
class JcrCaseRepositoryTest {

    private static final String SITE = "shop";
    private static final String YEAR_PATH = "/sites/shop/formidable-cases/2026";
    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");

    private final JcrCaseRepository repository = new JcrCaseRepository();
    private final NewCase request = new NewCase("LN", "loan", "alice", "Loan", "en");
    private final StepEntry first = new StepEntry(1, "alice", NOW, "form-1", Map.of(), "", "", false);
    private final Transition after = new Transition(CaseStatus.WAITING_APPROVAL, 2, "managers", "");

    private JCRSessionWrapper session;
    private JCRNodeWrapper yearNode;

    @BeforeEach
    void setUp() throws Exception {
        session = mock(JCRSessionWrapper.class);
        JCRNodeWrapper folder = mock(JCRNodeWrapper.class);
        yearNode = mock(JCRNodeWrapper.class);
        when(session.nodeExists("/sites/shop/formidable-cases")).thenReturn(true);
        when(session.getNode("/sites/shop/formidable-cases")).thenReturn(folder);
        when(folder.hasNode("2026")).thenReturn(true);
        when(folder.getNode("2026")).thenReturn(yearNode);
        when(yearNode.getPath()).thenReturn(YEAR_PATH);
        when(session.getNode(YEAR_PATH)).thenReturn(yearNode);
    }

    private void counterAt(long last) throws Exception {
        JCRPropertyWrapper property = mock(JCRPropertyWrapper.class);
        when(property.getLong()).thenReturn(last);
        when(yearNode.hasProperty("lastSeq")).thenReturn(true);
        when(yearNode.getProperty("lastSeq")).thenReturn(property);
    }

    private JCRNodeWrapper caseNodeNamed(String ref) throws Exception {
        JCRNodeWrapper caseNode = mock(JCRNodeWrapper.class);
        when(caseNode.getName()).thenReturn(ref);
        when(caseNode.addNode(anyString(), anyString())).thenReturn(mock(JCRNodeWrapper.class));
        when(yearNode.addNode(ref, "fmdbcs:case")).thenReturn(caseNode);
        return caseNode;
    }

    @Test
    void createAllocatesTheNextReferenceAndSavesTheCounter() throws Exception {
        counterAt(4);
        caseNodeNamed("LN-2026-000005");
        CaseRecord created = repository.createIn(session, SITE, request, first, after);
        assertEquals("LN-2026-000005", created.ref());
        verify(yearNode).setProperty("lastSeq", 5L);
        verify(session).save();
    }

    @Test
    void createStartsAtOneWhenTheYearHasNoCounter() throws Exception {
        caseNodeNamed("LN-2026-000001");
        assertEquals("LN-2026-000001", repository.createIn(session, SITE, request, first, after).ref());
        verify(yearNode).setProperty("lastSeq", 1L);
    }

    @Test
    void anExistingNameMakesTheNextAttemptRun() throws Exception {
        counterAt(0);
        when(yearNode.addNode("LN-2026-000001", "fmdbcs:case")).thenThrow(new ItemExistsException("taken"));
        // the second attempt re-reads a counter another request advanced
        JCRPropertyWrapper advanced = mock(JCRPropertyWrapper.class);
        when(advanced.getLong()).thenReturn(0L, 1L);
        when(yearNode.getProperty("lastSeq")).thenReturn(advanced);
        caseNodeNamed("LN-2026-000002");
        assertEquals("LN-2026-000002", repository.createIn(session, SITE, request, first, after).ref());
        verify(session).refresh(false);
        verify(yearNode, times(2)).addNode(anyString(), anyString());
    }

    @Test
    void aCounterBehindTheExistingNamesSkipsThem() throws Exception {
        counterAt(0);
        when(yearNode.hasNode("LN-2026-000001")).thenReturn(true);
        when(yearNode.hasNode("LN-2026-000002")).thenReturn(true);
        caseNodeNamed("LN-2026-000003");
        assertEquals("LN-2026-000003", repository.createIn(session, SITE, request, first, after).ref());
        verify(yearNode).setProperty("lastSeq", 3L);
        verify(yearNode, never()).addNode("LN-2026-000001", "fmdbcs:case");
    }

    private JCRNodeWrapper caseAtStepOne(boolean stepTwoExists) throws Exception {
        String path = YEAR_PATH + "/LN-2026-000005";
        JCRNodeWrapper node = mock(JCRNodeWrapper.class);
        when(session.nodeExists(path)).thenReturn(true);
        when(session.getNode(path)).thenReturn(node);
        when(node.getName()).thenReturn("LN-2026-000005");
        JCRPropertyWrapper status = mock(JCRPropertyWrapper.class);
        when(status.getString()).thenReturn(CaseStatus.WAITING_APPROVAL.code());
        when(node.hasProperty("status")).thenReturn(true);
        when(node.getProperty("status")).thenReturn(status);
        JCRPropertyWrapper current = mock(JCRPropertyWrapper.class);
        when(current.getLong()).thenReturn(2L);
        when(node.hasProperty("currentStep")).thenReturn(true);
        when(node.getProperty("currentStep")).thenReturn(current);
        when(node.hasNode("step-2")).thenReturn(stepTwoExists);
        when(node.addNode(anyString(), anyString())).thenReturn(mock(JCRNodeWrapper.class));
        return node;
    }

    @Test
    void advanceRefusesWhenTheStepNodeAlreadyExists() throws Exception {
        JCRNodeWrapper node = caseAtStepOne(true);
        StepEntry second = new StepEntry(2, "boss", NOW, "form-2", Map.of(), "approve", "", false);
        assertFalse(repository.advanceIn(session, SITE, "LN-2026-000005", 2, second, after));
        verify(node, never()).addNode(anyString(), anyString());
        verify(session, never()).save();
    }

    @Test
    void advanceWritesTheStepWhenItIsFree() throws Exception {
        JCRNodeWrapper node = caseAtStepOne(false);
        StepEntry second = new StepEntry(2, "boss", NOW, "form-2", Map.of(), "approve", "", false);
        assertTrue(repository.advanceIn(session, SITE, "LN-2026-000005", 2, second, after));
        verify(node).addNode("step-2", "fmdbcs:step");
        verify(session).save();
    }
}
