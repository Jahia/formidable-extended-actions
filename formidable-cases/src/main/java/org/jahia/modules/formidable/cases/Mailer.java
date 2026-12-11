package org.jahia.modules.formidable.cases;

/** Sends one plain-text e-mail. Implementations never throw: a refusal is {@code false}. */
public interface Mailer {

    /**
     * @param to      a checked address
     * @param subject one line
     * @param text    the plain-text body
     * @return whether the mail service took the message
     */
    boolean send(String to, String subject, String text);
}
