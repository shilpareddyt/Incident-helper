package com.incidenthelper.audit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Logs slow requests, so that a timeout in a calling service can be traced to this one. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SlowRequestFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(SlowRequestFilter.class);

    private final Duration threshold;

    public SlowRequestFilter(@Value("${slow-request-threshold:2s}") Duration threshold) {
        this.threshold = threshold;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } finally {
            Duration took = Duration.ofNanos(System.nanoTime() - start);
            if (took.compareTo(threshold) >= 0) {
                // Without the query string, which can hold usernames
                log.warn("Slow request: {} {} took {} ms", request.getMethod(), request.getRequestURI(), took.toMillis());
            }
        }
    }
}
