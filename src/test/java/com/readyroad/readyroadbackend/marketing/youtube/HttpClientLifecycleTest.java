package com.readyroad.readyroadbackend.marketing.youtube;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;
import com.readyroad.readyroadbackend.marketing.analytics.GoogleReadOnlyHttpClient;
import com.readyroad.readyroadbackend.marketing.config.MarketingProperties;
import com.readyroad.readyroadbackend.service.AdminLearningStore;
import com.readyroad.readyroadbackend.service.BackendMessageService;
import com.readyroad.readyroadbackend.service.GoogleOAuthService;
import com.readyroad.readyroadbackend.service.LearningNotificationTransport;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Offline tests for ownership and Spring destruction callbacks. */
@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class HttpClientLifecycleTest {

    @Test
    void notificationTransportClosesItsOwnedClient() throws Exception {
        assertOwnedClientCloses(LearningNotificationTransport.class, () -> {
            try {
                return new LearningNotificationTransport(mock(JdbcTemplate.class),
                        mock(UserRepository.class), mock(JavaMailSender.class),
                        new ObjectMapper(), mock(AdminLearningStore.class));
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        }, "http", 10, HttpClient.Redirect.NEVER);
    }

    @Test
    void googleOAuthClosesItsOwnedClient() throws Exception {
        assertOwnedClientCloses(GoogleOAuthService.class,
                () -> new GoogleOAuthService(new ObjectMapper(), mock(BackendMessageService.class)),
                "httpClient", 12, HttpClient.Redirect.NEVER);
    }

    @Test
    void googleAnalyticsClosesItsOwnedClient() throws Exception {
        assertOwnedClientCloses(GoogleReadOnlyHttpClient.class, GoogleReadOnlyHttpClient::new,
                "httpClient", 10, HttpClient.Redirect.NORMAL);
    }

    @Test
    void youtubeClosesItsOwnedClient() throws Exception {
        assertOwnedClientCloses(OfficialYouTubeReadClient.class,
                () -> new OfficialYouTubeReadClient(new ObjectMapper(), mock(MarketingProperties.class)),
                "httpClient", 30, HttpClient.Redirect.NEVER);
    }

    @Test
    void youtubeDoesNotCloseBorrowedClient() {
        HttpClient borrowed = mock(HttpClient.class);
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(OfficialYouTubeReadClient.class,
                    () -> new OfficialYouTubeReadClient(new ObjectMapper(),
                            mock(MarketingProperties.class), borrowed));
            context.refresh();
            assertThat(clientOf(context.getBean(OfficialYouTubeReadClient.class), "httpClient"))
                    .isSameAs(borrowed);
        }
        verifyNoInteractions(borrowed);
    }

    @Test
    void contextShutdownCompletesAfterAnInFlightLoopbackRequest() throws Exception {
        CountDownLatch requestArrived = new CountDownLatch(1);
        CountDownLatch releaseResponse = new CountDownLatch(1);
        CountDownLatch shutdownStarted = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/lifecycle", exchange -> {
            try (exchange) {
                requestArrived.countDown();
                boolean released = releaseResponse.await(5, TimeUnit.SECONDS);
                byte[] body = (released ? "ok" : "timeout").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(released ? 200 : 503, body.length);
                exchange.getResponseBody().write(body);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            }
        });
        var context = new AnnotationConfigApplicationContext();
        HttpClient client = null;
        FutureTask<Void> closing = null;
        try {
            server.start();
            context.registerBean(GoogleReadOnlyHttpClient.class, GoogleReadOnlyHttpClient::new);
            context.refresh();
            client = clientOf(context.getBean(GoogleReadOnlyHttpClient.class), "httpClient");
            URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/lifecycle");
            var response = client.sendAsync(HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(8)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(requestArrived.await(4, TimeUnit.SECONDS)).isTrue();
            closing = new FutureTask<>(() -> {
                shutdownStarted.countDown();
                context.close();
                return null;
            });
            Thread.ofPlatform().daemon(true).name("http-lifecycle-test-close").start(closing);
            assertThat(shutdownStarted.await(2, TimeUnit.SECONDS)).isTrue();
            // The request is still in flight; graceful context close must not finish yet.
            FutureTask<Void> pendingClose = closing;
            assertThrows(TimeoutException.class, () -> pendingClose.get(150, TimeUnit.MILLISECONDS));
            releaseResponse.countDown();
            var result = response.get(5, TimeUnit.SECONDS);
            assertThat(result.statusCode()).isEqualTo(200);
            assertThat(result.body()).isEqualTo("ok");
            closing.get(5, TimeUnit.SECONDS);
            assertThat(client.isTerminated()).isTrue();
        } finally {
            releaseResponse.countDown();
            server.stop(0);
            if (client != null && !client.isTerminated()) {
                client.shutdownNow();
            }
            if (closing != null && !closing.isDone()) {
                closing.cancel(true);
            }
            context.close();
        }
    }

    private static <T> void assertOwnedClientCloses(Class<T> type, Supplier<T> supplier,
            String fieldName, int connectSeconds, HttpClient.Redirect redirect) throws Exception {
        HttpClient client;
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(type, supplier);
            context.refresh();
            client = clientOf(context.getBean(type), fieldName);
            assertThat(client.isTerminated()).isFalse();
            assertThat(client.connectTimeout()).contains(Duration.ofSeconds(connectSeconds));
            assertThat(client.followRedirects()).isEqualTo(redirect);
        }
        // Observe the client's state, without closing it ourselves before the assertion.
        try {
            assertThat(client.awaitTermination(Duration.ofSeconds(2))).isTrue();
            assertThat(client.isTerminated()).isTrue();
        } finally {
            if (!client.isTerminated()) {
                client.shutdownNow();
            }
        }
    }

    private static HttpClient clientOf(Object bean, String fieldName) {
        Object field = ReflectionTestUtils.getField(bean, fieldName);
        assertThat(field).isInstanceOf(HttpClient.class);
        return (HttpClient) field;
    }
}
