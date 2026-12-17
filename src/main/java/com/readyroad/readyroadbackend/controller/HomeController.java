// src/main/java/com/readyroad/readyroadbackend/controller/HomeController.java
package com.readyroad.readyroadbackend.controller;

import com.readyroad.readyroadbackend.dto.response.HomeStatsResponse;
import com.readyroad.readyroadbackend.service.LessonService;
import com.readyroad.readyroadbackend.service.TrafficSignService;
import lombok.RequiredArgsConstructor;
import java.util.function.LongSupplier;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class HomeController {

    private static final long EXAM_QUESTION_COUNT = 50;
    private static final long SUPPORTED_LANGUAGES_COUNT = 4;

    /** The public counters change only when content is imported or published, so a minute is fresh enough. */
    private static final long STATS_TTL_NANOS = 60_000_000_000L;

    private final TrafficSignService trafficSignService;
    private final LessonService lessonService;

    private final Object statsLock = new Object();
    private LongSupplier nanoClock = System::nanoTime;
    private HomeStatsResponse cachedStats;
    private long cachedAtNanos;

    /** Test hook: replaces the clock used for the cache lifetime. */
    void useClock(LongSupplier clock) {
        this.nanoClock = clock;
    }

    @GetMapping("/")
    public String home() {
        return "RijVia API is running! ✅";
    }

    @GetMapping("/api/home/stats")
    public ResponseEntity<HomeStatsResponse> getHomeStats() {
        long now = nanoClock.getAsLong();
        synchronized (statsLock) {
            if (cachedStats == null || now - cachedAtNanos >= STATS_TTL_NANOS) {
                // Counting loads every active sign; do it once a minute, not on every page view.
                cachedStats = new HomeStatsResponse(
                        EXAM_QUESTION_COUNT,
                        trafficSignService.countActiveSigns(),
                        lessonService.countActiveLessons(),
                        trafficSignService.countActiveDisplayGroups(),
                        SUPPORTED_LANGUAGES_COUNT);
                cachedAtNanos = now;
            }
            return ResponseEntity.ok(cachedStats);
        }
    }
}
