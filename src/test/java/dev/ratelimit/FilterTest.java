package dev.ratelimit;

import dev.ratelimit.config.Limits;
import dev.ratelimit.filter.RateLimitFilter;
import dev.ratelimit.model.Decision;
import dev.ratelimit.repository.BucketRepository;
import dev.ratelimit.service.RateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.mock.web.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FilterTest {
    private final BucketRepository repository = mock(BucketRepository.class);
    private final MockFilterChain chain = new MockFilterChain();

    private MockHttpServletResponse request(String key, boolean failOpen) throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/demo");
        request.addHeader("X-API-Key", key);
        var response = new MockHttpServletResponse();
        var limiter = new RateLimiter(repository, new Limits(10, 2, failOpen));
        new RateLimitFilter(limiter).doFilter(request, response, chain);
        return response;
    }

    @Test
    void accepts() throws Exception {
        when(repository.consume(anyString(), any())).thenReturn(new Decision(true, 9, 0));
        var response = request("a", false);
        assertNotNull(chain.getRequest());
        assertEquals("9", response.getHeader("X-RateLimit-Remaining"));
        assertNull(response.getHeader("Retry-After"));
    }

    @Test
    void rejects() throws Exception {
        when(repository.consume(anyString(), any())).thenReturn(new Decision(false, 0, 1));
        var response = request("a", true);
        assertEquals(429, response.getStatus());
        assertEquals("1", response.getHeader("Retry-After"));
        assertEquals("0", response.getHeader("X-RateLimit-Remaining"));
        assertNull(chain.getRequest());
    }

    @Test
    void blankKey() throws Exception {
        assertEquals(400, request(" ", false).getStatus());
        verifyNoInteractions(repository);
    }

    @Test
    void closed() throws Exception {
        when(repository.consume(anyString(), any())).thenThrow(new RedisConnectionFailureException("down"));
        assertEquals(503, request("a", false).getStatus());
        assertNull(chain.getRequest());
    }

    @Test
    void open() throws Exception {
        when(repository.consume(anyString(), any())).thenThrow(new RedisConnectionFailureException("down"));
        assertNull(request("a", true).getHeader("X-RateLimit-Remaining"));
        assertNotNull(chain.getRequest());
    }
}
