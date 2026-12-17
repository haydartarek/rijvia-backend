package com.readyroad.readyroadbackend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.readyroad.readyroadbackend.dto.response.HomeStatsResponse;
import com.readyroad.readyroadbackend.service.LessonService;
import com.readyroad.readyroadbackend.service.TrafficSignService;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class HomeControllerStatsCacheTest {

    private final TrafficSignService signs = mock(TrafficSignService.class);
    private final LessonService lessons = mock(LessonService.class);
    private final AtomicLong nanos = new AtomicLong(1);
    private final HomeController controller = new HomeController(signs, lessons);

    HomeControllerStatsCacheTest() {
        controller.useClock(nanos::get);
        when(signs.countActiveSigns()).thenReturn(184L);
        when(signs.countActiveDisplayGroups()).thenReturn(40L);
        when(lessons.countActiveLessons()).thenReturn(32L);
    }

    @Test
    void countsAreComputedOncePerMinuteAndRefreshedAfterwards() {
        HomeStatsResponse first = controller.getHomeStats().getBody();
        controller.getHomeStats();
        nanos.addAndGet(59_000_000_000L);
        controller.getHomeStats();

        verify(signs, times(1)).countActiveSigns();
        verify(lessons, times(1)).countActiveLessons();
        assertThat(first).isNotNull();

        when(lessons.countActiveLessons()).thenReturn(33L);
        nanos.addAndGet(2_000_000_000L);
        HomeStatsResponse refreshed = controller.getHomeStats().getBody();

        verify(lessons, times(2)).countActiveLessons();
        assertThat(refreshed).isNotEqualTo(first);
    }
}
