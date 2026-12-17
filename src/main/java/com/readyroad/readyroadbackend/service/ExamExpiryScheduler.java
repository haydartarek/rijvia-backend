package com.readyroad.readyroadbackend.service;

import com.readyroad.readyroadbackend.domain.entity.ExamSimulation;
import com.readyroad.readyroadbackend.domain.repository.ExamSimulationRepository;
import java.time.Clock;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Marks exam attempts as EXPIRED once their time is over, so they do not stay IN_PROGRESS
 * forever when the learner never comes back. The same transition already happens lazily
 * in {@link ExamService} when the learner returns; this job only closes the abandoned ones.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "readyroad.exams.expiry-job", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class ExamExpiryScheduler {

    private final ExamSimulationRepository exams;
    private final Clock clock;

    @Autowired
    public ExamExpiryScheduler(ExamSimulationRepository exams) {
        this(exams, Clock.systemUTC());
    }

    ExamExpiryScheduler(ExamSimulationRepository exams, Clock clock) {
        this.exams = exams;
        this.clock = clock;
    }

    @Scheduled(cron = "${readyroad.exams.expiry-job.cron:0 */10 * * * *}", zone = "UTC")
    @Transactional
    public void expireAbandonedExams() {
        int closed = exams.expireStale(clock.instant(),
                ExamSimulation.ExamStatus.IN_PROGRESS, ExamSimulation.ExamStatus.EXPIRED);
        if (closed > 0) {
            log.info("Expired {} abandoned exam attempts", closed);
        }
    }
}
