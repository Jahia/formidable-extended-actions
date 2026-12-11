package org.jahia.modules.formidable.offline;

/**
 * What decides whether a form can be filled without a network. A CAPTCHA token comes from a third-party widget that
 * needs the network, is bound to the moment it was solved and works once: no answer can carry it from the offline
 * moment to the moment it is sent, so a form with a CAPTCHA is never offline, whatever its switch says. The answers wait
 * in the browser of one person and are sent under that person's session: a form that guests may submit has no such
 * person, and whoever opens the browser next would send (or read) what a guest left, so only a form that requires a
 * signed-in user ({@code fmdbmix:authenticatedOnlyForm}) can be offline.
 *
 * <p>Pure; thread-safe.</p>
 */
public final class OfflineRules {

    /** Why a form is or is not offline: the code the endpoint and the page script use. */
    public enum Verdict {
        /** The form can be filled offline. */
        OK("ok"),
        /** The form has a CAPTCHA: it needs the network at the moment of the submission. */
        CAPTCHA("captcha"),
        /** The form accepts guests: there is no signed-in person to keep the answers for. */
        GUESTS("guests");

        private final String code;

        Verdict(String code) {
            this.code = code;
        }

        /** @return the short code sent to the browser */
        public String code() {
            return code;
        }

        /** @return whether offline use is available */
        public boolean isOk() {
            return this == OK;
        }
    }

    private OfflineRules() {
    }

    /**
     * @param captcha           whether the form carries the CAPTCHA protection ({@code fmdbmix:captchaProtectedForm})
     * @param authenticatedOnly whether the form refuses guests ({@code fmdbmix:authenticatedOnlyForm})
     * @return the verdict; the CAPTCHA is reported first when both apply
     */
    public static Verdict verdict(boolean captcha, boolean authenticatedOnly) {
        if (captcha) {
            return Verdict.CAPTCHA;
        }
        return authenticatedOnly ? Verdict.OK : Verdict.GUESTS;
    }
}
