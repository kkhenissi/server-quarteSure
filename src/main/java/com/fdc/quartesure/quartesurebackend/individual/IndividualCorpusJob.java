package com.fdc.quartesure.quartesurebackend.individual;

import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import java.util.concurrent.*;

@Service
public class IndividualCorpusJob {
    static final int MAX = 500;
    private final ChevalPerformanceSyncService sync;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new SynchronousQueue<>(), task -> new Thread(task, "individual-corpus"));
    private volatile Run last = new Run("IDLE", 0, 0, 0, 0, null);

    public record Run(String state, int updated, int unchanged, int failed, long durationMs, String lastError) {}
    public record Status(ChevalPerformanceSyncService.Progress corpus, Run batch) {}
    public enum Start { ACCEPTED, BUSY, UNAVAILABLE }

    public IndividualCorpusJob(ChevalPerformanceSyncService sync) {
        this.sync = sync;
    }

    public CompletableFuture<Start> start(int limit) {
        if (limit < 1 || limit > MAX) throw new IllegalArgumentException("Invalid batch size");
        var admission = new CompletableFuture<Start>();
        try {
            worker.execute(() -> execute(limit, admission));
        } catch (RejectedExecutionException busy) {
            admission.complete(worker.isShutdown() ? Start.UNAVAILABLE : Start.BUSY);
        }
        return admission;
    }

    private void execute(int limit, CompletableFuture<Start> admission) {
        long started = System.nanoTime();
        try {
            boolean acquired = sync.withCorpusLock(() -> {
                last = new Run("RUNNING", 0, 0, 0, 0, null);
                admission.complete(Start.ACCEPTED);
                int updated = 0, unchanged = 0, failed = 0;
                for (String id : sync.nextIds(limit)) {
                    if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                    switch (sync.syncHorse(id)) {
                        case UPDATED -> updated++;
                        case UNCHANGED -> unchanged++;
                        case FAILED -> failed++;
                    }
                    last = new Run("RUNNING", updated, unchanged, failed, elapsed(started),
                            failed == 0 ? null : "HORSE_SYNC_FAILED");
                }
            });
            if (!acquired) {
                admission.complete(Start.BUSY);
                return;
            }
            finish(last.failed() == 0 ? "COMPLETED" : "COMPLETED_WITH_ERRORS", started, last.lastError());
        } catch (RuntimeException error) {
            if (!admission.isDone()) {
                last = new Run("FAILED", 0, 0, 0, elapsed(started), "LOCK_UNAVAILABLE");
                admission.complete(Start.UNAVAILABLE);
            } else {
                finish("FAILED", started, "BATCH_INTERRUPTED");
            }
        }
    }

    private void finish(String state, long started, String error) {
        last = new Run(state, last.updated(), last.unchanged(), last.failed(), elapsed(started), error);
    }

    private static long elapsed(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    public Status status() {
        var progress = sync.progress();
        Run run = last;
        if (progress.runningMs() != null) {
            run = "RUNNING".equals(run.state())
                    ? new Run("RUNNING", run.updated(), run.unchanged(), run.failed(), progress.runningMs(), run.lastError())
                    : new Run("RUNNING_REMOTE", 0, 0, 0, progress.runningMs(), null);
        }
        return new Status(progress, run);
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
