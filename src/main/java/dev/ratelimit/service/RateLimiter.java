package dev.ratelimit.service;

import dev.ratelimit.config.Limits;
import dev.ratelimit.exception.LimiterUnavailableException;
import dev.ratelimit.model.Decision;
import dev.ratelimit.repository.BucketRepository;
import java.util.Optional;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
public class RateLimiter {
    private final BucketRepository repository;
    private final Limits limits;

    public RateLimiter(BucketRepository repository, Limits limits) {
        this.repository = repository;
        this.limits = limits;
    }

    private String clientHash(String client) {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(digest.digest(
                    client.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    // Empty means Redis was unavailable and the policy allows bypass.
    public Optional<Decision> check(String client) {
        String key = "demo:bucket:" + clientHash(client);
        try {
            return Optional.of(repository.consume(key, limits));
        } catch (DataAccessException ex) {
            LoggerFactory.getLogger(RateLimiter.class).warn("Redis failure {}, failOpen={}",
                    ex.getClass().getSimpleName(), limits.failOpen());
            if (limits.failOpen()) {
                return Optional.empty();
            }
            throw new LimiterUnavailableException(ex);
        }
    }
}
