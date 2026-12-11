package org.jahia.modules.formidable.cases;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Modified;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.metatype.annotations.Designate;

import java.time.Clock;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The module's settings and its flow, shared by the Case step action and the views. The settings are one immutable
 * {@link CasesSettings} replaced whole when the {@code .cfg} changes; the flow holds the per-user limit of new cases.
 * No per-request state.
 *
 * <p>Thread-safe: the snapshot is an atomic reference, the flow synchronises itself.</p>
 */
@Component(service = CasesService.class, configurationPid = CasesConfig.PID, immediate = true)
@Designate(ocd = CasesConfig.class)
public class CasesService {

    private final AtomicReference<CasesSettings> settings = new AtomicReference<>(CasesSettings.DEFAULTS);
    private CaseRepository repository;
    private CaseFlow flow;

    /** @param repository where the cases live */
    @Reference
    public void setRepository(CaseRepository repository) {
        this.repository = repository;
    }

    /**
     * Reads the configuration, on activation and on every change of the {@code .cfg}.
     *
     * @param config the typed configuration
     */
    @Activate
    @Modified
    public void apply(CasesConfig config) {
        settings.set(CasesSettings.from(config));
        if (flow == null) {
            flow = new CaseFlow(repository, Clock.systemUTC());
        }
    }

    /** @return the current settings, to read once per call */
    public CasesSettings settings() {
        return settings.get();
    }

    /** @return the rules of a step */
    public CaseFlow flow() {
        return flow;
    }

    /** @return where the cases live */
    public CaseRepository repository() {
        return repository;
    }
}
