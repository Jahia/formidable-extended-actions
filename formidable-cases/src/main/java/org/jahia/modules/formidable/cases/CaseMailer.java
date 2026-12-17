package org.jahia.modules.formidable.cases;

import org.jahia.services.mail.MailService;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.component.annotations.ReferenceCardinality;
import org.osgi.service.component.annotations.ReferencePolicy;
import org.osgi.service.component.annotations.ReferencePolicyOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Sends the module's e-mails through Jahia's {@link MailService}, which queues the message: a delivery failure on the
 * asynchronous path is logged by the platform and does not reach this class. The recipient has been through
 * {@link EmailAddress#parse}; the subject and the text are the module's own, with a form title the contributor wrote and a
 * reference the server generated, never anything a visitor typed. Nothing is logged but the outcome.
 *
 * <p>The request thread takes the class loader of the mail {@code Session} for the call (CLAUDE.md, the mail case of
 * rule 15) and gives its own back in {@code finally}. The only field is an atomic reference to the optional, dynamic
 * service; thread-safe.</p>
 */
@Component(service = Mailer.class, immediate = true)
public class CaseMailer implements Mailer {

    private static final Logger log = LoggerFactory.getLogger(CaseMailer.class);

    private final AtomicReference<MailService> mail = new AtomicReference<>();

    /** @param service Jahia's mail service, when present */
    @Reference(cardinality = ReferenceCardinality.OPTIONAL, policy = ReferencePolicy.DYNAMIC,
            policyOption = ReferencePolicyOption.GREEDY, unbind = "unbindMailService")
    public void bindMailService(MailService service) {
        mail.set(service);
    }

    /** @param service the service that went away */
    public void unbindMailService(MailService service) {
        mail.compareAndSet(service, null);
    }

    @Override
    public boolean send(String to, String subject, String text) {
        MailService service = mail.get();
        if (service == null || !service.isEnabled()) {
            return false;
        }
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(javax.mail.Session.class.getClassLoader());
            service.sendMessage(service.defaultSender(), to, null, null, subject, text, null);
            return true;
        } catch (RuntimeException e) {
            // the exception message may quote the recipient address: log the type only
            log.warn("[formidable-cases] The mail service refused an e-mail ({})", e.getClass().getSimpleName());
            return false;
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
