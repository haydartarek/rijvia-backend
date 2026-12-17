package com.readyroad.readyroadbackend.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

class AuthRateLimitFilterTest {

    private final AtomicLong now = new AtomicLong(1_000_000);
    private final AuthRateLimiter limiter = new AuthRateLimiter(now::get);
    private final AuthRateLimitFilter filter = new AuthRateLimitFilter(limiter);

    private MockHttpServletRequest post(String path, String peer) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRequestURI(path);
        request.setRemoteAddr(peer);
        return request;
    }

    private MockHttpServletResponse call(MockHttpServletRequest request, int downstreamStatus) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> ((MockHttpServletResponse) res).setStatus(downstreamStatus);
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    void windowSlidesAndForgetsOldHits() {
        Duration window = Duration.ofMinutes(5);
        assertThat(limiter.hit("k", window)).isEqualTo(1);
        assertThat(limiter.hit("k", window)).isEqualTo(2);
        now.addAndGet(Duration.ofMinutes(5).toMillis() + 1);
        assertThat(limiter.count("k", window)).isZero();
        assertThat(limiter.hit("k", window)).isEqualTo(1);
    }

    @Test
    void loginIsLimitedPerAddressAndAnswersWithRetryAfter() throws Exception {
        for (int i = 0; i < 30; i++) {
            assertThat(call(post("/api/auth/login", "198.51.100.7"), 200).getStatus()).isEqualTo(200);
        }
        MockHttpServletResponse blocked = call(post("/api/auth/login", "198.51.100.7"), 200);
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(Long.parseLong(blocked.getHeader("Retry-After"))).isBetween(1L, 300L);
        assertThat(blocked.getContentAsString()).contains("Too Many Requests");

        // Another visitor is not affected, and the first one recovers after the window.
        assertThat(call(post("/api/auth/login", "198.51.100.8"), 200).getStatus()).isEqualTo(200);
        now.addAndGet(Duration.ofMinutes(5).toMillis() + 1);
        assertThat(call(post("/api/auth/login", "198.51.100.7"), 200).getStatus()).isEqualTo(200);
    }

    @Test
    void repeatedWrongPasswordsBlockTheAddressButSuccessfulLoginsDoNotCount() throws Exception {
        for (int i = 0; i < 10; i++) {
            call(post("/api/auth/login", "198.51.100.9"), 200);
        }
        for (int i = 0; i < 15; i++) {
            assertThat(call(post("/api/auth/login", "198.51.100.9"), 401).getStatus()).isEqualTo(401);
        }
        assertThat(call(post("/api/auth/login", "198.51.100.9"), 200).getStatus()).isEqualTo(429);
    }

    @Test
    void otherEndpointsHaveTheirOwnLimits() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(call(post("/api/auth/forgot-password", "198.51.100.7"), 200).getStatus()).isEqualTo(200);
        }
        assertThat(call(post("/api/auth/forgot-password", "198.51.100.7"), 200).getStatus()).isEqualTo(429);
        assertThat(call(post("/api/auth/register", "198.51.100.7"), 201).getStatus()).isEqualTo(201);
    }

    @Test
    void readsAndOtherPathsAreNeverLimited() throws Exception {
        for (int i = 0; i < 100; i++) {
            MockHttpServletRequest get = new MockHttpServletRequest("GET", "/api/auth/login");
            get.setRequestURI("/api/auth/login");
            get.setRemoteAddr("198.51.100.7");
            assertThat(call(get, 200).getStatus()).isEqualTo(200);
            assertThat(call(post("/api/exams/start", "198.51.100.7"), 200).getStatus()).isEqualTo(200);
        }
    }

    @Test
    void forwardedAddressIsTrustedOnlyFromAPrivatePeer() throws Exception {
        // Behind the proxy: each real visitor gets their own bucket.
        for (int i = 0; i < 30; i++) {
            MockHttpServletRequest request = post("/api/auth/login", "172.18.0.5");
            request.addHeader("X-Forwarded-For", "203.0.113.9");
            call(request, 200);
        }
        MockHttpServletRequest sameVisitor = post("/api/auth/login", "172.18.0.5");
        sameVisitor.addHeader("X-Forwarded-For", "203.0.113.9");
        assertThat(call(sameVisitor, 200).getStatus()).isEqualTo(429);

        MockHttpServletRequest otherVisitor = post("/api/auth/login", "172.18.0.5");
        otherVisitor.addHeader("X-Forwarded-For", "203.0.113.10");
        assertThat(call(otherVisitor, 200).getStatus()).isEqualTo(200);

        // A public peer cannot choose its own bucket by forging the header.
        for (int i = 0; i < 30; i++) {
            MockHttpServletRequest forged = post("/api/auth/login", "198.51.100.77");
            forged.addHeader("X-Forwarded-For", "192.0.2." + i);
            call(forged, 200);
        }
        MockHttpServletRequest forgedAgain = post("/api/auth/login", "198.51.100.77");
        forgedAgain.addHeader("X-Forwarded-For", "192.0.2.200");
        assertThat(call(forgedAgain, 200).getStatus()).isEqualTo(429);
    }

    @Test
    void canBeSwitchedOffByConfiguration() throws Exception {
        ReflectionTestUtils.setField(filter, "enabled", false);
        for (int i = 0; i < 100; i++) {
            assertThat(call(post("/api/auth/login", "198.51.100.7"), 200).getStatus()).isEqualTo(200);
        }
    }
}
