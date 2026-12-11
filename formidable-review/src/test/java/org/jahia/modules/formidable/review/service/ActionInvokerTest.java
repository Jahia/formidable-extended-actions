package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.engine.api.ContextualFormAction;
import org.jahia.modules.formidable.engine.api.FormAction;
import org.jahia.modules.formidable.engine.api.FormActionContext;
import org.jahia.modules.formidable.review.model.ReviewRefusal;
import org.jahia.modules.formidable.engine.api.SensitiveFields;
import org.jahia.modules.formidable.engine.api.SubmittedFile;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import javax.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** An action runs the way the pipeline runs it, with the stored values, and never without a sensitive value it needs. */
class ActionInvokerTest {

    private final JCRNodeWrapper actionNode = mock(JCRNodeWrapper.class);
    private final JCRNodeWrapper formNode = mock(JCRNodeWrapper.class);
    private final JCRSessionWrapper session = mock(JCRSessionWrapper.class);
    private final ActionInvoker invoker = new ActionInvoker();
    private final List<SubmittedFile> noFiles = List.of();
    private final HttpServletRequest request = mock(HttpServletRequest.class);
    private final Map<String, List<String>> values = Map.of("email", List.of("a@b.c"));

    private ActionInvoker.Call call(FormAction handler, Locale locale) {
        return new ActionInvoker.Call(handler, actionNode, formNode, session, request, locale, "shop");
    }

    @Test
    void aPlainActionGetsItsFiveArguments() throws Exception {
        FormAction plain = mock(FormAction.class);
        new ActionInvoker().invoke(call(plain, Locale.FRENCH), values, List.of());
        verify(plain).execute(actionNode, request, session, values, List.of());
    }

    @Test
    void aContextualActionGetsTheContextWithNoResponseAndNoSensitiveValue() throws Exception {
        ContextualFormAction contextual = mock(ContextualFormAction.class);
        when(contextual.sensitiveFieldsConsumed(actionNode)).thenReturn(SensitiveFields.none());
        new ActionInvoker().invoke(call(contextual, Locale.FRENCH), values, List.of());
        ArgumentCaptor<FormActionContext> captor = ArgumentCaptor.forClass(FormActionContext.class);
        verify(contextual).execute(captor.capture());
        FormActionContext context = captor.getValue();
        assertEquals("shop", context.siteKey());
        assertEquals(Locale.FRENCH, context.locale());
        assertEquals(values, context.parameters());
        assertTrue(context.sensitiveParameters().isEmpty());
        assertNull(context.response());
        assertEquals(formNode, context.formNode());
    }

    @Test
    void anActionThatNeedsASensitiveValueIsRefusedAndNotRun() throws Exception {
        ContextualFormAction contextual = mock(ContextualFormAction.class);
        when(contextual.sensitiveFieldsConsumed(actionNode)).thenReturn(SensitiveFields.all());
        assertTrue(ActionInvoker.needsSensitiveValue(contextual, actionNode));
        ActionInvoker.Call refusedCall = call(contextual, Locale.ENGLISH);
        ReviewRefusal refused = assertThrows(ReviewRefusal.class, () -> invoker.invoke(refusedCall, values, noFiles));
        assertEquals(ActionInvoker.NEEDS_SENSITIVE, refused.getMessage());
        assertEquals("needsSensitive", refused.code());
        verify(contextual, never()).execute(any(FormActionContext.class));
    }

    @Test
    void anActionThatNeedsTheSubmitterIsRefusedByItsNodeTypeAndNotRun() throws Exception {
        for (String type : List.of("fmdbcnt:createContentAction", "fmdbacc:createAccountAction", "fmdbacc:signInAction",
                "fmdbred:redirectAction", "fmdb:redirectAction", "fmdb:save2jcrAction", "fmdbcs:caseStepAction")) {
            JCRNodeWrapper typed = mock(JCRNodeWrapper.class);
            when(typed.getPrimaryNodeTypeName()).thenReturn(type);
            FormAction plain = mock(FormAction.class);
            assertTrue(ActionInvoker.dependsOnSubmitter(type), type);
            ActionInvoker.Call blocked = new ActionInvoker.Call(plain, typed, formNode, session, request, Locale.ENGLISH, "shop");
            ReviewRefusal refused = assertThrows(ReviewRefusal.class, () -> invoker.invoke(blocked, values, noFiles));
            assertEquals("dependsOnSubmitter", refused.code(), type);
            verify(plain, never()).execute(any(), any(), any(), any(), any());
        }
        assertEquals(false, ActionInvoker.dependsOnSubmitter("fmdbmail:sendEmail"));
    }

    @Test
    void aPlainActionNeverNeedsASensitiveValue() {
        assertEquals(false, ActionInvoker.needsSensitiveValue(mock(FormAction.class), actionNode));
    }
}
