package com.readyroad.readyroadbackend.service;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailServiceTest {

    private JavaMailSender mailSender;
    private EmailService emailService;
    private MimeMessage message;

    @BeforeEach
    void setUp() {
        mailSender = mock(JavaMailSender.class);
        emailService = new EmailService(mailSender);
        ReflectionTestUtils.setField(emailService, "fromAddress", "info@rijvia.be");
        ReflectionTestUtils.setField(emailService, "frontendUrl", "https://readyroad.example/");
        message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);
    }

    @Test
    void buildsProductionResetLinkAndEscapesDisplayName() throws Exception {
        emailService.sendPasswordResetEmail(
                "driver@example.com",
                "token-with-special+value",
                "<strong>Driver</strong>");

        verify(mailSender).send(message);
        assertThat(message.getFrom()[0].toString()).isEqualTo("info@rijvia.be");
        String resetLink = emailService.buildResetLink("token-with-special+value", "en");
        String html = emailService.buildResetEmailHtml("<strong>Driver</strong>", resetLink, "en");
        assertThat(html)
                .contains("https://readyroad.example/reset-password?token=token-with-special+value")
                .contains("&lt;strong&gt;Driver&lt;/strong&gt;")
                .doesNotContain("<strong><strong>Driver</strong></strong>");
    }

    @Test
    void defaultsToEnglishWhenNoLanguageIsGiven() throws Exception {
        emailService.sendPasswordResetEmail("driver@example.com", "reset-token", "Driver");

        assertThat(message.getSubject()).isEqualTo("RijVia – Password Reset Request");
    }

    @ParameterizedTest
    @CsvSource({
            "en, RijVia – Password Reset Request, Reset My Password, https://readyroad.example/reset-password?token=t1, ltr",
            "nl, RijVia – Verzoek om je wachtwoord opnieuw in te stellen, Wachtwoord opnieuw instellen, https://readyroad.example/nl/reset-password?token=t1, ltr",
            "fr, RijVia – Demande de réinitialisation du mot de passe, Réinitialiser mon mot de passe, https://readyroad.example/fr/reset-password?token=t1, ltr",
            "ar, RijVia – طلب إعادة تعيين كلمة المرور, إعادة تعيين كلمة المرور, https://readyroad.example/ar/reset-password?token=t1, rtl"
    })
    void localizesSubjectBodyAndLinkForEachSupportedLanguage(
            String language, String subject, String button, String link, String direction) throws Exception {

        emailService.sendPasswordResetEmail("driver@example.com", "t1", "Driver", language);

        verify(mailSender).send(message);
        assertThat(message.getSubject()).isEqualTo(subject);

        String html = emailService.buildResetEmailHtml("Driver", emailService.buildResetLink("t1", language), language);
        assertThat(html)
                .contains("<html lang=\"" + language + "\" dir=\"" + direction + "\">")
                .contains(button)
                .contains("href=\"" + link + "\"")
                .contains("src=\"https://readyroad.example/images/logo-dark.png\"")
                .contains("30")
                .doesNotContain("{{");
    }

    @Test
    void arabicEmailKeepsTheLinkLeftToRightInsideARightToLeftLayout() {
        String html = emailService.buildResetEmailHtml("سائق", emailService.buildResetLink("t1", "ar"), "ar");

        assertThat(html)
                .contains("dir=\"rtl\"")
                .contains("text-align:right")
                .contains("<p dir=\"ltr\"")
                .contains("مرحباً <strong>سائق</strong>");
    }

    @Test
    void usesTheBrandColoursInsteadOfGenericBlue() {
        String html = emailService.buildResetEmailHtml("Driver", emailService.buildResetLink("t1", "en"), "en");

        assertThat(html).contains("#2C3E50").contains("#BC3D1A").doesNotContain("#2563eb");
    }

    @Test
    void fallsBackToTheLocalizedGenericNameWhenTheNameIsBlank() {
        assertThat(emailService.buildResetEmailHtml(" ", "https://x.example/r", "nl")).contains("RijVia-gebruiker");
        assertThat(emailService.buildResetEmailHtml(null, "https://x.example/r", "fr")).contains("utilisateur RijVia");
    }

    @Test
    void normalizesLanguageCodes() {
        assertThat(EmailService.normalizeLanguage(null)).isEqualTo("en");
        assertThat(EmailService.normalizeLanguage("")).isEqualTo("en");
        assertThat(EmailService.normalizeLanguage("de")).isEqualTo("en");
        assertThat(EmailService.normalizeLanguage("NL")).isEqualTo("nl");
        assertThat(EmailService.normalizeLanguage("fr-BE")).isEqualTo("fr");
        assertThat(EmailService.isSupportedLanguage("ar")).isTrue();
        assertThat(EmailService.isSupportedLanguage("de")).isFalse();
        assertThat(EmailService.isSupportedLanguage(null)).isFalse();
    }

    @Test
    void containsMailAuthenticationFailureInsideAsyncBoundary() {
        doThrow(new MailAuthenticationException("SMTP credentials rejected"))
                .when(mailSender).send(message);

        assertThatCode(() -> emailService.sendPasswordResetEmail(
                "driver@example.com",
                "reset-token",
                "Driver",
                "nl"))
                .doesNotThrowAnyException();
    }
}
