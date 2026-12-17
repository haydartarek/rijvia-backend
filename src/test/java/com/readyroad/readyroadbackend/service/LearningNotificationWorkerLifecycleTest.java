package com.readyroad.readyroadbackend.service;

import com.readyroad.readyroadbackend.domain.repository.NotificationRepository;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Offline tests for the worker shutdown contract; no real database or provider calls. */
@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class LearningNotificationWorkerLifecycleTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final LearningNotificationTransport transport = mock(LearningNotificationTransport.class);

    @Test
    void disabledAndStoppedWorkerDoesNotStartQueueProcessing() {
        var worker = newWorker();
        var executor = executor(worker);
        try {
            worker.run();
            verifyNoInteractions(jdbc, transport);
            worker.stop();
            assertTrue(executor.isTerminated());
            ReflectionTestUtils.setField(worker, "enabled", true);
            worker.run();
            worker.processQueue();
            worker.stop();
            verifyNoInteractions(jdbc, transport);
        } finally {
            worker.stop();
        }
    }

    @ParameterizedTest(name = "shutdown during delivery phase = {0}")
    @ValueSource(booleans = {false, true})
    void shutdownWaitsForCurrentItemAndDoesNotStartNextItem(boolean deliveryPhase) throws Exception {
        var worker = spy(newWorker());
        var executor = executor(worker);
        var started = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var completed = new AtomicBoolean();
        UUID firstEvent = UUID.randomUUID();
        UUID secondEvent = UUID.randomUUID();
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<UUID>>any()))
                .thenReturn(deliveryPhase ? List.<UUID>of() : List.of(firstEvent, secondEvent));
        when(transport.emailAvailable()).thenReturn(true);
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<Long>>any(), eq(true), eq(false)))
                .thenReturn(List.of(1L, 2L));
        if (deliveryPhase) {
            doAnswer(call -> { finishItem(started, finish, completed); return null; })
                    .when(worker).deliver(1L);
            doNothing().when(worker).deliver(2L);
        } else {
            doAnswer(call -> { finishItem(started, finish, completed); return null; })
                    .when(worker).materialize(firstEvent);
            doNothing().when(worker).materialize(secondEvent);
        }
        ReflectionTestUtils.setField(worker, "enabled", true);
        FutureTask<Void> closing = new FutureTask<>(() -> { worker.stop(); return null; });
        try {
            worker.run();
            assertTrue(started.await(5, TimeUnit.SECONDS), "first item did not start");
            // A scheduler tick during active processing must not enqueue another batch.
            worker.run();
            Thread.ofPlatform().daemon(true).name("worker-lifecycle-test-stop").start(closing);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (!executor.isShutdown() && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }
            assertTrue(executor.isShutdown(), "stop did not reject further submissions");
            assertFalse(closing.isDone(), "stop returned before the current item finished");
            worker.run();
            finish.countDown();
            closing.get(5, TimeUnit.SECONDS);
            assertTrue(completed.get(), "current item did not finish normally");
            assertTrue(executor.isTerminated());
            verify(worker, times(1)).processQueue();
            if (deliveryPhase) {
                verify(worker, times(1)).deliver(1L);
                verify(worker, never()).deliver(2L);
            } else {
                verify(worker, times(1)).materialize(firstEvent);
                verify(worker, never()).materialize(secondEvent);
                verify(worker, never()).deliver(anyLong());
                verify(transport, never()).emailAvailable();
            }
        } finally {
            finish.countDown();
            if (!closing.isDone()) closing.cancel(true);
            worker.stop();
        }
    }

    @Test
    void interruptedProcessingDoesNotQueryDatabase() {
        var worker = newWorker();
        try {
            Thread.currentThread().interrupt();
            worker.processQueue();
            assertTrue(Thread.currentThread().isInterrupted());
            verifyNoInteractions(jdbc, transport);
        } finally {
            Thread.interrupted();
            worker.stop();
        }
    }

    @Test
    void graceTimeoutRequestsForcedShutdownThenWaitsAgain() throws Exception {
        var worker = newWorker();
        var executor = replaceUnusedExecutor(worker);
        when(executor.awaitTermination(30, TimeUnit.SECONDS)).thenReturn(false);
        when(executor.awaitTermination(5, TimeUnit.SECONDS)).thenReturn(true);
        worker.stop();
        var order = inOrder(executor);
        order.verify(executor).shutdown();
        order.verify(executor).awaitTermination(30, TimeUnit.SECONDS);
        order.verify(executor).shutdownNow();
        order.verify(executor).awaitTermination(5, TimeUnit.SECONDS);
        order.verifyNoMoreInteractions();
    }

    @Test
    void interruptedShutdownRequestsForcedShutdownAndRestoresInterruptFlag() throws Exception {
        var worker = newWorker();
        var executor = replaceUnusedExecutor(worker);
        when(executor.awaitTermination(30, TimeUnit.SECONDS)).thenThrow(new InterruptedException("test-only"));
        try {
            worker.stop();
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
        var order = inOrder(executor);
        order.verify(executor).shutdown();
        order.verify(executor).awaitTermination(30, TimeUnit.SECONDS);
        order.verify(executor).shutdownNow();
        order.verifyNoMoreInteractions();
    }

    private LearningNotificationWorker newWorker() {
        return new LearningNotificationWorker(jdbc, mock(NotificationRepository.class),
                transport, mock(PlatformTransactionManager.class));
    }

    private static ExecutorService executor(LearningNotificationWorker worker) {
        return (ExecutorService) ReflectionTestUtils.getField(worker, "deliveryExecutor");
    }

    private static ExecutorService replaceUnusedExecutor(LearningNotificationWorker worker) {
        // Only tests of the timeout branches use a mock executor; real-thread tests above do not.
        worker.stop();
        assertTrue(executor(worker).isTerminated());
        var replacement = mock(ExecutorService.class);
        ReflectionTestUtils.setField(worker, "deliveryExecutor", replacement);
        return replacement;
    }

    private static void finishItem(CountDownLatch started, CountDownLatch finish,
            AtomicBoolean completed) throws InterruptedException {
        started.countDown();
        if (finish.await(8, TimeUnit.SECONDS)) completed.set(true);
    }
}
