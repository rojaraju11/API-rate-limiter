package dev.ratelimit.model;

public record Decision(boolean allowed, long remaining, long retrySeconds) {}
