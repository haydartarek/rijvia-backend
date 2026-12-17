package com.readyroad.readyroadbackend.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.readyroad.readyroadbackend.domain.entity.ExamSimulation;
import com.readyroad.readyroadbackend.domain.repository.ExamSimulationRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ExamExpirySchedulerTest {

    @Test
    void closesAttemptsThatEndedBeforeNow() {
        ExamSimulationRepository repository = mock(ExamSimulationRepository.class);
        Instant now = Instant.parse("2026-12-11T10:00:00Z");
        new ExamExpiryScheduler(repository, Clock.fixed(now, ZoneOffset.UTC)).expireAbandonedExams();

        verify(repository).expireStale(now, ExamSimulation.ExamStatus.IN_PROGRESS, ExamSimulation.ExamStatus.EXPIRED);
    }
}
