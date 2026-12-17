package com.readyroad.readyroadbackend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.readyroad.readyroadbackend.service.AdminSystemSettingsService;
import com.readyroad.readyroadbackend.service.JwtService;
import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.CannotCreateTransactionException;

/**
 * A server fault must never reach the learner as 401: the web app signs them out on 401.
 * Runs against a real server, because the container's error dispatch is part of the behaviour.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ContextConfiguration(initializers = PostgresTestDatabase.class)
@TestPropertySource(properties = "spring.security.mode=secure")
class ServerFailureStatusIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private AdminSystemSettingsService settings;

    @Test
    void databaseFailureWhileCheckingTheAccountIsServiceUnavailable() throws Exception {
        // Loading the user for this token fails as it does when no connection is free.
        when(settings.isMaintenanceModeEnabled()).thenReturn(false);
        String token = jwtService.generateToken(FailingUserLookup.USERNAME);

        HttpResponse<String> response = get("/api/auth/me", token);

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Retry-After")).isPresent();
    }

    @Test
    void databaseFailureInTheMaintenanceCheckIsServiceUnavailable() throws Exception {
        when(settings.isMaintenanceModeEnabled())
                .thenThrow(new DataAccessResourceFailureException("connection refused to db-host"));

        HttpResponse<String> response = get("/api/lessons", null);

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).doesNotContain("db-host");
    }

    @Test
    void databaseFailureInsideAControllerIsServiceUnavailable() throws Exception {
        when(settings.isMaintenanceModeEnabled()).thenReturn(false);
        when(settings.areRegistrationsAllowed())
                .thenThrow(new CannotCreateTransactionException("Could not open JPA EntityManager on db-host"));

        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/register"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"username":"busyuser","email":"busyuser@example.test","password":"Str0ng!Passw0rd",
                         "fullName":"Busy User"}"""))
                .build();
        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Retry-After")).isPresent();
        assertThat(response.body()).doesNotContain("db-host");
    }

    @Test
    void anyOtherFailureOutsideTheControllersIsNotReportedAsSignedOut() throws Exception {
        when(settings.isMaintenanceModeEnabled()).thenThrow(new IllegalStateException("broken on db-host"));

        HttpResponse<String> response = get("/api/lessons", null);

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.body()).doesNotContain("db-host");
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @org.springframework.boot.test.context.TestConfiguration
    static class FailingUserLookup {

        static final String USERNAME = "database-is-down";

        @org.springframework.context.annotation.Bean
        static org.springframework.beans.factory.config.BeanPostProcessor failingUserLookup() {
            return new org.springframework.beans.factory.config.BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (!(bean instanceof org.springframework.security.core.userdetails.UserDetailsService users)) {
                        return bean;
                    }
                    return (org.springframework.security.core.userdetails.UserDetailsService) username -> {
                        if (USERNAME.equals(username)) {
                            throw new CannotCreateTransactionException("Could not open JPA EntityManager");
                        }
                        return users.loadUserByUsername(username);
                    };
                }
            };
        }
    }
}
