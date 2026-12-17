package com.readyroad.readyroadbackend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.readyroad.readyroadbackend.domain.entity.PasswordResetToken;
import com.readyroad.readyroadbackend.domain.entity.User;
import com.readyroad.readyroadbackend.domain.repository.PasswordResetTokenRepository;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordResetTokenHashTest {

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
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("encoded");
        BackendMessageService messages = mock(BackendMessageService.class);
        when(messages.get(anyString())).thenReturn("message");
        service = new PasswordResetService(userRepository, tokenRepository, emailService, encoder, messages);
        user = mock(User.class);
        when(user.getId()).thenReturn(7L);
        when(user.getFullName()).thenReturn("Driver");
        when(userRepository.findByEmailIgnoreCase("driver@example.com")).thenReturn(Optional.of(user));
        when(tokenRepository.save(any(PasswordResetToken.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void storesOnlyTheHashAndMailsTheRawToken() {
        service.forgotPassword("driver@example.com", "en");

        ArgumentCaptor<PasswordResetToken> saved = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepository).save(saved.capture());
        ArgumentCaptor<String> mailed = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(anyString(), mailed.capture(), anyString(), anyString());

        assertThat(mailed.getValue()).hasSize(36);
        assertThat(saved.getValue().getToken()).hasSize(64).isNotEqualTo(mailed.getValue())
                .isEqualTo(PasswordResetService.hashToken(mailed.getValue()));
    }

    @Test
    void resetLooksTheTokenUpByItsHash() {
        PasswordResetToken stored = new PasswordResetToken();
        stored.setUser(user);
        stored.setUsed(false);
        stored.setExpiresAt(LocalDateTime.now().plusMinutes(5));
        when(tokenRepository.findByToken(PasswordResetService.hashToken("raw-token"))).thenReturn(Optional.of(stored));

        service.resetPassword("raw-token", "New-password-1!");

        assertThat(stored.getUsed()).isTrue();
    }

    @Test
    void aStoredHashCannotBeUsedAsTheToken() {
        String hash = PasswordResetService.hashToken("raw-token");
        PasswordResetToken stored = new PasswordResetToken();
        stored.setUser(user);
        stored.setUsed(false);
        stored.setExpiresAt(LocalDateTime.now().plusMinutes(5));
        when(tokenRepository.findByToken(hash)).thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> service.resetPassword(hash, "New-password-1!"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
