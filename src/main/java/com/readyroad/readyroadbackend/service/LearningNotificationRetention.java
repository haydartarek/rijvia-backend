package com.readyroad.readyroadbackend.service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes finished e-mail/push delivery bookkeeping once it is old. Only deliveries that are
 * SENT or CANCELLED are removed (never PENDING ones), then outbox rows that are old and have
 * no delivery left. The learner's in-app notifications are not touched.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "readyroad.notifications.retention", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class LearningNotificationRetention {

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final int retentionDays;

    @Autowired
    public LearningNotificationRetention(JdbcTemplate jdbc,
            @Value("${readyroad.notifications.retention.days:60}") int retentionDays) {
        this(jdbc, Clock.systemUTC(), retentionDays);
    }

    LearningNotificationRetention(JdbcTemplate jdbc, Clock clock, int retentionDays) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.retentionDays = Math.max(retentionDays, 14);
    }

    @Scheduled(cron = "${readyroad.notifications.retention.cron:0 30 3 * * *}", zone = "UTC")
    @Transactional
    public void removeOldDeliveries() {
        Timestamp cutoff = Timestamp.from(clock.instant().minus(Duration.ofDays(retentionDays)));
        int deliveries = jdbc.update("""
                DELETE FROM learning_notification_deliveries
                WHERE status IN ('SENT', 'CANCELLED')
                  AND COALESCE(delivered_at, next_attempt_at) < ?
                """, cutoff);
        int outbox = jdbc.update("""
                DELETE FROM learning_notification_outbox o
                WHERE o.created_at < ?
                  AND NOT EXISTS (SELECT 1 FROM learning_notification_deliveries d WHERE d.outbox_id = o.id)
                """, cutoff);
        if (deliveries > 0 || outbox > 0) {
            log.info("Notification retention removed {} deliveries and {} outbox rows older than {} days",
                    deliveries, outbox, retentionDays);
        }
    }
}
