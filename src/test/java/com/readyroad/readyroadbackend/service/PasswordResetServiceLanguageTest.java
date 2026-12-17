package com.readyroad.readyroadbackend.service;

import com.readyroad.readyroadbackend.domain.entity.PasswordResetToken;
import com.readyroad.readyroadbackend.domain.entity.User;
import com.readyroad.readyroadbackend.domain.repository.PasswordResetTokenRepository;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PasswordResetServiceLanguageTest {

    private UserRepository userRepository;
    private PasswordResetTokenRepository tokenRepository;
    private EmailService emailService;
    private PasswordResetService service;
    private User user;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        tokenRepository = mock(PasswordResetTokenRepository.class);
        emailService = mock(EmailService.class);
        service = new PasswordResetService(
                userRepository,
                tokenRepository,
                emailService,
                mock(PasswordEncoder.class),
                mock(BackendMessageService.class));

        user = mock(User.class);
        when(user.getId()).thenReturn(7L);
        when(user.getFullName()).thenReturn("Driver");
        when(userRepository.findByEmailIgnoreCase("driver@example.com")).thenReturn(Optional.of(user));
        when(tokenRepository.save(any(PasswordResetToken.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void usesTheSiteLanguageTheRequestCameFrom() {
        when(user.getPreferredLanguage()).thenReturn("fr");

        service.forgotPassword("driver@example.com", "nl");

        verify(emailService).sendPasswordResetEmail(eq("driver@example.com"), anyString(), eq("Driver"), eq("nl"));
    }

    @Test
    void fallsBackToTheAccountPreferredLanguage() {
        when(user.getPreferredLanguage()).thenReturn("ar");

        service.forgotPassword("driver@example.com", null);

        verify(emailService).sendPasswordResetEmail(eq("driver@example.com"), anyString(), eq("Driver"), eq("ar"));
    }

    @Test
    void ignoresAnUnsupportedRequestLanguageAndUsesThePreferredOne() {
        when(user.getPreferredLanguage()).thenReturn("fr");

        service.forgotPassword("driver@example.com", "de");

        verify(emailService).sendPasswordResetEmail(eq("driver@example.com"), anyString(), eq("Driver"), eq("fr"));
    }

    @Test
    void usesEnglishWhenNeitherLanguageIsKnown() {
        when(user.getPreferredLanguage()).thenReturn(null);

        service.forgotPassword("driver@example.com", "xx");

        verify(emailService).sendPasswordResetEmail(eq("driver@example.com"), anyString(), eq("Driver"), eq("en"));
    }

    @Test
    void findsTheAccountWhenTheEmailIsTypedWithCapitals() {
        when(userRepository.findByEmailIgnoreCase("Driver@Example.com")).thenReturn(Optional.of(user));

        service.forgotPassword("Driver@Example.com", "nl");

        verify(emailService).sendPasswordResetEmail(eq("Driver@Example.com"), anyString(), eq("Driver"), eq("nl"));
    }

    @Test
    void sendsNothingForAnUnknownEmailSoAccountsStayPrivate() {
        service.forgotPassword("nobody@example.com", "nl");

        verify(emailService, never()).sendPasswordResetEmail(anyString(), anyString(), anyString(), anyString());
        verify(tokenRepository, never()).save(any());
    }
}
