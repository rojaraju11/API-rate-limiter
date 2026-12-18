package dev.ratelimit.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("limiter")
public record Limits(int capacity, int refillPerSecond, boolean failOpen) {
    public Limits {
        if (capacity < 1 || capacity > 1_000_000 || refillPerSecond < 1 || refillPerSecond > 1_000_000) {
            throw new IllegalArgumentException("Capacity and refill per second must be between 1 and 1000000");
        }
    }
}
