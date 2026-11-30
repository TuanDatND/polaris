package com.cloud.polaris.reconcile.worker;

import com.cloud.polaris.reconcile.config.ReconcileProperties;
import com.cloud.polaris.reconcile.service.ReconcileQueueService;
import com.cloud.polaris.reconcile.service.model.ClaimedReconcileRequest;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

class ReconcileLeaseHeartbeatWorkerTest {

    private ReconcileLeaseHeartbeatWorker heartbeatWorker;

    @AfterEach
    void tearDown() throws InterruptedException {
        if (heartbeatWorker != null) {
            heartbeatWorker.requestStop();
            if (!heartbeatWorker.awaitTermination(2, TimeUnit.SECONDS)) {
                heartbeatWorker.forceStop();
            }
        }
    }

    @Test
    void should_RenewLeasePeriodically_andStopWhenHandleClosed() throws Exception {
        ReconcileQueueService queueService = Mockito.mock(ReconcileQueueService.class);
        ReconcileProperties properties = properties(
                Duration.ofMillis(20),
                Duration.ofMillis(100),
                Duration.ofSeconds(5)
        );
        heartbeatWorker = new ReconcileLeaseHeartbeatWorker(queueService, properties);
        heartbeatWorker.start();

        ClaimedReconcileRequest claimed = claimedRequest();
        CountDownLatch twoRenewals = new CountDownLatch(2);
        AtomicInteger calls = new AtomicInteger();

        when(queueService.renewLease(eq(claimed), any(Duration.class))).thenAnswer(invocation -> {
            calls.incrementAndGet();
            twoRenewals.countDown();
            return true;
        });

        try (ReconcileLeaseHeartbeatWorker.LeaseHeartbeatHandle ignored =
                     heartbeatWorker.startHeartbeat(claimed)) {
            assertThat(twoRenewals.await(2, TimeUnit.SECONDS)).isTrue();
        }

        int callsAfterClose = calls.get();
        Thread.sleep(80);
        assertThat(calls.get()).isLessThanOrEqualTo(callsAfterClose + 1);
    }

    @Test
    void should_StopRenewing_whenLeaseOwnershipIsLost() throws Exception {
        ReconcileQueueService queueService = Mockito.mock(ReconcileQueueService.class);
        ReconcileProperties properties = properties(
                Duration.ofMillis(20),
                Duration.ofMillis(100),
                Duration.ofSeconds(5)
        );
        heartbeatWorker = new ReconcileLeaseHeartbeatWorker(queueService, properties);
        heartbeatWorker.start();

        ClaimedReconcileRequest claimed = claimedRequest();
        CountDownLatch firstCall = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();

        when(queueService.renewLease(eq(claimed), any(Duration.class))).thenAnswer(invocation -> {
            calls.incrementAndGet();
            firstCall.countDown();
            return false;
        });

        try (ReconcileLeaseHeartbeatWorker.LeaseHeartbeatHandle ignored =
                     heartbeatWorker.startHeartbeat(claimed)) {
            assertThat(firstCall.await(2, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(80);
            assertThat(calls.get()).isEqualTo(1);
        }
    }

    @Test
    void should_ContinueRenewing_afterTransientException() throws Exception {
        ReconcileQueueService queueService = Mockito.mock(ReconcileQueueService.class);
        ReconcileProperties properties = properties(
                Duration.ofMillis(20),
                Duration.ofMillis(100),
                Duration.ofSeconds(5)
        );
        heartbeatWorker = new ReconcileLeaseHeartbeatWorker(queueService, properties);
        heartbeatWorker.start();

        ClaimedReconcileRequest claimed = claimedRequest();
        CountDownLatch recoveredCall = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();

        when(queueService.renewLease(eq(claimed), any(Duration.class))).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                throw new RuntimeException("transient DB timeout");
            }
            recoveredCall.countDown();
            return true;
        });

        try (ReconcileLeaseHeartbeatWorker.LeaseHeartbeatHandle ignored =
                     heartbeatWorker.startHeartbeat(claimed)) {
            assertThat(recoveredCall.await(2, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(calls.get()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void should_StopRenewing_afterMaxCycleDurationReached() throws Exception {
        ReconcileQueueService queueService = Mockito.mock(ReconcileQueueService.class);
        ReconcileProperties properties = properties(
                Duration.ofMillis(20),
                Duration.ofMillis(60),
                Duration.ofMillis(90)
        );
        heartbeatWorker = new ReconcileLeaseHeartbeatWorker(queueService, properties);
        heartbeatWorker.start();

        ClaimedReconcileRequest claimed = claimedRequest();
        CountDownLatch firstRenewal = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();

        when(queueService.renewLease(eq(claimed), any(Duration.class))).thenAnswer(invocation -> {
            Duration requested = invocation.getArgument(1);
            assertThat(requested).isLessThanOrEqualTo(Duration.ofMillis(60));
            calls.incrementAndGet();
            firstRenewal.countDown();
            return true;
        });

        try (ReconcileLeaseHeartbeatWorker.LeaseHeartbeatHandle ignored =
                     heartbeatWorker.startHeartbeat(claimed)) {
            assertThat(firstRenewal.await(2, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(160);
            int callsAfterDeadline = calls.get();
            Thread.sleep(80);
            assertThat(calls.get()).isEqualTo(callsAfterDeadline);
        }
    }

    @Test
    void should_RejectProperties_whenMaxCycleDurationShorterThanLeaseDuration() {
        assertThatThrownBy(() -> properties(
                Duration.ofSeconds(10),
                Duration.ofMinutes(2),
                Duration.ofSeconds(30)
        ))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("max-cycle-duration must be at least lease-duration");
    }

    private ClaimedReconcileRequest claimedRequest() {
        return new ClaimedReconcileRequest(UUID.randomUUID(), 1L, UUID.randomUUID());
    }

    private ReconcileProperties properties(
            Duration heartbeatInterval,
            Duration leaseDuration,
            Duration maxCycleDuration
    ) {
        return new ReconcileProperties(
                "worker-test",
                leaseDuration,
                10,
                1,
                Duration.ofMillis(50),
                Duration.ofMillis(50),
                Duration.ofSeconds(2),
                heartbeatInterval,
                maxCycleDuration
        );
    }
}
