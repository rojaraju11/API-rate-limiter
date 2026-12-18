package dev.ratelimit;

import java.util.UUID;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;

@EnabledIfEnvironmentVariable(named = "REDIS_TESTS", matches = "true")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RedisIntegrationTest {
    private final RestClient client = RestClient.create();
    private ServletWebServerApplicationContext first, second;

    private ServletWebServerApplicationContext start() {
        return (ServletWebServerApplicationContext) new SpringApplicationBuilder(Application.class)
                .run("--server.port=0", "--limiter.capacity=3", "--limiter.refill-per-second=1",
                        "--limiter.fail-open=false");
    }

    @BeforeAll
    void launch() {
        first = start();
        second = start();
        get(first, UUID.randomUUID().toString());
        get(second, UUID.randomUUID().toString());
    }

    @AfterAll
    void stop() {
        if (second != null) second.close();
        if (first != null) first.close();
    }

    private int get(ServletWebServerApplicationContext app, String key) {
        String url = "http://localhost:" + app.getWebServer().getPort();
        var request = client.get().uri(url + (key == null ? "/actuator/health" : "/api/demo"));
        if (key != null) request.header("X-API-Key", key);
        return request.exchange((req, res) -> res.getStatusCode().value());
    }

    @Test
    void dashboardIsPublicButDemoStillRequiresKey() {
        String base = "http://localhost:" + first.getWebServer().getPort();
        for (String path : new String[]{"/", "/dashboard.css", "/dashboard.js", "/api/demo"}) {
            int status = client.get().uri(base + path)
                    .exchange((req, res) -> res.getStatusCode().value());
            assertEquals(path.equals("/api/demo") ? 400 : 200, status, path);
        }
    }

    @Test
    void healthWithoutKey() {
        assertEquals(200, get(first, null));
    }

    @Test
    void sharedLimitIndependentClientsAndPartialRefill() throws Exception {
        String key = UUID.randomUUID().toString();
        for (int i = 0; i < 3; i++) assertEquals(200, get(first, key));
        assertEquals(429, get(second, key));
        assertEquals(200, get(second, UUID.randomUUID().toString()));
        Thread.sleep(1100);
        assertEquals(200, get(second, key));
        assertEquals(429, get(first, key));
    }

    @Test
    void simultaneousBurstAcrossInstances() throws Exception {
        String key = UUID.randomUUID().toString();
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = IntStream.range(0, 20).mapToObj(i -> pool.submit(() -> {
                gate.await();
                return get(i % 2 == 0 ? first : second, key);
            })).toList();
            gate.countDown();
            int accepted = 0;
            for (var result : results) {
                int status = result.get(5, TimeUnit.SECONDS);
                if (status == 200) accepted++;
                else assertEquals(429, status);
            }
            assertEquals(3, accepted);
        }
    }
}
