package com.readyroad.readyroadbackend.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.readyroad.readyroadbackend.domain.entity.Notification;
import com.readyroad.readyroadbackend.domain.entity.NotificationType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

/** Same cases as {@code web_app/src/lib/plural-message.test.ts}: web and push copy must agree. */
class MessagePluralsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ARABIC_DAYS = "منذ {n:one=يوم;two=يومين;few=# أيام;many=# يومًا;other=# يوم}";

    @ParameterizedTest
    @CsvSource({
            "1,منذ يوم", "2,منذ يومين", "3,منذ 3 أيام", "10,منذ 10 أيام", "11,منذ 11 يومًا",
            "21,منذ 21 يومًا", "99,منذ 99 يومًا", "100,منذ 100 يوم", "103,منذ 103 أيام"})
    void agreesAnArabicCount(int count, String expected) throws Exception {
        var params = JSON.readTree("{\"n\":" + count + "}");
        assertThat(MessagePlurals.apply(ARABIC_DAYS, params, "ar")).isEqualTo(expected);
    }

    @Test
    void agreesEnglishDutchAndFrench() throws Exception {
        var one = JSON.readTree("{\"days\":1}");
        var many = JSON.readTree("{\"days\":3}");
        assertThat(MessagePlurals.apply("{days:one=# day;other=# days}", one, "en")).isEqualTo("1 day");
        assertThat(MessagePlurals.apply("{days:one=# day;other=# days}", many, "en")).isEqualTo("3 days");
        assertThat(MessagePlurals.apply("{days:one=# dag;other=# dagen}", many, "nl")).isEqualTo("3 dagen");
        assertThat(MessagePlurals.apply("{days:one=# jour;other=# jours}", one, "fr")).isEqualTo("1 jour");
        assertThat(MessagePlurals.apply("{days:one=# jour;other=# jours}", many, "fr")).isEqualTo("3 jours");
    }

    @Test
    void leavesTextWithoutTheSyntaxOrTheParameterAlone() throws Exception {
        var params = JSON.readTree("{\"lesson\":\"A\"}");
        assertThat(MessagePlurals.apply("Continue to: {lesson}", params, "en")).isEqualTo("Continue to: {lesson}");
        assertThat(MessagePlurals.apply("{days:one=# day;other=# days}", params, "en"))
                .isEqualTo("{days:one=# day;other=# days}");
    }

    @ParameterizedTest
    @CsvSource({
            "ar,1,لم تتدرب منذ يوم.", "ar,2,لم تتدرب منذ يومين.", "ar,5,لم تتدرب منذ 5 أيام.",
            "ar,12,لم تتدرب منذ 12 يومًا.", "en,1,It has been 1 day since you last practiced.",
            "en,4,It has been 4 days since you last practiced.", "nl,1,Je hebt 1 dag niet geoefend.",
            "nl,2,Je hebt 2 dagen niet geoefend.", "fr,1,Vous n'avez pas pratiqué depuis 1 jour.",
            "fr,3,Vous n'avez pas pratiqué depuis 3 jours."})
    void theStudyReminderThatIsSentReadsCorrectlyInEveryLanguage(String locale, int days, String start)
            throws Exception {
        var transport = new LearningNotificationTransport(
                Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class),
                Mockito.mock(com.readyroad.readyroadbackend.domain.repository.UserRepository.class),
                Mockito.mock(org.springframework.mail.javamail.JavaMailSender.class), JSON,
                Mockito.mock(AdminLearningStore.class));
        var notification = Notification.builder().userId(1L).type(NotificationType.STUDY_REMINDER)
                .title("Time to Study").message("fallback").messageKey("notif.msg.study_reminder")
                .messageParams("{\"days\":" + days + "}").build();

        assertThat(transport.localizedMessage(notification, locale)).startsWith(start).doesNotContain("{", "}");
    }

    @ParameterizedTest
    @CsvSource({"ar,1,إجابة صحيحة إضافية واحدة", "ar,2,إجابتين صحيحتين إضافيتين", "ar,4,4 إجابات صحيحة إضافية",
            "ar,15,15 إجابة صحيحة إضافية", "en,1,1 more correct answer to", "en,3,3 more correct answers to",
            "nl,1,1 extra correct antwoord nodig", "nl,3,3 extra correcte antwoorden nodig",
            "fr,1,1 réponse correcte de plus", "fr,3,3 réponses correctes de plus"})
    void aFailedExamStatesTheMissingAnswersWithTheRightAgreement(String locale, int needed, String fragment)
            throws Exception {
        var transport = new LearningNotificationTransport(
                Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class),
                Mockito.mock(com.readyroad.readyroadbackend.domain.repository.UserRepository.class),
                Mockito.mock(org.springframework.mail.javamail.JavaMailSender.class), JSON,
                Mockito.mock(AdminLearningStore.class));
        var notification = Notification.builder().userId(1L).type(NotificationType.EXAM_FAILED)
                .title("Result").message("fallback").messageKey("notif.msg.exam_failed")
                .messageParams("{\"score\":40,\"total\":50,\"pct\":80,\"needed\":" + needed + "}").build();

        assertThat(transport.localizedMessage(notification, locale)).contains(fragment).doesNotContain("{", "}");
    }
}
