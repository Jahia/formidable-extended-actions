package org.jahia.modules.formidable.cases;

import org.jahia.modules.formidable.engine.api.FormActionContext;
import org.jahia.modules.formidable.engine.api.FormActionException;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.content.decorator.JCRSiteNode;
import org.jahia.services.usermanager.JahiaUser;
import org.junit.jupiter.api.Test;

import org.jahia.services.content.JCRNodeIteratorWrapper;
import org.jahia.services.content.JCRPropertyWrapper;
import javax.jcr.RepositoryException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The refusals of the action that come before any case is looked up. The platform objects are mocks. */
class CaseStepActionTest {

    private final MemoryRepository repository = new MemoryRepository();
    private final CasesService service = new CasesService();
    private final JahiaUser user = mock(JahiaUser.class);
    private final CaseNotifier notifier = mock(CaseNotifier.class);
    private final CaseStepAction action = new CaseStepAction();

    CaseStepActionTest() {
        service.setRepository(repository);
        service.apply(mock(CasesConfig.class));
        action.setService(service);
        action.setNotifier(notifier);
        action.setDirectory(new GroupDirectory() {
            @Override public Actor actorOf(JahiaUser u, String siteKey) { return new Actor("alice", Set.of("/groups/managers")); }
            @Override public List<String> emailsOfGroup(String siteKey, String group, int max) { return List.of(); }
            @Override public java.util.Optional<String> emailOfUser(String username) { return java.util.Optional.empty(); }
        });
    }

    private static JCRPropertyWrapper property(String value) throws RepositoryException {
        JCRPropertyWrapper p = mock(JCRPropertyWrapper.class);
        when(p.getString()).thenReturn(value);
        return p;
    }

    private static JCRPropertyWrapper number(long value) throws RepositoryException {
        JCRPropertyWrapper p = mock(JCRPropertyWrapper.class);
        when(p.getLong()).thenReturn(value);
        return p;
    }

    private static void set(JCRNodeWrapper node, String name, JCRPropertyWrapper p) throws RepositoryException {
        when(node.hasProperty(name)).thenReturn(true);
        when(node.getProperty(name)).thenReturn(p);
    }

    /** A step action node: {@code first} tells whether it is the first of its list. */
    private static JCRNodeWrapper actionNode(boolean first, long stepIndex) throws RepositoryException {
        JCRNodeWrapper node = mock(JCRNodeWrapper.class);
        when(node.getIdentifier()).thenReturn("action-id");
        JCRNodeWrapper parent = mock(JCRNodeWrapper.class);
        JCRNodeWrapper other = mock(JCRNodeWrapper.class);
        when(other.getIdentifier()).thenReturn("other-id");
        JCRNodeIteratorWrapper siblings = mock(JCRNodeIteratorWrapper.class);
        when(siblings.hasNext()).thenReturn(true);
        when(siblings.nextNode()).thenReturn(first ? node : other);
        when(parent.getNodes()).thenReturn(siblings);
        when(node.getParent()).thenReturn(parent);
        set(node, "caseType", property("loan"));
        set(node, "stepIndex", number(stepIndex));
        set(node, "stepGroup", property("managers"));
        return node;
    }

    private static JCRNodeWrapper formNode(boolean moduleEnabled, boolean withSummary) throws RepositoryException {
        JCRNodeWrapper form = mock(JCRNodeWrapper.class);
        JCRSiteNode site = mock(JCRSiteNode.class);
        when(site.getInstalledModulesWithAllDependencies()).thenReturn(moduleEnabled ? Set.of("formidable-cases") : Set.of());
        when(form.getResolveSite()).thenReturn(site);
        when(form.getIdentifier()).thenReturn("form-id");
        if (withSummary) {
            JCRNodeWrapper fields = mock(JCRNodeWrapper.class);
            JCRNodeWrapper summary = mock(JCRNodeWrapper.class);
            when(summary.isNodeType(CaseFields.SUMMARY_TYPE)).thenReturn(true);
            when(summary.getName()).thenReturn("caseRef");
            JCRNodeIteratorWrapper children = mock(JCRNodeIteratorWrapper.class);
            when(children.hasNext()).thenReturn(true, false);
            when(children.nextNode()).thenReturn(summary);
            when(fields.getNodes()).thenReturn(children);
            when(form.hasNode("fields")).thenReturn(true);
            when(form.getNode("fields")).thenReturn(fields);
        }
        return form;
    }

    private FormActionContext context(JCRNodeWrapper form, JCRNodeWrapper actionNode, Map<String, List<String>> values) {
        JCRSessionWrapper session = mock(JCRSessionWrapper.class);
        when(session.getUser()).thenReturn(user);
        return new FormActionContext(actionNode, form, mock(javax.servlet.http.HttpServletRequest.class),
                mock(javax.servlet.http.HttpServletResponse.class), session, Locale.ENGLISH, "shop", values, Map.of(), List.of());
    }

    private int refusedWith(FormActionContext context) {
        return assertThrows(FormActionException.class, () -> action.execute(context)).getHttpStatus();
    }

    @Test
    void aSiteWithoutTheModuleIsRefusedBeforeAnythingElse() throws Exception {
        assertEquals(403, refusedWith(context(formNode(false, true), actionNode(true, 1), Map.of())));
        assertEquals(0, repository.cases.size());
    }

    @Test
    void anActionThatIsNotFirstRefusesEverySubmission() throws Exception {
        assertEquals(500, refusedWith(context(formNode(true, true), actionNode(false, 1), Map.of("amount", List.of("5")))));
        assertEquals(0, repository.cases.size(), "nothing is recorded");
    }

    @Test
    void aLaterStepWithoutACaseSummaryFieldIsRefused() throws Exception {
        assertEquals(500, refusedWith(context(formNode(true, false), actionNode(true, 2), Map.of())));
    }

    @Test
    void aLaterStepWithoutTheReferenceIsRefusedAsBadRequest() throws Exception {
        assertEquals(400, refusedWith(context(formNode(true, true), actionNode(true, 2), Map.of("why", List.of("x")))));
        verify(notifier, never()).afterStep(any(), any(), any(), any(), any());
    }
}
