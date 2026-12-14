package org.jahia.modules.formidable.drafts;

import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Deletes the drafts older than the retention, on every site: a first run five minutes after the module starts, then
 * every {@code cleanupIntervalMinutes}. A single daemon thread wakes every minute and runs the cleanup when the interval
 * has passed since the last run, reading the interval and the retention from {@link DraftService} each time, so a change
 * of the {@code .cfg} applies at the next tick. The thread is stopped on deactivation. On a cluster every node runs it; the work is idempotent: a draft another node already
 * deleted is skipped, and when another node deletes a draft while a batch is being saved, that batch is dropped (the
 * session is refreshed) and the cleanup goes on with the next one.
 *
 * <p>The server also refuses to restore a draft older than the retention, so a late cleanup never resurrects one.</p>
 */
@Component(service = DraftCleanup.class, immediate = true)
public class DraftCleanup {

    private static final Logger log = LoggerFactory.getLogger(DraftCleanup.class);
    private static final long FIRST_RUN_MINUTES = 5;
    private static final long TICK_MINUTES = 1;

    private final AtomicReference<ScheduledExecutorService> executor = new AtomicReference<>();
    private final AtomicReference<ScheduledFuture<?>> ticks = new AtomicReference<>();
    private final AtomicReference<Instant> nextRun = new AtomicReference<>(Instant.MAX);
    private final AtomicReference<DraftService> service = new AtomicReference<>();
    private final AtomicReference<DraftStore> store = new AtomicReference<>();

    /** @param draftService the settings holder */
    @Reference
    public void setService(DraftService draftService) {
        service.set(draftService);
    }

    /** @param draftStore the draft store */
    @Reference
    public void setStore(DraftStore draftStore) {
        store.set(draftStore);
    }

    /** Starts the schedule. */
    @Activate
    public void activate() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "formidable-drafts-cleanup");
            thread.setDaemon(true);
            return thread;
        });
        executor.set(scheduler);
        nextRun.set(Instant.now().plus(Duration.ofMinutes(FIRST_RUN_MINUTES)));
        try {
            ticks.set(scheduler.scheduleWithFixedDelay(this::tick, TICK_MINUTES, TICK_MINUTES, TimeUnit.MINUTES));
        } catch (RejectedExecutionException e) {
            log.debug("[formidable-drafts] Cleanup not scheduled: {}", e.getMessage());
        }
    }

    /** Stops the schedule: a run in progress finishes, none starts after. */
    @Deactivate
    public void deactivate() {
        ScheduledFuture<?> pending = ticks.getAndSet(null);
        if (pending != null) {
            pending.cancel(false);
        }
        ScheduledExecutorService scheduler = executor.getAndSet(null);
        if (scheduler != null) {
            scheduler.shutdown();
        }
    }

    private void tick() {
        Instant now = Instant.now();
        if (!now.isBefore(nextRun.get())) {
            nextRun.set(now.plus(Duration.ofMinutes(service.get().settings().cleanupIntervalMinutes())));
            runNow();
        }
    }

    /**
     * Deletes the expired drafts now.
     *
     * @return how many were deleted
     */
    public int runNow() {
        DraftSettings settings = service.get().settings();
        Instant cutoff = Instant.now().minus(Duration.ofDays(settings.retentionDays()));
        try {
            int deleted = store.get().purge(cutoff);
            if (deleted > 0) {
                log.info("[formidable-drafts] Cleanup deleted {} draft(s) saved before {}", deleted, cutoff);
            }
            return deleted;
        } catch (RepositoryException | RuntimeException e) {
            log.warn("[formidable-drafts] Cleanup failed", e);
            return 0;
        }
    }
}
