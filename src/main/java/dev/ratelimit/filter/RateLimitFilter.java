package dev.ratelimit.filter;

import dev.ratelimit.exception.LimiterUnavailableException;
import dev.ratelimit.model.Decision;
import dev.ratelimit.service.RateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class RateLimitFilter extends OncePerRequestFilter {
    private final RateLimiter limiter;

    public RateLimitFilter(RateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return switch (path) {
            case "/", "/index.html", "/dashboard.css", "/dashboard.js", "/actuator/health" -> true;
            default -> false;
        };
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws IOException, ServletException {
        String client = request.getHeader("X-API-Key");
        if (client == null || client.isBlank()) {
            response.sendError(400, "X-API-Key required");
            return;
        }
        Optional<Decision> result;
        try {
            result = limiter.check(client.trim());
        } catch (LimiterUnavailableException ex) {
            response.sendError(503);
            return;
        }
        if (result.isPresent()) {
            Decision decision = result.get();
            response.setHeader("X-RateLimit-Remaining", Long.toString(decision.remaining()));
            if (!decision.allowed()) {
                response.setHeader("Retry-After", Long.toString(decision.retrySeconds()));
                response.sendError(429);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
