package com.readyroad.readyroadbackend.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

import java.util.Locale;
import java.util.Map;

/**
 * Email Service
 *
 * Sends transactional emails (password reset, etc.) via SMTP.
 * All sends are asynchronous so the HTTP response is never blocked.
 *
 * The password-reset email is localized (en, nl, fr, ar) and the reset link
 * opens the web app in the same language.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    static final String DEFAULT_LANGUAGE = "en";

    private final JavaMailSender mailSender;

    @Value("${app.mail.from:info@rijvia.be}")
    private String fromAddress;

    @Value("${app.frontend.url:http://localhost:3000}")
    private String frontendUrl;

    /**
     * Sends a password-reset email containing a one-time link (English).
     */
    public void sendPasswordResetEmail(String toEmail, String token, String fullName) {
        sendPasswordResetEmail(toEmail, token, fullName, DEFAULT_LANGUAGE);
    }

    /**
     * Sends a password-reset email containing a one-time link.
     *
     * @param toEmail   recipient email address
     * @param token     the reset token (UUID)
     * @param fullName  recipient display name
     * @param language  en, nl, fr or ar; anything else falls back to English
     */
    @Async
    public void sendPasswordResetEmail(String toEmail, String token, String fullName, String language) {
        String lang      = normalizeLanguage(language);
        ResetCopy copy   = RESET_COPY.get(lang);
        String resetLink = buildResetLink(token, lang);
        String body      = buildResetEmailHtml(fullName, resetLink, lang);

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromAddress);
            helper.setTo(toEmail);
            helper.setSubject(copy.subject());
            helper.setText(body, true); // true = HTML
            mailSender.send(message);
            log.info("Password reset email sent to {}", toEmail);
        } catch (MessagingException | MailException e) {
            log.error("Failed to send password reset email to {}: {}", toEmail, e.getMessage());
            // Don't rethrow — email failure must not expose user-existence info
        }
    }

    /** Returns en, nl, fr or ar; anything else becomes English. */
    static String normalizeLanguage(String language) {
        String code = languageCode(language);
        return RESET_COPY.containsKey(code) ? code : DEFAULT_LANGUAGE;
    }

    /** True when the value is (or starts with, e.g. nl-BE) one of en, nl, fr or ar. */
    static boolean isSupportedLanguage(String language) {
        return RESET_COPY.containsKey(languageCode(language));
    }

    private static String languageCode(String language) {
        if (language == null) {
            return "";
        }
        String code = language.trim().toLowerCase(Locale.ROOT);
        int separator = code.indexOf('-');
        return separator > 0 ? code.substring(0, separator) : code;
    }

    private String baseUrl() {
        return frontendUrl.endsWith("/")
                ? frontendUrl.substring(0, frontendUrl.length() - 1)
                : frontendUrl;
    }

    String buildResetLink(String token, String language) {
        String lang = normalizeLanguage(language);
        // English is served without a language prefix; the other languages use /nl, /fr, /ar.
        String path = DEFAULT_LANGUAGE.equals(lang) ? "/reset-password" : "/" + lang + "/reset-password";
        return UriComponentsBuilder.fromUriString(baseUrl())
                .path(path)
                .queryParam("token", token)
                .build()
                .encode()
                .toUriString();
    }

    // ─── Copy ─────────────────────────────────────────────────────────────────

    private record ResetCopy(
            String subject,
            String heading,
            String greeting,
            String fallbackName,
            String intro,
            String button,
            String pasteLink,
            String ignore,
            String footer,
            boolean rtl) {
    }

    private static final Map<String, ResetCopy> RESET_COPY = Map.of(
            "en", new ResetCopy(
                    "RijVia – Password Reset Request",
                    "Password Reset Request",
                    "Hello",
                    "RijVia user",
                    "We received a request to reset your password. Click the button below within <strong>30 minutes</strong>.",
                    "Reset My Password",
                    "Or paste this link in your browser:",
                    "If you didn't request this, you can safely ignore this email — your password won't change.",
                    "Belgian Driving Theory Exam Prep",
                    false),
            "nl", new ResetCopy(
                    "RijVia – Verzoek om je wachtwoord opnieuw in te stellen",
                    "Wachtwoord opnieuw instellen",
                    "Hallo",
                    "RijVia-gebruiker",
                    "We hebben een verzoek ontvangen om je wachtwoord opnieuw in te stellen. Klik binnen <strong>30 minuten</strong> op de knop hieronder.",
                    "Wachtwoord opnieuw instellen",
                    "Of plak deze link in je browser:",
                    "Heb je dit niet aangevraagd? Dan kun je deze e-mail negeren — je wachtwoord blijft ongewijzigd.",
                    "Voorbereiding op het Belgische theorie-examen",
                    false),
            "fr", new ResetCopy(
                    "RijVia – Demande de réinitialisation du mot de passe",
                    "Réinitialisation du mot de passe",
                    "Bonjour",
                    "utilisateur RijVia",
                    "Nous avons reçu une demande de réinitialisation de votre mot de passe. Cliquez sur le bouton ci-dessous dans les <strong>30 minutes</strong>.",
                    "Réinitialiser mon mot de passe",
                    "Ou copiez ce lien dans votre navigateur :",
                    "Si vous n’êtes pas à l’origine de cette demande, ignorez cet e-mail : votre mot de passe ne sera pas modifié.",
                    "Préparation à l’examen théorique belge",
                    false),
            "ar", new ResetCopy(
                    "RijVia – طلب إعادة تعيين كلمة المرور",
                    "إعادة تعيين كلمة المرور",
                    "مرحباً",
                    "مستخدم RijVia",
                    "تلقينا طلباً لإعادة تعيين كلمة المرور الخاصة بك. اضغط على الزر أدناه خلال <strong>30 دقيقة</strong>.",
                    "إعادة تعيين كلمة المرور",
                    "أو الصق هذا الرابط في متصفحك:",
                    "إذا لم تطلب ذلك، يمكنك تجاهل هذه الرسالة؛ ولن تتغير كلمة المرور.",
                    "الاستعداد لامتحان السياقة النظري في بلجيكا",
                    true));

    // ─── HTML Template ────────────────────────────────────────────────────────

    private static final String BRAND_NAVY = "#2C3E50";
    private static final String BRAND_ORANGE = "#BC3D1A";

    String buildResetEmailHtml(String name, String resetLink, String language) {
        String lang = normalizeLanguage(language);
        ResetCopy copy = RESET_COPY.get(lang);
        String safeName = HtmlUtils.htmlEscape(name == null || name.isBlank() ? copy.fallbackName() : name);
        String safeLink = HtmlUtils.htmlEscape(resetLink);
        String dir = copy.rtl() ? "rtl" : "ltr";
        String align = copy.rtl() ? "right" : "left";
        String year = String.valueOf(java.time.Year.now().getValue());

        return TEMPLATE
                .replace("{{lang}}", lang)
                .replace("{{dir}}", dir)
                .replace("{{align}}", align)
                .replace("{{navy}}", BRAND_NAVY)
                .replace("{{orange}}", BRAND_ORANGE)
                .replace("{{logo}}", HtmlUtils.htmlEscape(baseUrl() + "/images/logo-dark.png"))
                .replace("{{heading}}", copy.heading())
                .replace("{{greeting}}", copy.greeting())
                .replace("{{name}}", safeName)
                .replace("{{intro}}", copy.intro())
                .replace("{{button}}", copy.button())
                .replace("{{pasteLink}}", copy.pasteLink())
                .replace("{{ignore}}", copy.ignore())
                .replace("{{footer}}", copy.footer())
                .replace("{{year}}", year)
                .replace("{{link}}", safeLink);
    }

    private static final String TEMPLATE = """
            <!DOCTYPE html>
            <html lang="{{lang}}" dir="{{dir}}">
            <head>
              <meta charset="UTF-8"/>
              <meta name="viewport" content="width=device-width, initial-scale=1.0"/>
              <title>{{heading}}</title>
            </head>
            <body style="margin:0;padding:0;background:#f4f4f5;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Tahoma,sans-serif;">
              <table width="100%" cellpadding="0" cellspacing="0" style="background:#f4f4f5;padding:40px 16px;">
                <tr><td align="center">
                  <table width="100%" style="max-width:520px;background:#ffffff;border-radius:16px;overflow:hidden;box-shadow:0 4px 24px rgba(0,0,0,.08);">

                    <!-- Header -->
                    <tr>
                      <td style="background:{{navy}};padding:32px;text-align:center;">
                        <img src="{{logo}}" width="180" height="60" alt="RijVia" style="display:inline-block;border:0;color:#ffffff;font-size:20px;font-weight:700;"/>
                      </td>
                    </tr>

                    <!-- Body -->
                    <tr>
                      <td dir="{{dir}}" style="padding:36px 32px;text-align:{{align}};">
                        <h2 style="margin:0 0 8px;font-size:22px;color:{{navy}};">{{heading}}</h2>
                        <p style="margin:0 0 24px;color:#4b5563;font-size:15px;line-height:1.7;">
                          {{greeting}} <strong>{{name}}</strong>,<br/>
                          {{intro}}
                        </p>

                        <!-- CTA Button -->
                        <table cellpadding="0" cellspacing="0" style="margin:0 auto 28px;">
                          <tr>
                            <td style="background:{{orange}};border-radius:10px;">
                              <a href="{{link}}" style="display:inline-block;padding:14px 32px;color:#ffffff;font-size:15px;font-weight:600;text-decoration:none;border-radius:10px;">
                                {{button}}
                              </a>
                            </td>
                          </tr>
                        </table>

                        <!-- Fallback link -->
                        <p style="margin:0 0 8px;color:#6b7280;font-size:13px;">{{pasteLink}}</p>
                        <p dir="ltr" style="margin:0 0 28px;word-break:break-all;text-align:left;">
                          <a href="{{link}}" style="color:{{orange}};font-size:13px;">{{link}}</a>
                        </p>

                        <p style="margin:0;color:#6b7280;font-size:13px;line-height:1.7;">
                          {{ignore}}
                        </p>
                      </td>
                    </tr>

                    <!-- Footer -->
                    <tr>
                      <td style="background:#f9fafb;padding:20px 32px;text-align:center;border-top:1px solid #e5e7eb;">
                        <p style="margin:0;color:#6b7280;font-size:12px;">
                          © {{year}} RijVia · {{footer}}
                        </p>
                      </td>
                    </tr>

                  </table>
                </td></tr>
              </table>
            </body>
            </html>
            """;
}
