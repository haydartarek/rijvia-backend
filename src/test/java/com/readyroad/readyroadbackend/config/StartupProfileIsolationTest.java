package com.readyroad.readyroadbackend.config;

import com.readyroad.readyroadbackend.domain.entity.User;
import com.readyroad.readyroadbackend.domain.enums.Role;
import com.readyroad.readyroadbackend.domain.repository.RoadSignRepository;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;
import com.readyroad.readyroadbackend.service.CanonicalRoadSignSyncService;
import com.readyroad.readyroadbackend.service.CanonicalSignCatalogService;
import com.readyroad.readyroadbackend.service.SignQuizDataInitializer;
import com.readyroad.readyroadbackend.service.SignQuizImportService;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class StartupProfileIsolationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(DataInitializer.class, DefaultAdminInitializer.class,
                    SignQuizDataInitializer.class, SchedulingConfiguration.class)
            .withBean(CanonicalRoadSignSyncService.class, () -> mock(CanonicalRoadSignSyncService.class))
            .withBean(UserRepository.class, () -> mock(UserRepository.class))
            .withBean(PasswordEncoder.class, () -> mock(PasswordEncoder.class))
            .withBean(RoadSignRepository.class, () -> mock(RoadSignRepository.class))
            .withBean(SignQuizImportService.class, () -> mock(SignQuizImportService.class))
            .withBean(CanonicalSignCatalogService.class, () -> mock(CanonicalSignCatalogService.class))
            .withBean(EntityManagerFactory.class, () -> mock(EntityManagerFactory.class))
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class));

    @ParameterizedTest
    @ValueSource(strings = {
            "secure,postgresql,local-cms",
            "secure,postgresql,production-mirror",
            "secure,postgresql,local-cms,production-mirror",
            "local-cms"
    })
    void isolatedProfilesDoNotRegisterStartupWritersOrSchedulers(String profiles) {
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles(profiles.split(",")))
                .run(context -> {
                    assertThat(context).hasNotFailed()
                            .doesNotHaveBean(DataInitializer.class)
                            .doesNotHaveBean(DefaultAdminInitializer.class)
                            .doesNotHaveBean(SignQuizDataInitializer.class)
                            .doesNotHaveBean(SchedulingConfiguration.class)
                            .doesNotHaveBean("createDefaultAdmin")
                            .doesNotHaveBean("org.springframework.context.annotation.internalScheduledAnnotationProcessor");
                });
    }

    @Test
    void normalPostgresqlModeStillRegistersExistingStartupBehavior() {
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("secure", "postgresql"))
                .run(context -> {
                    assertThat(context).hasNotFailed()
                            .hasSingleBean(DataInitializer.class)
                            .hasSingleBean(DefaultAdminInitializer.class)
                            .hasSingleBean(SignQuizDataInitializer.class)
                            .hasSingleBean(SchedulingConfiguration.class)
                            .hasBean("createDefaultAdmin")
                            .doesNotHaveBean("org.springframework.context.annotation.internalScheduledAnnotationProcessor");
                });
    }

    @Test
    void normalPostgresqlModeCanExplicitlyDisableScheduling() {
        runner.withInitializer(context -> context.getEnvironment().setActiveProfiles("secure", "postgresql"))
                .withPropertyValues("readyroad.scheduling.enabled=false")
                .run(context -> {
                    assertThat(context).hasNotFailed()
                            .hasSingleBean(DataInitializer.class)
                            .hasSingleBean(DefaultAdminInitializer.class)
                            .hasSingleBean(SignQuizDataInitializer.class)
                            .doesNotHaveBean(SchedulingConfiguration.class)
                            .doesNotHaveBean("org.springframework.context.annotation.internalScheduledAnnotationProcessor");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"another-configured-password", ""})
    void existingAdminIsNeverRewritten(String configuredPassword) throws Exception {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(users.existsByUsername("admin")).thenReturn(true);
        DefaultAdminInitializer initializer = new DefaultAdminInitializer(users, encoder);
        ReflectionTestUtils.setField(initializer, "defaultAdminPassword", configuredPassword);

        initializer.createDefaultAdmin().run();
        initializer.createDefaultAdmin().run();

        verify(users, times(2)).existsByUsername("admin");
        verifyNoMoreInteractions(users);
        verifyNoInteractions(encoder);
    }

    @Test
    void missingAdminIsCreatedOnceWithConfiguredPassword() throws Exception {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        AtomicReference<User> saved = new AtomicReference<>();
        when(users.existsByUsername("admin")).thenAnswer(call -> saved.get() != null);
        when(users.findByUsername("admin")).thenAnswer(call -> Optional.ofNullable(saved.get()));
        when(encoder.encode("initial-test-password")).thenReturn("test-encoded-password");
        when(users.save(any(User.class))).thenAnswer(call -> {
            User user = call.getArgument(0);
            saved.set(user);
            return user;
        });
        DefaultAdminInitializer initializer = new DefaultAdminInitializer(users, encoder);
        ReflectionTestUtils.setField(initializer, "defaultAdminPassword", "initial-test-password");

        initializer.createDefaultAdmin().run();
        ReflectionTestUtils.setField(initializer, "defaultAdminPassword", "different-test-password");
        initializer.createDefaultAdmin().run();

        User admin = saved.get();
        assertThat(admin).isNotNull();
        assertThat(admin.getUsername()).isEqualTo("admin");
        assertThat((String) ReflectionTestUtils.getField(admin, "passwordHash")).isEqualTo("test-encoded-password");
        assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
        assertThat((Boolean) ReflectionTestUtils.getField(admin, "isActive")).isTrue();
        assertThat((Boolean) ReflectionTestUtils.getField(admin, "isLocked")).isFalse();
        assertThat((Boolean) ReflectionTestUtils.getField(admin, "emailVerified")).isTrue();
        verify(users, times(1)).save(any(User.class));
        verify(encoder, times(1)).encode("initial-test-password");
        verifyNoMoreInteractions(encoder);
    }

    @Test
    void missingAdminWithoutConfiguredPasswordIsNotCreated() throws Exception {
        UserRepository users = mock(UserRepository.class);
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        DefaultAdminInitializer initializer = new DefaultAdminInitializer(users, encoder);
        ReflectionTestUtils.setField(initializer, "defaultAdminPassword", " ");

        initializer.createDefaultAdmin().run();

        verify(users).existsByUsername("admin");
        verifyNoMoreInteractions(users);
        verifyNoInteractions(encoder);
    }
}
