package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.engine.api.FormAction;
import org.jahia.modules.formidable.engine.api.FormActionException;
import org.jahia.modules.formidable.review.model.ActionOutcome;
import org.jahia.modules.formidable.review.model.ActionRun;
import org.jahia.modules.formidable.review.model.ActionState;
import org.jahia.modules.formidable.review.model.AnswerDetail;
import org.jahia.modules.formidable.review.model.AnswerPage;
import org.jahia.modules.formidable.review.model.ReviewRefusal;
import org.jahia.modules.formidable.review.model.ReviewStatus;
import org.jahia.services.content.JCRCallback;
import org.jahia.services.content.JCRNodeIteratorWrapper;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRPropertyWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.usermanager.JahiaUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.jcr.InvalidItemStateException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.RepositoryException;
import javax.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The review rules end to end over a fake store: who may call, what a decision does, and that actions never run twice. */
class DefaultReviewServiceTest {

    private static final String SITE = "shop";
    private static final String ANSWER_ID = "11111111-1111-1111-1111-111111111111";
    private static final String ACTION_ID = "22222222-2222-2222-2222-222222222222";

    private final AtomicReference<ReviewStatus> status = new AtomicReference<>(ReviewStatus.NEW);
    private final Map<String, ActionRun> runs = new LinkedHashMap<>();
    private final HttpServletRequest request = mock(HttpServletRequest.class);

    private static final String FORM_ID = "33333333-3333-3333-3333-333333333333";

    private final List<JCRNodeWrapper> actionNodes = new ArrayList<>();
    private final List<String> opened = new ArrayList<>();
    private JCRSessionWrapper session;
    private JCRSessionWrapper callerSession;
    private JCRSessionWrapper guestSession;
    private JCRNodeWrapper form;
    private JCRNodeWrapper entry;
    private JCRNodeWrapper answerNode;
    private boolean callerMayRead = true;
    private boolean entryExists = true;
    private Answers answers;
    private RunLog runLog;
    private ActionInvoker invoker;
    private FormAction handler;
    private boolean reviewer;
    private DefaultReviewService service;

    @BeforeEach
    void setUp() throws Exception {
        session = mock(JCRSessionWrapper.class);
        callerSession = mock(JCRSessionWrapper.class);
        guestSession = mock(JCRSessionWrapper.class);
        JahiaUser user = mock(JahiaUser.class);
        when(user.getUsername()).thenReturn("alice");
        JCRNodeWrapper site = mock(JCRNodeWrapper.class);
        when(site.isNodeType("jnt:virtualsite")).thenReturn(true);
        when(site.hasPermission("formidableReviewResults")).thenAnswer(i -> reviewer);
        JCRSessionWrapper userSession = mock(JCRSessionWrapper.class);
        when(userSession.getNode("/sites/" + SITE)).thenReturn(site);
        reviewer = true;

        actionNodes.add(actionNode(ACTION_ID, "fmdbmail:sendEmail", "notifyTeam"));
        JCRNodeWrapper list = mock(JCRNodeWrapper.class);
        when(list.getNodes()).thenAnswer(i -> {
            JCRNodeIteratorWrapper fresh = mock(JCRNodeIteratorWrapper.class);
            List<JCRNodeWrapper> pending = new ArrayList<>(actionNodes);
            when(fresh.hasNext()).thenAnswer(n -> !pending.isEmpty());
            when(fresh.nextNode()).thenAnswer(n -> pending.remove(0));
            return fresh;
        });
        form = mock(JCRNodeWrapper.class);
        when(form.getIdentifier()).thenReturn(FORM_ID);
        when(form.isNodeType("fmdbmix:formRoot")).thenReturn(true);
        when(form.getPath()).thenReturn("/sites/" + SITE + "/forms/contact");
        when(session.getNodeByIdentifier(FORM_ID)).thenReturn(form);
        when(form.hasNode("approvalActions")).thenReturn(true);
        when(form.getNode("approvalActions")).thenReturn(list);
        JCRPropertyWrapper parentForm = mock(JCRPropertyWrapper.class);
        when(parentForm.getNode()).thenReturn(form);
        entry = mock(JCRNodeWrapper.class);
        when(entry.isNodeType("fmdb:formResults")).thenReturn(true);
        when(entry.hasProperty("parentForm")).thenReturn(true);
        when(entry.getProperty("parentForm")).thenReturn(parentForm);
        JCRNodeWrapper answer = mock(JCRNodeWrapper.class);
        answerNode = answer;
        when(answer.getParent()).thenReturn(entry);
        when(answer.getIdentifier()).thenReturn(ANSWER_ID);

        answers = mock(Answers.class);
        when(answers.answer(any(), eq(SITE), eq(ANSWER_ID))).thenAnswer(i -> {
            if (i.getArgument(0) == callerSession && !callerMayRead) {
                throw ReviewRefusal.permissionDenied();
            }
            return answer;
        });
        when(answers.resultsEntry(any(), eq(SITE), eq(FORM_ID))).thenAnswer(i -> {
            if (!entryExists || (i.getArgument(0) == callerSession && !callerMayRead)) {
                return null;
            }
            return entry;
        });
        when(answers.page(any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(new AnswerPage(0, new java.util.EnumMap<>(ReviewStatus.class), List.of()));
        when(answers.status(answer)).thenAnswer(i -> status.get());
        when(answers.values(any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(Map.of("email", List.of("a@b.c")));
        when(answers.fileNames(any())).thenReturn(List.of());
        when(answers.summary(any(), org.mockito.ArgumentMatchers.anyInt())).thenAnswer(i -> new org.jahia.modules.formidable.review.model.AnswerSummary(
                ANSWER_ID, null, status.get(), null, null, null, Map.of()));
        doAnswer(i -> {
            status.set(i.getArgument(1));
            return null;
        }).when(answers).writeDecision(eq(answer), any(), any(), anyString(), any(Instant.class));
        doAnswer(i -> {
            status.set(i.getArgument(2));
            return null;
        }).when(answers).writeAssignment(eq(answer), any(), any());

        runLog = mock(RunLog.class);
        when(runLog.read(any())).thenAnswer(i -> new LinkedHashMap<>(runs));
        when(runLog.begin(any(), any(), anyString(), anyString(), anyString(), anyString(), any(Instant.class)))
                .thenAnswer(i -> {
                    String id = i.getArgument(2);
                    long attempts = runs.containsKey(id) ? runs.get(id).attempts() + 1 : 1;
                    runs.put(id, new ActionRun(id, i.getArgument(3), i.getArgument(4), ActionOutcome.RUNNING, null, null,
                            attempts, Instant.now(), i.getArgument(5)));
                    return true;
                });
        doAnswer(i -> {
            String id = i.getArgument(2);
            ActionRun before = runs.get(id);
            runs.put(id, new ActionRun(id, before.actionType(), before.actionName(), i.getArgument(3),
                    i.getArgument(5), i.getArgument(4), before.attempts(), before.ranAt(), before.ranBy()));
            return null;
        }).when(runLog).finish(any(), any(), anyString(), any(), any(), any());

        invoker = mock(ActionInvoker.class);
        handler = mock(FormAction.class);
        when(handler.getNodeType()).thenReturn("fmdbmail:sendEmail");

        ReviewPermission permission = new ReviewPermission(() -> user, () -> userSession, (name, key) -> true);
        service = new DefaultReviewService(permission, new FakeSessions(), answers, runLog, invoker);
        service.bindAction(handler);
    }

    /** Three different sessions, so that a test sees which one a step ran in. */
    private final class FakeSessions implements DefaultReviewService.LiveSessions {
        @Override
        public <T> T asSystem(Locale locale, JCRCallback<T> callback) throws RepositoryException {
            opened.add("system");
            return callback.doInJCR(session);
        }

        @Override
        public <T> T asCaller(Locale locale, JCRCallback<T> callback) throws RepositoryException {
            opened.add("caller");
            return callback.doInJCR(callerSession);
        }

        @Override
        public <T> T asGuest(Locale locale, JCRCallback<T> callback) throws RepositoryException {
            opened.add("guest");
            return callback.doInJCR(guestSession);
        }
    }

    private static JCRNodeWrapper actionNode(String id, String type, String name) throws Exception {
        JCRNodeWrapper action = mock(JCRNodeWrapper.class);
        when(action.isNodeType("fmdbmix:formAction")).thenReturn(true);
        when(action.getIdentifier()).thenReturn(id);
        when(action.getPrimaryNodeTypeName()).thenReturn(type);
        when(action.getName()).thenReturn(name);
        return action;
    }

    @Test
    void aCallerWithoutThePermissionIsRefusedAndNothingIsOpened() {
        reviewer = false;
        assertThrows(ReviewRefusal.class, () -> service.decide(SITE, ANSWER_ID, "approved", null, request));
        assertThrows(ReviewRefusal.class, () -> service.answers(SITE, ANSWER_ID, null, 0, 10));
        assertThrows(ReviewRefusal.class, () -> service.assign(SITE, ANSWER_ID, "bob"));
        assertThrows(ReviewRefusal.class, () -> service.retry(SITE, ANSWER_ID, request));
        assertFalse(service.canReview(SITE));
        assertEquals(List.of(), opened, "no session of any kind without the permission");
        verifyNoInteractions(invoker);
    }

    @Test
    void approvingRunsTheActionOnceAndRecordsIt() throws Exception {
        AnswerDetail detail = service.decide(SITE, ANSWER_ID, "approved", "ok", request);
        assertEquals(ReviewStatus.APPROVED, status.get());
        verify(invoker, times(1)).invoke(any(), any(), any());
        assertEquals(ActionOutcome.SUCCESS, runs.get(ACTION_ID).outcome());
        assertEquals(1, detail.actions().size());
        assertEquals(ActionOutcome.SUCCESS, detail.actions().get(0).run().outcome());
    }

    @Test
    void approvingTwiceDoesNotRunTheActionAgain() throws Exception {
        service.decide(SITE, ANSWER_ID, "approved", null, request);
        service.decide(SITE, ANSWER_ID, "approved", null, request);
        verify(invoker, times(1)).invoke(any(), any(), any());
    }

    @Test
    void rejectingRunsNoActionAndAnApprovalAfterwardsIsRefused() {
        service.decide(SITE, ANSWER_ID, "rejected", "no", request);
        assertEquals(ReviewStatus.REJECTED, status.get());
        verifyNoInteractions(invoker);
        assertThrows(ReviewRefusal.class, () -> service.decide(SITE, ANSWER_ID, "approved", null, request));
        verifyNoInteractions(invoker);
    }

    @Test
    void aFailedActionIsRecordedAndRetryRunsItAgainOnly() throws Exception {
        doAnswer(i -> {
            throw new FormActionException("mail server down", 502);
        }).doAnswer(i -> null).when(invoker).invoke(any(), any(), any());
        AnswerDetail failed = service.decide(SITE, ANSWER_ID, "approved", null, request);
        assertEquals(ReviewStatus.APPROVED, status.get(), "the decision stands when an action fails");
        assertEquals(ActionOutcome.ERROR, failed.actions().get(0).run().outcome());
        assertTrue(failed.actions().get(0).run().message().contains("mail server down"));

        AnswerDetail retried = service.retry(SITE, ANSWER_ID, request);
        assertEquals(ActionOutcome.SUCCESS, retried.actions().get(0).run().outcome());
        assertEquals(2, retried.actions().get(0).run().attempts());

        service.retry(SITE, ANSWER_ID, request);
        verify(invoker, times(2)).invoke(any(), any(), any());
    }

    @Test
    void retryIsRefusedForAnAnswerThatIsNotApproved() throws Exception {
        assertThrows(ReviewRefusal.class, () -> service.retry(SITE, ANSWER_ID, request));
        verify(invoker, never()).invoke(any(), any(), any());
    }

    @Test
    void anActionNoModuleRunsIsRecordedAsAnError() {
        service.unbindAction(handler);
        AnswerDetail detail = service.decide(SITE, ANSWER_ID, "approved", null, request);
        assertEquals(ActionOutcome.ERROR, detail.actions().get(0).run().outcome());
        assertFalse(detail.actions().get(0).handlerAvailable());
        verifyNoInteractions(invoker);
    }

    @Test
    void assigningMovesANewAnswerInReviewAndAFinalOneIsRefused() {
        AnswerDetail assigned = service.assign(SITE, ANSWER_ID, "bob");
        assertEquals(ReviewStatus.IN_REVIEW, status.get());
        assertEquals(ANSWER_ID, assigned.summary().id());
        service.decide(SITE, ANSWER_ID, "rejected", null, request);
        assertThrows(ReviewRefusal.class, () -> service.assign(SITE, ANSWER_ID, "bob"));
    }

    @Test
    void anAssigneeWhoCannotReviewIsRefused() {
        ReviewPermission strict = new ReviewPermission(() -> {
            JahiaUser user = mock(JahiaUser.class);
            when(user.getUsername()).thenReturn("alice");
            return user;
        }, () -> {
            JCRSessionWrapper s = mock(JCRSessionWrapper.class);
            JCRNodeWrapper site = mock(JCRNodeWrapper.class);
            when(site.isNodeType("jnt:virtualsite")).thenReturn(true);
            when(site.hasPermission("formidableReviewResults")).thenReturn(true);
            when(s.getNode("/sites/" + SITE)).thenReturn(site);
            return s;
        }, (name, key) -> false);
        DefaultReviewService other = new DefaultReviewService(strict, new FakeSessions(), answers, runLog, invoker);
        assertThrows(ReviewRefusal.class, () -> other.assign(SITE, ANSWER_ID, "mallory"));
        assertEquals(ReviewStatus.NEW, status.get());
    }

    @Test
    void anUnknownDecisionIsRefusedBeforeAnythingIsOpened() {
        assertThrows(ReviewRefusal.class, () -> service.decide(SITE, ANSWER_ID, "maybe", null, request));
        assertEquals(List.of(), opened);
    }

    @Test
    void aReviewerWhoCannotReadTheAnswerInResultsIsRefusedOnEveryCallAndNothingIsWritten() throws Exception {
        callerMayRead = false;
        for (org.junit.jupiter.api.function.Executable call : List.<org.junit.jupiter.api.function.Executable>of(
                () -> service.answers(SITE, FORM_ID, null, 0, 10),
                () -> service.answer(SITE, ANSWER_ID),
                () -> service.assign(SITE, ANSWER_ID, "bob"),
                () -> service.decide(SITE, ANSWER_ID, "approved", null, request),
                () -> service.retry(SITE, ANSWER_ID, request),
                () -> service.approvalActions(SITE, FORM_ID))) {
            ReviewRefusal refused = assertThrows(ReviewRefusal.class, call);
            assertEquals("denied", refused.code());
        }
        assertFalse(opened.contains("guest"), "no action session");
        verify(answers, never()).writeDecision(any(), any(), any(), anyString(), any(Instant.class));
        verify(answers, never()).writeAssignment(any(), any(), any());
        verifyNoInteractions(invoker);
        verify(session, never()).save();
        assertEquals(ReviewStatus.NEW, status.get());
    }

    @Test
    void theAnswersOfAFormAreReadInTheCallersSessionAndNotTheSystemOne() throws Exception {
        service.answers(SITE, FORM_ID, null, 0, 10);
        assertEquals(List.of("caller"), opened);
        verify(answers).page(eq(callerSession), any(), any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void aFormWithNoAnswerYetIsEmptyAndAFormTheCallerCannotReadIsDenied() {
        entryExists = false;
        AnswerPage empty = service.answers(SITE, FORM_ID, null, 0, 10);
        assertEquals(0, empty.totalCount());
        assertTrue(empty.answers().isEmpty());
        entryExists = true;
        callerMayRead = false;
        assertThrows(ReviewRefusal.class, () -> service.answers(SITE, FORM_ID, null, 0, 10));
    }

    @Test
    void theWriteRunsInTheSystemSessionOnlyAfterTheCallersReadSucceeded() {
        service.assign(SITE, ANSWER_ID, "bob");
        assertEquals("caller", opened.get(0));
        assertTrue(opened.contains("system"));
        assertFalse(opened.contains("guest"));
    }

    @Test
    void anActionNeverGetsASystemSessionButAFreshGuestOneForEachAction() throws Exception {
        actionNodes.add(actionNode("44444444-4444-4444-4444-444444444444", "fmdbmail:sendEmail", "second"));
        List<JCRSessionWrapper> given = new ArrayList<>();
        doAnswer(i -> {
            given.add(((ActionInvoker.Call) i.getArgument(0)).session());
            return null;
        }).when(invoker).invoke(any(), any(), any());
        service.decide(SITE, ANSWER_ID, "approved", null, request);
        assertEquals(2, given.size());
        for (JCRSessionWrapper each : given) {
            assertSame(guestSession, each);
            assertNotSame(session, each, "never the system session");
            assertNotSame(callerSession, each);
        }
        assertEquals(2, opened.stream().filter("guest"::equals).count(), "one guest session per action");
    }

    @Test
    void aFirstActionThatFailsStopsTheListSoTheSecondDoesNotRun() throws Exception {
        actionNodes.add(actionNode("44444444-4444-4444-4444-444444444444", "fmdbmail:sendEmail", "second"));
        doAnswer(i -> {
            throw new FormActionException("mail server down", 502);
        }).when(invoker).invoke(any(), any(), any());
        AnswerDetail detail = service.decide(SITE, ANSWER_ID, "approved", null, request);
        verify(invoker, times(1)).invoke(any(), any(), any());
        assertEquals(ActionOutcome.ERROR, detail.actions().get(0).run().outcome());
        assertNull(detail.actions().get(1).run(), "the second action is still pending");
        verify(guestSession).refresh(false);
    }

    @Test
    void aRunThatAnotherCallHoldsIsReportedAndNeverSilent() throws Exception {
        when(runLog.begin(any(), any(), anyString(), anyString(), anyString(), anyString(), any(Instant.class))).thenReturn(false);
        AnswerDetail detail = service.decide(SITE, ANSWER_ID, "approved", null, request);
        assertEquals("busy", detail.notice());
        verify(invoker, never()).invoke(any(), any(), any());
        assertEquals("busy", service.retry(SITE, ANSWER_ID, request).notice());
    }

    @Test
    void anApprovalOfAFormThatIsNotPublishedIsRefusedBeforeAnythingIsWritten() throws Exception {
        when(entry.hasProperty("parentForm")).thenReturn(false);
        ReviewRefusal refused = assertThrows(ReviewRefusal.class, () -> service.decide(SITE, ANSWER_ID, "approved", null, request));
        assertEquals("formNotPublished", refused.code());
        assertEquals(ReviewStatus.NEW, status.get());
        AnswerDetail detail = service.answer(SITE, ANSWER_ID);
        assertEquals("formNotPublished", detail.actionsProblem());
    }

    @Test
    void aDecisionThatMeetsAConcurrentChangeIsTriedAgainOnceThenRefused() throws Exception {
        doThrow(new InvalidItemStateException()).doAnswer(i -> {
            status.set(i.getArgument(1));
            return null;
        }).when(answers).writeDecision(eq(answerNode), any(), any(), anyString(), any(Instant.class));
        service.decide(SITE, ANSWER_ID, "rejected", null, request);
        assertEquals(ReviewStatus.REJECTED, status.get());
        verify(session).refresh(false);

        status.set(ReviewStatus.NEW);
        doThrow(new InvalidItemStateException()).when(answers).writeDecision(eq(answerNode), any(), any(), anyString(), any(Instant.class));
        ReviewRefusal refused = assertThrows(ReviewRefusal.class, () -> service.decide(SITE, ANSWER_ID, "rejected", null, request));
        assertEquals("changedElsewhere", refused.code());
    }

    @Test
    void aFinalDecisionIsRefusedWithItsCodeAndTheStatus() {
        service.decide(SITE, ANSWER_ID, "rejected", null, request);
        ReviewRefusal refused = assertThrows(ReviewRefusal.class, () -> service.decide(SITE, ANSWER_ID, "approved", null, request));
        assertEquals("decisionFinal", refused.code());
        assertEquals("rejected", refused.params().get("status"));
    }

    @Test
    void theActionsOfAFormComeOnlyFromAFormOfTheSite() throws Exception {
        List<ActionState> states = service.approvalActions(SITE, FORM_ID);
        assertEquals(1, states.size());
        assertFalse(states.get(0).dependsOnSubmitter());

        when(form.getPath()).thenReturn("/sites/other/forms/contact");
        assertThrows(ReviewRefusal.class, () -> service.approvalActions(SITE, FORM_ID));
        when(form.getPath()).thenReturn("/sites/" + SITE + "/forms/contact");
        when(form.isNodeType("fmdbmix:formRoot")).thenReturn(false);
        assertThrows(ReviewRefusal.class, () -> service.approvalActions(SITE, FORM_ID));
        when(form.isNodeType("fmdbmix:formRoot")).thenReturn(true);
        when(session.getNodeByIdentifier(FORM_ID)).thenThrow(new ItemNotFoundException());
        assertEquals("denied", assertThrows(ReviewRefusal.class, () -> service.approvalActions(SITE, FORM_ID)).code());
    }

    @Test
    void anActionOfAnUnsupportedTypeIsRecordedWithItsCodeAndTheHandlerNeverRuns() throws Exception {
        actionNodes.clear();
        JCRNodeWrapper redirectNode = actionNode(ACTION_ID, "fmdbred:redirectAction", "go");
        actionNodes.add(redirectNode);
        when(guestSession.getNodeByIdentifier(ACTION_ID)).thenReturn(redirectNode);
        FormAction redirect = mock(FormAction.class);
        when(redirect.getNodeType()).thenReturn("fmdbred:redirectAction");
        DefaultReviewService real = new DefaultReviewService(
                new ReviewPermission(() -> {
                    JahiaUser alice = mock(JahiaUser.class);
                    when(alice.getUsername()).thenReturn("alice");
                    return alice;
                }, () -> {
                    JCRSessionWrapper s = mock(JCRSessionWrapper.class);
                    JCRNodeWrapper site = mock(JCRNodeWrapper.class);
                    when(site.isNodeType("jnt:virtualsite")).thenReturn(true);
                    when(site.hasPermission("formidableReviewResults")).thenReturn(true);
                    when(s.getNode("/sites/" + SITE)).thenReturn(site);
                    return s;
                }, (name, key) -> true), new FakeSessions(), answers, runLog, new ActionInvoker());
        real.bindAction(redirect);
        AnswerDetail detail = real.decide(SITE, ANSWER_ID, "approved", null, request);
        assertEquals(ReviewStatus.APPROVED, status.get());
        ActionRun run = detail.actions().get(0).run();
        assertEquals(ActionOutcome.ERROR, run.outcome());
        assertEquals("dependsOnSubmitter", run.messageKey());
        assertTrue(detail.actions().get(0).dependsOnSubmitter());
        verify(redirect, never()).execute(any(), any(), any(), any(), any());
        assertNotNull(run.message());
    }

    @Test
    void aBlockedActionOnOneAnswerDoesNotBlockAnotherAnswerOfTheSameStripe() throws Exception {
        String other = sameStripeAs(ANSWER_ID);
        when(answers.answer(any(), eq(SITE), eq(other))).thenReturn(answerNode);
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        doAnswer(i -> {
            entered.countDown();
            release.await();
            return null;
        }).when(invoker).invoke(any(), any(), any());
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<?> blocked = pool.submit(() -> service.decide(SITE, ANSWER_ID, "approved", null, request));
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
            status.set(ReviewStatus.NEW);
            java.util.concurrent.Future<?> free = pool.submit(() -> service.assign(SITE, other, "bob"));
            free.get(3, java.util.concurrent.TimeUnit.SECONDS);
            release.countDown();
            blocked.get(5, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private static String sameStripeAs(String id) {
        int stripe = Math.floorMod(id.hashCode(), 64);
        for (int n = 0; ; n++) {
            String candidate = String.format("55555555-5555-5555-5555-%012d", n);
            if (!candidate.equals(id) && Math.floorMod(candidate.hashCode(), 64) == stripe) {
                return candidate;
            }
        }
    }

    @Test
    void aRepositoryFailureWhileLoadingTheAnswerLeavesTheRunFinishedAsAnError() throws Exception {
        when(answers.values(any(), org.mockito.ArgumentMatchers.anyInt())).thenThrow(new RepositoryException("boom"));
        AnswerDetail detail = service.decide(SITE, ANSWER_ID, "approved", null, request);
        assertEquals(ReviewStatus.APPROVED, status.get());
        assertEquals(ActionOutcome.ERROR, runs.get(ACTION_ID).outcome());
        assertEquals(ActionOutcome.ERROR, detail.actions().get(0).run().outcome());
        verify(invoker, never()).invoke(any(), any(), any());
    }
}
