package com.readyroad.readyroadbackend.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.readyroad.readyroadbackend.dto.RoadSignQuestionListDto;
import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The admin question list loads every sign with its questions in one go. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("postgresql")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SignQuestionListPostgreSqlIntegrationTest {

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
        registry.add("readyroad.admin.default-password", () -> "Sign-Question-List-Test-Only-2026!");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired SignQuizImportService service;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE sign_choices, sign_questions, road_signs RESTART IDENTITY CASCADE");
        long first = insertSign("Z2", "ZONE", "Second sign", true);
        long second = insertSign("A1", "DANGER", "First sign", true);
        insertSign("A9", "DANGER", "Retired sign", false);
        insertQuestion(first, "Z2_Q01", "HARD", true);
        insertQuestion(first, "Z2_Q02", "EASY", true);
        insertQuestion(first, "Z2_Q03", "EASY", false);
        insertQuestion(second, "A1_Q01", "MEDIUM", true);
    }

    @Test
    void returnsActiveSignsInCodeOrderWithTheirActiveQuestions() {
        var signs = service.getAllActiveSignQuestions();

        assertThat(signs).extracting(RoadSignQuestionListDto::signCode).containsExactly("A1", "Z2");
        assertThat(signs.get(0).questions()).extracting(RoadSignQuestionListDto.QuestionItem::questionRef)
                .containsExactly("A1_Q01");
        assertThat(signs.get(1).questions()).extracting(RoadSignQuestionListDto.QuestionItem::questionRef)
                .containsExactlyInAnyOrder("Z2_Q01", "Z2_Q02");
        assertThat(signs.get(1).nameEn()).isEqualTo("Second sign");
    }

    @Test
    void carriesTheSameQuestionTextAsTheSignDetail() {
        var fromList = service.getAllActiveSignQuestions().stream()
                .filter(sign -> sign.signCode().equals("Z2")).findFirst().orElseThrow();
        var detail = service.getSignDetailByCode("Z2").orElseThrow();

        for (var item : fromList.questions()) {
            var matching = detail.questions().stream()
                    .filter(question -> question.questionRef().equals(item.questionRef()))
                    .findFirst().orElseThrow();
            assertThat(item.questionEn()).isEqualTo(matching.questionEn());
            assertThat(item.questionAr()).isEqualTo(matching.questionAr());
            assertThat(item.difficulty()).isEqualTo(matching.difficulty());
        }
    }

    private long insertSign(String code, String category, String name, boolean active) {
        return jdbc.queryForObject("""
                INSERT INTO road_signs (sign_code, normalized_sign_code, category, name_en, name_nl, name_fr, name_ar, is_active)
                VALUES (?, lower(?), ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, code, code, category, name, name, name, name, active);
    }

    private void insertQuestion(long signId, String ref, String difficulty, boolean active) {
        jdbc.update("""
                INSERT INTO sign_questions (sign_id, question_ref, question_type, difficulty,
                    question_en, question_nl, question_fr, question_ar, is_active)
                VALUES (?, ?, 'WHAT_DOES_IT_MEAN', ?, ?, ?, ?, ?, ?)
                """, signId, ref, difficulty, "What does " + ref + " mean?", "Wat betekent " + ref + "?",
                "Que signifie " + ref + " ?", "ماذا تعني " + ref + "؟", active);
    }
}
