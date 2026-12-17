package com.readyroad.readyroadbackend.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
class ExamExpiryPostgreSqlIntegrationTest {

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
    ExamExpiryScheduler scheduler;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE exam_simulation_answers, exam_simulation_questions, exam_simulations, users "
                + "RESTART IDENTITY CASCADE");
    }

    @Test
    void closesOnlyTimedOutAttemptsThatAreNotWaitingAtThePaywall() {
        Instant now = Instant.now();
        long overdue = exam("overdue", "IN_PROGRESS", now.minus(1, ChronoUnit.HOURS), null, null);
        long stillRunning = exam("running", "IN_PROGRESS", now.plus(1, ChronoUnit.HOURS), null, null);
        long atPaywall = exam("paywall", "IN_PROGRESS", now.minus(1, ChronoUnit.HOURS), now.minusSeconds(600), null);
        long resumed = exam("resumed", "IN_PROGRESS", now.minus(1, ChronoUnit.HOURS),
                now.minusSeconds(900), now.minusSeconds(800));
        long completed = exam("completed", "COMPLETED", now.minus(1, ChronoUnit.HOURS), null, null);

        scheduler.expireAbandonedExams();

        assertThat(status(overdue)).isEqualTo("EXPIRED");
        assertThat(status(resumed)).isEqualTo("EXPIRED");
        assertThat(status(stillRunning)).isEqualTo("IN_PROGRESS");
        assertThat(status(atPaywall)).isEqualTo("IN_PROGRESS");
        assertThat(status(completed)).isEqualTo("COMPLETED");

        scheduler.expireAbandonedExams();
        assertThat(status(overdue)).isEqualTo("EXPIRED");
    }

    private long exam(String name, String status, Instant expiresAt, Instant paywallAt, Instant resumedAt) {
        long userId = jdbc.queryForObject("""
                INSERT INTO users (username, email, full_name, password_hash, role, preferred_language)
                VALUES (?, ?, ?, 'offline-test-password', 'USER', 'en') RETURNING id
                """, Long.class, name, name + "@test.local", name);
        return jdbc.queryForObject("""
                INSERT INTO exam_simulations
                    (user_id, version, started_at, expires_at, paywall_reached_at, full_access_resumed_at,
                     total_questions, status)
                VALUES (?, 0, ?, ?, ?, ?, 50, ?) RETURNING id
                """, Long.class, userId, java.sql.Timestamp.from(expiresAt.minus(1, ChronoUnit.HOURS)),
                java.sql.Timestamp.from(expiresAt),
                paywallAt == null ? null : java.sql.Timestamp.from(paywallAt),
                resumedAt == null ? null : java.sql.Timestamp.from(resumedAt), status);
    }

    private String status(long id) {
        return jdbc.queryForObject("SELECT status FROM exam_simulations WHERE id = ?", String.class, id);
    }
}
