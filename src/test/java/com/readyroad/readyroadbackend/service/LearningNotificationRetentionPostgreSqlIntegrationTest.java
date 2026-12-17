package com.readyroad.readyroadbackend.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("postgresql")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class LearningNotificationRetentionPostgreSqlIntegrationTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        var postgres = PostgresTestDatabase.container();
        String databaseUrl = PostgresTestDatabase.createDatabase();
        registry.add("spring.datasource.url", () -> databaseUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.url", () -> databaseUrl);
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
        registry.add("readyroad.marketing.enabled", () -> "false");
        registry.add("jwt.secret-key", () -> "cGhhc2UtM2EtdGVzdC1vbmx5LWp3dC1zZWNyZXQtbm90LWZvci1wcm9kdWN0aW9u");
        registry.add("readyroad.admin.default-password", () -> "Phase-3A-Test-Only-2026!");
    }

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    LearningNotificationRetention retention;

    private long userId;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE learning_notification_deliveries, learning_notification_outbox, users RESTART IDENTITY CASCADE");
        userId = jdbc.queryForObject("""
                INSERT INTO users (username, email, full_name, password_hash, role, preferred_language)
                VALUES ('retention', 'retention@test.local', 'Retention', 'offline-test-password', 'USER', 'en')
                RETURNING id
                """, Long.class);
    }

    @Test
    void removesOnlyOldFinishedDeliveriesAndTheirEmptyOutboxRows() {
        UUID oldSent = outbox(daysAgo(90));
        delivery(oldSent, "SENT", daysAgo(89));
        UUID oldPending = outbox(daysAgo(90));
        delivery(oldPending, "PENDING", null);
        UUID youngSent = outbox(daysAgo(5));
        delivery(youngSent, "SENT", daysAgo(4));
        UUID oldCancelled = outbox(daysAgo(70));
        delivery(oldCancelled, "CANCELLED", daysAgo(65));

        retention.removeOldDeliveries();

        assertThat(count("learning_notification_outbox WHERE id = '" + oldSent + "'")).isZero();
        assertThat(count("learning_notification_outbox WHERE id = '" + oldCancelled + "'")).isZero();
        assertThat(count("learning_notification_outbox WHERE id = '" + oldPending + "'")).isOne();
        assertThat(count("learning_notification_deliveries WHERE outbox_id = '" + oldPending + "'")).isOne();
        assertThat(count("learning_notification_outbox WHERE id = '" + youngSent + "'")).isOne();
        assertThat(count("learning_notification_deliveries WHERE outbox_id = '" + youngSent + "'")).isOne();
    }

    private Instant daysAgo(int days) {
        return Instant.now().minus(days, ChronoUnit.DAYS);
    }

    private UUID outbox(Instant createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO learning_notification_outbox (id, user_id, type, title, message, created_at)
                VALUES (?, ?, 'STUDY_REMINDER', 'Title', 'Message', ?)
                """, id, userId, Timestamp.from(createdAt));
        return id;
    }

    private void delivery(UUID outboxId, String status, Instant deliveredAt) {
        jdbc.update("""
                INSERT INTO learning_notification_deliveries
                    (outbox_id, channel, recipient_key, status, next_attempt_at, delivered_at)
                VALUES (?, 'EMAIL', 'recipient', ?, ?, ?)
                """, outboxId, status, Timestamp.from(deliveredAt == null ? Instant.now() : deliveredAt),
                deliveredAt == null ? null : Timestamp.from(deliveredAt));
    }

    private int count(String fromAndWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + fromAndWhere, Integer.class);
    }
}
