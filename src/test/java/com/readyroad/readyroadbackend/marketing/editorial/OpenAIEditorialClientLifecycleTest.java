package com.readyroad.readyroadbackend.marketing.editorial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.openai.client.OpenAIClient;
import com.openai.core.http.HttpResponseFor;
import com.openai.errors.OpenAIIoException;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.services.blocking.ResponseService;
import com.readyroad.readyroadbackend.marketing.config.MarketingProperties;
import com.readyroad.readyroadbackend.marketing.content.ContentLocale;
import com.readyroad.readyroadbackend.marketing.content.OpenAIContentGenerationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

@Timeout(20)
class OpenAIEditorialClientLifecycleTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void lazyClientIsReusedAndClosedOnceBySpringContext() throws Exception {
        var owned = mock(OpenAIClient.class);
        var raw = rawResponses(owned);
        when(raw.create(any(ResponseCreateParams.class))).thenAnswer(call -> success(call.getArgument(0)));
        var creations = new AtomicInteger();
        var adapter = adapter(null, () -> {
            creations.incrementAndGet();
            return owned;
        });
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(OpenAIResponsesEditorialTranslationClient.class, () -> adapter);
            context.refresh();
            assertThat(creations.get()).isZero();
            assertThat(adapter.adapt(request())).isNotNull();
            assertThat(adapter.adaptKeyword(request())).isNotNull();
            assertThat(creations.get()).isOne();
            verify(owned, never()).close();
        }
        verify(owned, times(1)).close();
        adapter.closeClient();
        verify(owned, times(1)).close();
        expectFailure(() -> adapter.adapt(request()), "OPENAI_CLIENT_FAILURE");
        assertThat(creations.get()).isOne();
    }

    @Test
    void concurrentFailureRetiresOldClientOnlyAfterLastRequestFinishes() throws Exception {
        var old = mock(OpenAIClient.class);
        var replacement = mock(OpenAIClient.class);
        var raw = rawResponses(old);
        var newRaw = rawResponses(replacement);
        when(newRaw.create(any(ResponseCreateParams.class))).thenAnswer(call -> success(call.getArgument(0)));
        var entered = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var calls = new AtomicInteger();
        when(raw.create(any(ResponseCreateParams.class))).thenAnswer(call -> {
            if (calls.incrementAndGet() == 1) {
                entered.countDown();
                assertThat(resume.await(5, TimeUnit.SECONDS)).isTrue();
                return success(call.getArgument(0));
            }
            throw networkFailure();
        });
        var creations = new AtomicInteger();
        var adapter = adapter(null, () -> switch (creations.incrementAndGet()) {
            case 1 -> old;
            case 2 -> replacement;
            default -> throw new AssertionError("Unexpected client creation");
        });
        var worker = Executors.newSingleThreadExecutor();
        try {
            var first = worker.submit(() -> adapter.adapt(request()));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            expectFailure(() -> adapter.adaptKeyword(request()), "NETWORK_INTERRUPTION");
            verify(old, never()).close();
            assertThat(adapter.adaptKeyword(request())).isNotNull();
            assertThat(creations.get()).isEqualTo(2);
            verify(old, never()).close();
            resume.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS)).isNotNull();
            verify(old, times(1)).close();
            verify(replacement, never()).close();
            assertThat(adapter.adapt(request())).isNotNull();
            assertThat(creations.get()).isEqualTo(2);
        } finally {
            resume.countDown();
            try {
                worker.shutdown();
                if (!worker.awaitTermination(5, TimeUnit.SECONDS)) {
                    worker.shutdownNow();
                }
            } finally {
                adapter.closeClient();
            }
        }
        verify(old, times(1)).close();
        verify(replacement, times(1)).close();
    }

    @Test
    void shutdownRejectsNewRequestsButLetsActiveRequestFinish() throws Exception {
        var owned = mock(OpenAIClient.class);
        var raw = rawResponses(owned);
        var entered = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        when(raw.create(any(ResponseCreateParams.class))).thenAnswer(call -> {
            entered.countDown();
            assertThat(resume.await(5, TimeUnit.SECONDS)).isTrue();
            return success(call.getArgument(0));
        });
        var creations = new AtomicInteger();
        var adapter = adapter(null, () -> {
            creations.incrementAndGet();
            return owned;
        });
        var worker = Executors.newSingleThreadExecutor();
        try {
            var first = worker.submit(() -> adapter.adapt(request()));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            adapter.closeClient();
            adapter.closeClient();
            verify(owned, never()).close();
            expectFailure(() -> adapter.adaptKeyword(request()), "OPENAI_CLIENT_FAILURE");
            assertThat(creations.get()).isOne();
            resume.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS)).isNotNull();
            verify(owned, times(1)).close();
        } finally {
            resume.countDown();
            try {
                worker.shutdown();
                if (!worker.awaitTermination(5, TimeUnit.SECONDS)) {
                    worker.shutdownNow();
                }
            } finally {
                adapter.closeClient();
            }
        }
        verify(owned, times(1)).close();
    }

    @Test
    void borrowedClientIsNotClosedEvenAfterFailureAndReplacement() throws Exception {
        var borrowed = mock(OpenAIClient.class);
        var owned = mock(OpenAIClient.class);
        var raw = rawResponses(borrowed);
        when(raw.create(any(ResponseCreateParams.class))).thenThrow(networkFailure());
        var newRaw = rawResponses(owned);
        when(newRaw.create(any(ResponseCreateParams.class))).thenAnswer(call -> success(call.getArgument(0)));
        var creations = new AtomicInteger();
        var adapter = adapter(borrowed, () -> {
            creations.incrementAndGet();
            return owned;
        });
        try {
            assertThat(creations.get()).isZero();
            expectFailure(() -> adapter.adapt(request()), "NETWORK_INTERRUPTION");
            verify(borrowed, never()).close();
            assertThat(adapter.adaptKeyword(request())).isNotNull();
            assertThat(creations.get()).isOne();
        } finally {
            adapter.closeClient();
        }
        verify(borrowed, never()).close();
        verify(owned, times(1)).close();
    }

    @Test
    void bodyReadFailureClosesRawResponseAndRetiresOwnedClient() throws Exception {
        var owned = mock(OpenAIClient.class);
        var replacement = mock(OpenAIClient.class);
        var raw = rawResponses(owned);
        var response = responseWithBody(new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("offline body read failure");
            }
        });
        when(raw.create(any(ResponseCreateParams.class))).thenReturn(response);
        var newRaw = rawResponses(replacement);
        when(newRaw.create(any(ResponseCreateParams.class))).thenAnswer(call -> success(call.getArgument(0)));
        var creations = new AtomicInteger();
        var adapter = adapter(null, () -> switch (creations.incrementAndGet()) {
            case 1 -> owned;
            case 2 -> replacement;
            default -> throw new AssertionError("Unexpected client creation");
        });
        try {
            expectFailure(() -> adapter.adaptKeyword(request()), "NETWORK_INTERRUPTION");
            verify(response, times(1)).close();
            verify(owned, times(1)).close();
            assertThat(adapter.adapt(request())).isNotNull();
            assertThat(creations.get()).isEqualTo(2);
        } finally {
            adapter.closeClient();
        }
        verify(owned, times(1)).close();
        verify(replacement, times(1)).close();
    }

    private OpenAIResponsesEditorialTranslationClient adapter(OpenAIClient borrowed, Supplier<OpenAIClient> factory) {
        var properties = new MarketingProperties();
        properties.getContent().setApiKey("test-only-key");
        return new OpenAIResponsesEditorialTranslationClient(properties, mapper, borrowed, factory);
    }

    private static void expectFailure(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(OpenAIContentGenerationException.class,
                error -> assertThat(error.errorCode()).isEqualTo(code));
    }

    private static OpenAIIoException networkFailure() {
        return new OpenAIIoException("offline I/O failure", new SocketException("offline"));
    }

    private static ResponseService.WithRawResponse rawResponses(OpenAIClient client) {
        var responses = mock(ResponseService.class);
        var raw = mock(ResponseService.WithRawResponse.class);
        when(client.responses()).thenReturn(responses);
        when(responses.withRawResponse()).thenReturn(raw);
        return raw;
    }

    @SuppressWarnings("unchecked")
    private static HttpResponseFor<Response> responseWithBody(InputStream body) {
        HttpResponseFor<Response> response = mock(HttpResponseFor.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(body);
        return response;
    }

    private HttpResponseFor<Response> success(ResponseCreateParams params) throws Exception {
        var payload = mapper.createObjectNode();
        payload.put("sourceLanguage", "EN").put("targetLanguage", "NL").put("sourceVersionId", 12)
                .put("focusKeyword", "theorie-examen oefenen");
        if (!params.input().orElseThrow().asText().startsWith("sourceLanguage: ")) {
            payload.put("title", "Titel").put("slug", "titel").put("summary", "Samenvatting")
                    .put("body", "Inhoud").put("metaTitle", "Titel")
                    .put("metaDescription", "Beschrijving").put("cta", "Oefen nu");
        }
        var envelope = mapper.createObjectNode().put("model", "offline-fixture");
        envelope.putObject("usage").put("input_tokens", 12).put("output_tokens", 8);
        envelope.putArray("output").addObject().put("type", "message").putArray("content")
                .addObject().put("type", "output_text").put("text", payload.toString());
        return responseWithBody(new ByteArrayInputStream(mapper.writeValueAsBytes(envelope)));
    }

    private static EditorialTranslationClient.AdaptRequest request() {
        return new EditorialTranslationClient.AdaptRequest(1, 12, ContentLocale.EN, ContentLocale.NL,
                "Article title", "article-slug", "Summary", "Article body", "driving theory practice",
                "Meta title", "Meta description", "Start learning");
    }

}
