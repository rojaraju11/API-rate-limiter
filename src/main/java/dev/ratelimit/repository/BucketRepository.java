package dev.ratelimit.repository;

import dev.ratelimit.config.Limits;
import dev.ratelimit.model.Decision;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

@Repository
public class BucketRepository {
    private final StringRedisTemplate redis;
    private final DefaultRedisScript<List> script = new DefaultRedisScript<>();

    public BucketRepository(StringRedisTemplate redis) {
        this.redis = redis;
        script.setLocation(new ClassPathResource("bucket.lua"));
        script.setResultType(List.class);
    }

    public Decision consume(String key, Limits limits) {
        List<?> result = redis.execute(script, List.of(key),
                Integer.toString(limits.capacity()), Integer.toString(limits.refillPerSecond()));
        return new Decision(Long.valueOf(1).equals(result.get(0)),
                (Long) result.get(1), (Long) result.get(2));
    }
}
