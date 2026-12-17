package com.readyroad.readyroadbackend.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Per-address limits on the public authentication endpoints. Limits are
 * deliberately generous (a driving-school classroom shares one address) and
 * only stop automated guessing, account spam and e-mail flooding.
 */
@Component
@ConditionalOnProperty(name = "security.rate-limit.enabled", havingValue = "true", matchIfMissing = true)
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private record Rule(int maxRequests, Duration window) {
    }

    static final Map<String, Rule> RULES = Map.of(
            "/api/auth/login", new Rule(30, Duration.ofMinutes(5)),
            "/api/auth/register", new Rule(20, Duration.ofHours(1)),
            "/api/auth/forgot-password", new Rule(10, Duration.ofHours(1)),
            "/api/auth/reset-password", new Rule(20, Duration.ofHours(1)),
            "/api/auth/google/exchange", new Rule(30, Duration.ofMinutes(5)));

    private static final int MAX_LOGIN_FAILURES = 15;
    private static final Duration LOGIN_FAILURE_WINDOW = Duration.ofMinutes(10);
    private static final String LOGIN_PATH = "/api/auth/login";

    private final AuthRateLimiter limiter;

    @Value("${security.rate-limit.enabled:true}")
    private boolean enabled = true;

    public AuthRateLimitFilter() {
        this(new AuthRateLimiter());
    }

    AuthRateLimitFilter(AuthRateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !enabled
                || !"POST".equalsIgnoreCase(request.getMethod())
                || !RULES.containsKey(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {

        String path = request.getRequestURI();
        Rule rule = RULES.get(path);
        String ip = ClientIpResolver.resolve(request);
        String requestKey = "req|" + path + "|" + ip;

        if (limiter.hit(requestKey, rule.window()) > rule.maxRequests()) {
            reject(response, limiter.retryAfterSeconds(requestKey, rule.window()));
            return;
        }

        String failureKey = "login-fail|" + ip;
        if (LOGIN_PATH.equals(path) && limiter.count(failureKey, LOGIN_FAILURE_WINDOW) >= MAX_LOGIN_FAILURES) {
            reject(response, limiter.retryAfterSeconds(failureKey, LOGIN_FAILURE_WINDOW));
            return;
        }

        chain.doFilter(request, response);

        if (LOGIN_PATH.equals(path) && response.getStatus() == HttpServletResponse.SC_UNAUTHORIZED) {
            limiter.hit(failureKey, LOGIN_FAILURE_WINDOW);
        }
    }

    private void reject(HttpServletResponse response, long retryAfterSeconds) throws IOException {
        response.setStatus(429);
        response.setHeader("Retry-After", Long.toString(retryAfterSeconds));
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(
                "{\"error\":\"Too Many Requests\",\"message\":\"Too many attempts. Please wait and try again.\"}");
    }
}
