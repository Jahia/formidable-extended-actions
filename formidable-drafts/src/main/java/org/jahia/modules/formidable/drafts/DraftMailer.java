package org.jahia.modules.formidable.drafts;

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
 * Sends the resume-link e-mail through Jahia's {@link MailService}, which queues the message: a delivery failure on
 * the asynchronous path is logged by the platform and does not reach this class, so what can be checked here is that
 * the service is bound and enabled. The recipient has already been through {@link EmailAddress#parse}; the subject and
 * the text are the module's own, never anything the visitor wrote, and nothing is logged but the outcome.
 *
 * <p>The only field is an atomic reference to the (optional, dynamic) service; thread-safe.</p>
 */
@Component(service = DraftMailer.class, immediate = true)
public class DraftMailer {

    private static final Logger log = LoggerFactory.getLogger(DraftMailer.class);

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

    /** @return whether an e-mail can be sent now */
    public boolean isAvailable() {
        MailService service = mail.get();
        return service != null && service.isEnabled();
    }

    /**
     * @param to      a checked address
     * @param subject the subject
     * @param text    the plain-text body
     * @return whether the service took the message
     */
    public boolean send(String to, String subject, String text) {
        MailService service = mail.get();
        if (service == null || !service.isEnabled()) {
            return false;
        }
        try {
            service.sendMessage(service.defaultSender(), to, null, null, subject, text, null);
            return true;
        } catch (RuntimeException e) {
            // the exception message may quote the recipient address: log the type only
            log.warn("[formidable-drafts] The mail service refused a resume-link e-mail ({})", e.getClass().getSimpleName());
            return false;
        }
    }
}
