package org.jahia.modules.formidable.cases;

import org.jahia.modules.formidable.cases.CaseRecords.CaseRecord;
import org.jahia.services.usermanager.JahiaUser;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The e-mails: who gets one, what it holds, and when it carries a link. */
class CaseNotifierTest {

    private record Sent(String to, String subject, String body) {
    }

    private final List<Sent> sent = new ArrayList<>();
    private final Mailer mailer = (to, subject, text) -> sent.add(new Sent(to, subject, text));

    private final GroupDirectory directory = new GroupDirectory() {
        @Override public Actor actorOf(JahiaUser user, String siteKey) { return new Actor(null, java.util.Set.of()); }
        @Override public List<String> emailsOfGroup(String siteKey, String group, int max) {
            return "managers".equals(group) ? List.of("a@example.com", "b@example.com", "c@example.com").subList(0, Math.min(3, max)) : List.of();
        }
        @Override public Optional<String> emailOfUser(String username) {
            return "alice".equals(username) ? Optional.of("alice@example.com") : Optional.empty();
        }
    };

    private CaseNotifier notifier() {
        CaseNotifier notifier = new CaseNotifier();
        notifier.setDirectory(directory);
        notifier.setMailer(mailer);
        return notifier;
    }

    private static CaseRecord aCase(CaseStatus status, String group) {
        return new CaseRecord("SR-2026-000001", "loan", "alice", "Loan\r\nBcc: evil@example.com", status, 2, group, "page", Instant.EPOCH, Instant.EPOCH, "pt");
    }

    @Test
    void theNextGroupIsMailedOneMessageEach() {
        CasesSettings settings = new CasesSettings("", 2, 20, 100, 10);
        int count = notifier().afterStep("shop", Locale.ENGLISH, settings, aCase(CaseStatus.WAITING_APPROVAL, "managers"), Optional.empty());
        assertEquals(2, count, "capped at maxMailRecipients");
        assertEquals("a@example.com", sent.get(0).to());
        assertEquals("b@example.com", sent.get(1).to());
        assertTrue(sent.get(0).subject().contains("SR-2026-000001"));
        assertFalse(sent.get(0).subject().contains("\n"), "no line break reaches a header");
        assertFalse(sent.get(0).body().contains("\r"), "the form title is one line");
    }

    @Test
    void noOriginMeansNoLinkAndAnOriginMeansOne() {
        notifier().afterStep("shop", Locale.ENGLISH, new CasesSettings("", 5, 20, 100, 10),
                aCase(CaseStatus.IN_PROGRESS, "managers"), Optional.of("/en/sites/shop/home/step2.html"));
        assertFalse(sent.get(0).body().contains("http"), "no origin configured: no link");
        sent.clear();
        notifier().afterStep("shop", Locale.ENGLISH, new CasesSettings("https://www.example.com", 5, 20, 100, 10),
                aCase(CaseStatus.IN_PROGRESS, "managers"), Optional.of("/en/sites/shop/home/step2.html"));
        assertTrue(sent.get(0).body().contains("https://www.example.com/en/sites/shop/home/step2.html?case=SR-2026-000001"));
    }

    @Test
    void aLinkNeedsAPathToo() {
        notifier().afterStep("shop", Locale.ENGLISH, new CasesSettings("https://www.example.com", 5, 20, 100, 10),
                aCase(CaseStatus.IN_PROGRESS, "managers"), Optional.empty());
        assertFalse(sent.get(0).body().contains("http"));
    }

    @Test
    void theApplicantIsMailedWhenTheCaseIsOver() {
        for (CaseStatus status : new CaseStatus[]{CaseStatus.APPROVED, CaseStatus.REJECTED, CaseStatus.COMPLETED}) {
            sent.clear();
            assertEquals(1, notifier().afterStep("shop", Locale.FRENCH, CasesSettings.DEFAULTS, aCase(status, ""), Optional.empty()));
            assertEquals("alice@example.com", sent.get(0).to());
            assertTrue(sent.get(0).body().contains("SR-2026-000001"));
        }
    }

    @Test
    void theApplicantIsMailedInTheLanguageOfTheCase() {
        notifier().afterStep("shop", Locale.FRENCH, CasesSettings.DEFAULTS, aCase(CaseStatus.COMPLETED, ""), Optional.empty());
        String pt = Texts.of(Locale.forLanguageTag("pt"), "mail.completed.subject");
        String fr = Texts.of(Locale.FRENCH, "mail.completed.subject");
        org.junit.jupiter.api.Assertions.assertNotEquals(pt, fr, "the two languages differ");
        assertTrue(sent.get(0).subject().startsWith(pt.substring(0, pt.indexOf('{'))), sent.get(0).subject());
    }

    @Test
    void nobodyIsMailedWhenThereIsNoAddress() {
        assertEquals(0, notifier().afterStep("shop", Locale.ENGLISH, CasesSettings.DEFAULTS, aCase(CaseStatus.IN_PROGRESS, "nobody"), Optional.empty()));
        assertTrue(sent.isEmpty());
    }
}
