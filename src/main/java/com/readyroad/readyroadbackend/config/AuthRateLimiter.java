package com.readyroad.readyroadbackend.config;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * In-memory sliding-window counter used to slow down password guessing,
 * account spam and e-mail flooding on the public authentication endpoints.
 *
 * <p>The state lives in this process only. The backend runs as a single
 * container, so one counter per key is exact. If the backend is ever scaled to
 * several instances, move the counters to a shared store first.
 */
public class AuthRateLimiter {

    private static final int SWEEP_THRESHOLD = 10_000;
    private static final int HARD_KEY_LIMIT = 100_000;

    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();
    private final LongSupplier clockMillis;

    public AuthRateLimiter() {
        this(System::currentTimeMillis);
    }

    AuthRateLimiter(LongSupplier clockMillis) {
        this.clockMillis = clockMillis;
    }

    /** Number of hits for the key inside the window. */
    public int count(String key, Duration window) {
        Deque<Long> deque = hits.get(key);
        if (deque == null) {
            return 0;
        }
        long cutoff = clockMillis.getAsLong() - window.toMillis();
        synchronized (deque) {
            trim(deque, cutoff);
            return deque.size();
        }
    }

    /** Records one hit and returns the number of hits inside the window, including this one. */
    public int hit(String key, Duration window) {
        long now = clockMillis.getAsLong();
        long cutoff = now - window.toMillis();
        if (hits.size() >= SWEEP_THRESHOLD) {
            sweep(now);
        }
        if (hits.size() >= HARD_KEY_LIMIT && !hits.containsKey(key)) {
            // Memory guard: never grow past the limit; treat unknown keys as already full.
            return Integer.MAX_VALUE;
        }
        Deque<Long> deque = hits.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (deque) {
            trim(deque, cutoff);
            deque.addLast(now);
            return deque.size();
        }
    }

    /** Seconds until the oldest hit in the window expires (at least 1). */
    public long retryAfterSeconds(String key, Duration window) {
        Deque<Long> deque = hits.get(key);
        if (deque == null) {
            return 1;
        }
        long now = clockMillis.getAsLong();
        synchronized (deque) {
            Long oldest = deque.peekFirst();
            if (oldest == null) {
                return 1;
            }
            long remaining = oldest + window.toMillis() - now;
            return Math.max(1, (remaining + 999) / 1000);
        }
    }

    private void sweep(long now) {
        // Hits older than the longest window we use (one hour) are useless.
        long cutoff = now - Duration.ofHours(1).toMillis();
        hits.entrySet().removeIf(entry -> {
            Deque<Long> deque = entry.getValue();
            synchronized (deque) {
                trim(deque, cutoff);
                return deque.isEmpty();
            }
        });
    }

    private static void trim(Deque<Long> deque, long cutoff) {
        while (!deque.isEmpty() && deque.peekFirst() <= cutoff) {
            deque.removeFirst();
        }
    }
}
