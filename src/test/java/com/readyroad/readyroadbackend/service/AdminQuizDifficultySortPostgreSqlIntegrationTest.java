package com.readyroad.readyroadbackend.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The admin list must sort by real difficulty (easy, medium, hard), not alphabetically. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("postgresql")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AdminQuizDifficultySortPostgreSqlIntegrationTest {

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
        registry.add("jwt.secret-key", () -> "cGFydC01MS10ZXN0LW9ubHktand0LXNlY3JldC1ub3QtZm9yLXByb2R1Y3Rpb24=");
        registry.add("readyroad.admin.default-password", () -> "Difficulty-Sort-Test-Only-2026!");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired AdminQuizService service;

    @BeforeEach
    void setUp() {
        jdbc.execute("""
                TRUNCATE exam_simulation_answers, exam_simulation_questions, exam_simulations,
                         quiz_answer_options, quiz_questions RESTART IDENTITY CASCADE
                """);
        long categoryId = jdbc.queryForObject("""
                SELECT id FROM categories
                WHERE is_active = true AND content_scope IN ('THEORETICAL_EXAM', 'BOTH')
                ORDER BY id LIMIT 1
                """, Long.class);
        for (String level : List.of("HARD", "EASY", "MEDIUM", "EASY", "HARD", "MEDIUM")) {
            long questionId = jdbc.queryForObject("""
                    INSERT INTO quiz_questions
                        (question_ar, question_en, question_nl, question_fr, question_type,
                         difficulty_level, category_id, is_active, status, published_at)
                    VALUES ('س', ?, 'v', 'q', 'MULTIPLE_CHOICE', ?, ?, true, 'PUBLISHED', CURRENT_TIMESTAMP)
                    RETURNING id
                    """, Long.class, "Question " + level, level, categoryId);
            for (int order = 1; order <= 3; order++) {
                jdbc.update("""
                        INSERT INTO quiz_answer_options
                            (question_id, option_text_ar, option_text_en, option_text_nl, option_text_fr,
                             is_correct, display_order, is_active)
                        VALUES (?, 'ا', 'a', 'a', 'a', ?, ?, true)
                        """, questionId, order == 1, order);
            }
        }
    }

    private List<String> levels(String sort) {
        return service.getQuestionsPaginated(0, 20, sort, null, null, null, null).items().stream()
                .map(item -> String.valueOf(item.difficultyLevel()))
                .toList();
    }

    @Test
    void ascendingIsEasyThenMediumThenHard() {
        assertThat(levels("difficultyLevel,asc"))
                .containsExactly("EASY", "EASY", "MEDIUM", "MEDIUM", "HARD", "HARD");
    }

    @Test
    void descendingIsHardThenMediumThenEasy() {
        assertThat(levels("difficultyLevel,desc"))
                .containsExactly("HARD", "HARD", "MEDIUM", "MEDIUM", "EASY", "EASY");
    }

    @Test
    void pagesKeepTheirOptionsOrderAndSizeWithoutFetchingTheCollectionInThePageQuery() {
        var first = service.getQuestionsPaginated(0, 4, "difficultyLevel,asc", null, null, null, null);
        var second = service.getQuestionsPaginated(1, 4, "difficultyLevel,asc", null, null, null, null);

        assertThat(first.totalItems()).isEqualTo(6);
        assertThat(first.items()).hasSize(4);
        assertThat(second.items()).hasSize(2);
        assertThat(first.items()).allSatisfy(item -> assertThat(item.options()).hasSize(3));
        assertThat(second.items()).allSatisfy(item -> assertThat(item.options()).hasSize(3));
        assertThat(first.items()).extracting(item -> item.difficultyLevel())
                .containsExactly("EASY", "EASY", "MEDIUM", "MEDIUM");
        assertThat(second.items()).extracting(item -> item.difficultyLevel())
                .containsExactly("HARD", "HARD");
        assertThat(first.items()).extracting(item -> item.id())
                .doesNotContainAnyElementsOf(second.items().stream().map(item -> item.id()).toList());
    }

    @Test
    void otherSortFieldsStillWork() {
        assertThat(levels("createdAt,desc")).hasSize(6);
        assertThat(levels("questionEn,asc")).hasSize(6);
    }
}
