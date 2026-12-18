package dev.ratelimit.exception;

public class LimiterUnavailableException extends RuntimeException {
    public LimiterUnavailableException(Throwable cause) {
        super("Rate limiter unavailable", cause);
    }
}
