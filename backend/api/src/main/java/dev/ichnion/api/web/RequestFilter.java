package dev.ichnion.api.web;

import dev.ichnion.api.security.Problems;
import dev.ichnion.common.Correlation;
import dev.ichnion.common.IchnionProperties;
import dev.ichnion.common.service.RateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Runs first: gives the request a correlation id, caps its size and applies the per-address rate limit. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class RequestFilter extends OncePerRequestFilter {

    private static final int MAX_BODY_BYTES = 64 * 1024;

    private final RateLimiter limiter;
    private final int requestsPerMinute;

    RequestFilter(RateLimiter limiter, IchnionProperties properties) {
        this.limiter = limiter;
        this.requestsPerMinute = properties.limits().requestsPerMinute();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // Always our own id: a client-supplied one could forge log entries.
        String correlationId = Correlation.newId();
        response.setHeader("X-Correlation-Id", correlationId);
        response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'; sandbox");
        try (var ignored = MDC.putCloseable(Correlation.MDC_KEY, correlationId)) {
            boolean hasBody = request.getContentLengthLong() != 0 && !request.getMethod().equals("GET");
            if (request.getContentLengthLong() > MAX_BODY_BYTES || (hasBody && request.getHeader("Transfer-Encoding") != null)) {
                Problems.write(response, 413, "TOO_LARGE", "The request is too large");
            } else if (!limiter.allow("ip:" + request.getRemoteAddr(), requestsPerMinute, Duration.ofMinutes(1))) {
                response.setHeader("Retry-After", "60");
                Problems.write(response, 429, "RATE_LIMITED", "Too many requests. Please wait a minute");
            } else {
                chain.doFilter(request, response);
            }
        }
    }
}
