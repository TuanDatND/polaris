package com.cloud.polaris.reconcile.worker;

import com.cloud.polaris.reconcile.config.ReconcileProperties;
import com.cloud.polaris.reconcile.service.ReconcileQueueService;
import com.cloud.polaris.reconcile.service.model.ClaimedReconcileRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RequiredArgsConstructor
@Slf4j
public class ReconcileLeaseHeartbeatWorker {

    private final ReconcileQueueService queueService;
    private final ReconcileProperties properties;

    private volatile ScheduledThreadPoolExecutor executor;

    public interface LeaseHeartbeatHandle extends AutoCloseable {
        @Override
        void close();
    }

    public synchronized void start() {
        if (executor != null) {
            if (!executor.isShutdown()) {
                return;
            }
            if (!executor.isTerminated()) {
                throw new IllegalStateException(
                        "Previous heartbeat executor has not terminated"
                );
            }
        }

        ScheduledThreadPoolExecutor candidate = new ScheduledThreadPoolExecutor(
                1,
                Thread.ofPlatform()
                        .name("reconcile-heartbeat-", 0)
                        .factory()
        );
        candidate.setRemoveOnCancelPolicy(true);
        candidate.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
        candidate.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);

        executor = candidate;
    }

    public LeaseHeartbeatHandle startHeartbeat(ClaimedReconcileRequest claimed) {
        Objects.requireNonNull(claimed, "claimed must not be null");

        ScheduledThreadPoolExecutor current = executor;
        if (current == null || current.isShutdown()) {
            return () -> {};
        }

        Instant deadline = Instant.now().plus(properties.maxCycleDuration());
        AtomicBoolean stopped = new AtomicBoolean(false);
        AtomicReference<ScheduledFuture<?>> futureRef = new AtomicReference<>();

        LeaseHeartbeatHandle handle = () -> {
            if (stopped.compareAndSet(false, true)) {
                ScheduledFuture<?> future = futureRef.get();
                if (future != null) {
                    future.cancel(false);
                }
            }
        };

        long intervalMillis = properties.heartbeatInterval().toMillis();
        try {
            ScheduledFuture<?> future = current.scheduleWithFixedDelay(
                    () -> renewSafely(claimed, deadline, stopped, handle),
                    intervalMillis,
                    intervalMillis,
                    TimeUnit.MILLISECONDS
            );
            futureRef.set(future);

            if (stopped.get()) {
                future.cancel(false);
            }
            return handle;
        } catch (RejectedExecutionException exception) {
            log.debug(
                    "Heartbeat scheduler is shutting down; skipping heartbeat for instance {}",
                    claimed.instanceId()
            );
            return () -> {};
        }
    }

    public synchronized void requestStop() {
        if (executor != null) {
            executor.shutdown();
        }
    }

    public boolean awaitTermination(
            long timeout,
            TimeUnit unit
    ) throws InterruptedException {
        ScheduledThreadPoolExecutor current = executor;
        return current == null || current.awaitTermination(timeout, unit);
    }

    public synchronized void forceStop() {
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    private void renewSafely(
            ClaimedReconcileRequest claimed,
            Instant deadline,
            AtomicBoolean stopped,
            LeaseHeartbeatHandle handle
    ) {
        if (stopped.get()) {
            return;
        }

        try {
            Instant now = Instant.now();
            Duration remaining = Duration.between(now, deadline);

            if (remaining.compareTo(Duration.ofMillis(1)) < 0) {
                log.warn(
                        "Reconcile heartbeat stopped after reaching maxCycleDuration for instance {}",
                        claimed.instanceId()
                );
                handle.close();
                return;
            }

            Duration effectiveLeaseDuration = remaining.compareTo(properties.leaseDuration()) < 0
                    ? remaining
                    : properties.leaseDuration();

            boolean renewed = queueService.renewLease(claimed, effectiveLeaseDuration);
            if (!renewed) {
                log.debug(
                        "Stopping heartbeat for instance {} because lease is no longer owned",
                        claimed.instanceId()
                );
                handle.close();
            }
        } catch (Exception exception) {
            log.warn(
                    "Reconcile heartbeat failed for instance {}; will retry on next interval",
                    claimed.instanceId(),
                    exception
            );
        }
    }
}
