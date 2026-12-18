# distributed-api-rate-limiter

A Java 21 backend that protects a demo API from bursts and sustained overuse. A per-JVM counter would give a client another budget every time traffic reached a different replica. Here every replica spends from the same Redis bucket.

## Architecture

```mermaid
flowchart LR
    C[Client] --> LB[Load balancer or direct requests]
    LB --> A[Spring Boot A]
    LB --> B[Spring Boot B]
    A --> R[(Shared Redis primary)]
    B --> R
    R --> L[Atomic Lua script]
    L --> R
```

Each server runs the same filter, service, repository and controller. Spring Boot 3.5 provides MVC and Actuator. Spring Data Redis uses Lettuce. Maven builds the app, JUnit 5 and Mockito test it, and k6 drives HTTP traffic. No rate limiter library or background refill job is involved.

## Run locally

Install JDK 21 and run a Redis server locally (for example, run `redis-server` in a Linux or WSL terminal with Redis installed) or use a reachable external Redis primary. Use a maintained Redis release supporting Lua scripting. Docker is optional. The wrapper downloads Maven and dependencies on first use.

From the project root in PowerShell

```powershell
.\mvnw.cmd test
.\mvnw.cmd spring-boot:run
```

On Linux/macOS use `sh mvnw test` and `sh mvnw spring-boot:run`. To run two instances, build once with `./mvnw.cmd package` on Windows and run each command in a separate terminal with the same Redis settings.

```sh
java -jar target/distributed-api-rate-limiter-1.0.0.jar --server.port=8080
java -jar target/distributed-api-rate-limiter-1.0.0.jar --server.port=8081
```

Set environment variables before startup. For example, PowerShell accepts `$env:BUCKET_CAPACITY='3'`.

| Variable | Default | Meaning |
|---|---|---|
| BUCKET_CAPACITY | 10 | Maximum burst |
| REFILL_RATE | 2 | Tokens per second |
| FAIL_OPEN | false | Allow requests on Redis access failure |
| SPRING_DATA_REDIS_HOST | localhost | Redis hostname |
| SPRING_DATA_REDIS_PORT | 6379 | Redis port |
| SPRING_DATA_REDIS_DATABASE | 0 | Shared logical database |
| SPRING_DATA_REDIS_SSL_ENABLED | false | Enable TLS |

Inject SPRING_DATA_REDIS_USERNAME and SPRING_DATA_REDIS_PASSWORD through the environment if required. Keep secrets out of source control. Connection and command timeouts default to one second here. Limits accepts integers from 1 to 1,000,000 for both numeric bucket settings.

On this Windows machine Maven needed the Windows trusted root certificates to download dependencies. If Java reports a PKIX error and your Windows store trusts the repository, set this for the current PowerShell session before running Maven.

```powershell
$env:MAVEN_OPTS='-Djavax.net.ssl.trustStoreType=Windows-ROOT -Djavax.net.ssl.trustStore=NONE'
```

Use Linux Redis (including WSL) for the integration suite. A legacy Windows Redis 5.0.14.1 binary returned metadata that caused a malformed Unicode escape error in the Actuator health check.

## Testing dashboard

With Redis and Spring Boot running, open [localhost:8080](http://localhost:8080/). Spring Boot serves the HTML, CSS and vanilla JavaScript directly. Only the dashboard files and health endpoint bypass the key check.

1. Enter a demo key such as `alice` and click **Send Single Request**. Check the HTTP status and remaining token count.
2. Set 25 requests and a 0 ms interval. Click **Send Concurrent Requests** to launch a burst. Browser connection limits may queue some requests. A positive interval spaces out launches without waiting for earlier responses.
3. Switch to `bob` and send a single request to see an independent bucket. Totals and the chart cover all keys since the last clear. Remaining tokens reflect the last completed response for the current key and show a dash when unavailable.
4. **Clear Results** resets the display only. Redis continues refilling normally.

The browser calls GET /api/demo with X-API-Key. The log shows the latest 500 completions with local start times. Average time includes all completed attempts, including network failures. Failed counts include everything except 200 and 429. Use test identifiers only. The dashboard is public and the input is visible.

## Try the API

Use curl.exe in Windows PowerShell if curl is an alias.

```sh
curl -i http://localhost:8080/actuator/health
curl -i -H "X-API-Key: alice" http://localhost:8080/api/demo
curl -i -H "X-API-Key: bob" http://localhost:8080/api/demo
curl -i http://localhost:8080/api/demo
```

A fresh Alice receives 200, body `Request accepted` and `X-RateLimit-Remaining: 9`. Bob has his own budget. The final call returns 400. For a visible rejection, start with capacity 1 and refill 1, then issue two Alice calls within a second. The second returns 429 with zero remaining and `Retry-After: 1`.

## Request lifecycle and token math

1. RateLimitFilter bypasses the dashboard files and exact health path. Other requests require a nonblank X-API-Key. The filter trims surrounding spaces.
2. RateLimiter hashes the client identifier with SHA-256. BucketRepository passes a single `demo:bucket:<hex digest>` key and the policy to bucket.lua through StringRedisTemplate.
3. Lua reads Redis TIME and the stored balance and timestamp. New clients start full. Each token is 1,000 units. Each elapsed millisecond adds REFILL_RATE units up to capacity. Backward clock movement cannot create negative elapsed time.
4. If 1,000 units are available the script deducts them. Otherwise it preserves the fraction and rounds the wait up to whole seconds. For example, 250 ms at two tokens per second restores half a token. Two such intervals restore one even if the first attempt was rejected.
5. The script writes both fields and refreshes the expiry to `ceil(capacity * 1000 / rate)` milliseconds. By then even an empty bucket would be full. Redis executes the script without interleaving another client's commands, so two servers cannot both spend the last token.
6. The filter reports remaining whole tokens and either calls DemoController or stops with 429. A token pays for admission even if downstream work fails.

## Tests

Default tests mock the repository and cover acceptance, rejection, blank keys and both outage policies. For the real Lua tests use a dedicated test Redis and run in PowerShell

```powershell
$env:REDIS_TESTS='true'
.\mvnw.cmd test
Remove-Item Env:REDIS_TESTS
```

On Unix use `REDIS_TESTS=true sh mvnw test`. RedisIntegrationTest starts two HTTP servers in one JVM on random ports with separate Spring contexts and a shared Redis. It checks health, independent keys, refill, cross-server consumption and a concurrent burst. UUID keys expire automatically. The burst assumes all requests arrive within one second, before the next refill. Slow CI or remote Redis can invalidate that assumption.

## Load testing

Install Grafana k6 and start the servers you intend to test. Run only against systems you control.

```sh
k6 run load/demo.js
k6 run -e HOSTS=http://localhost:8080,http://localhost:8081 -e CLIENTS=100 -e VUS=10 -e DURATION=30s load/demo.js
```

The default is five virtual users sharing one key for 15 seconds without pauses. Compare that with many clients. Read http_reqs for total throughput, http_req_duration for aggregate latency including p95, accepted_requests for admitted throughput, and rejected_requests and rejection_rate for throttling. Only 200 and 429 are expected. A 503 fails the error threshold. A high request rate dominated by 429s says little about downstream capacity. Record the hardware, Redis distance, configuration, duration and warmup before comparing runs.

## Performance Benchmarks

A single local Spring Boot instance with Redis on WSL 2 handled **150,233 requests across three runs**. Throughput includes both accepted (HTTP 200) and rate-limited (HTTP 429) responses.

| Metric               | 10 VUs | 50 VUs | 100 VUs |
|----------------------|-------:|-------:|--------:|
| Duration             |    30s |    60s |     60s |
| Total requests       | 24,539 | 61,172 |  64,522 |
| Throughput (req/s)   | 817.72 | 1,019.37 | 1,074.29 |
| Accepted requests    |  6,578 | 12,738 |  12,899 |
| Rejected requests    | 17,961 | 48,434 |  51,623 |
| Average latency (ms) |  11.45 |  45.48 |   84.86 |
| P95 latency (ms)     |  26.92 | 102.42 |  151.41 |
| Unexpected failures  |     0% |     0% |      0% |

## Failure handling and limitations

* Fail-closed (default) returns 503 when Redis access fails. This protects downstream capacity at the cost of availability. Fail-open continues without quota headers and may overload the API. Actuator can still report DOWN because it checks Redis separately.
* A timeout may happen after Redis has spent a token. The application does not retry an ambiguous debit. One Redis round trip per request adds latency and makes the primary a throughput limit.
* The header identifies clients without authenticating them. Anyone can rotate keys, evade the limit and increase memory usage. In production derive identity from verified credentials. Hashing keeps raw keys out of Redis key names.
* All routes covered by the filter share a policy. Keep settings identical across replicas and isolate environments by database. Eviction, lost writes during failover or a Redis reset can restore tokens early. Atomic execution provides concurrency control within a primary.
* Retry-After is rounded to seconds and cannot reserve the next token. Redis wall-clock jumps can affect refill. Consider aggregated outage logging before running under sustained failure.

## Interview questions

1. **Why would a synchronized Java method fail here?** Its lock covers one JVM. Another server could spend the same token.
2. **Why use Lua instead of GET followed by SET?** Lua checks and updates the balance in one serialized operation. Separate commands allow a stale read.
3. **What controls burst size?** Capacity. Ten tokens allow ten immediate admissions from full, then refill controls sustained traffic.
4. **Why store thousandths?** A rejected call after 100 ms at two tokens per second retains 200 units for the next call.
5. **Why read Redis TIME?** Servers with different local clocks use the same time source for each decision.
6. **Why refresh expiry on rejection?** A key must remain until discarding its partial balance is safe. The full refill interval is a conservative bound.
7. **Why return 503 instead of 429 on a connection failure?** There is no evidence the client exhausted its quota.
8. **How does the test demonstrate distributed consistency?** Two separate HTTP servers alternate requests with one client key. Together they admit only three in the initial burst.
9. **How would you add per-route limits?** Include a stable route identifier in the Redis key and select a policy for that route. Avoid raw URLs with unbounded IDs.
10. **How would you investigate a high p95?** Separate 200 and 429 latency, measure Redis command time, and compare one hot client with many independent clients under equal offered load.

## References and attribution

The implementation was written for this project. Official references cover [Redis token buckets with Lettuce](https://redis.io/docs/latest/develop/use-cases/rate-limiter/java-lettuce/), [Lua execution and atomicity](https://redis.io/docs/latest/develop/programmability/eval-intro/), [Spring Boot](https://docs.spring.io/spring-boot/) and [Grafana k6](https://grafana.com/docs/k6/latest/). Select the Spring Boot 3.5 documentation for this build.

Community projects checked for context include [prateek-code-22](https://github.com/prateek-code-22/rate-limiter) and [balajik10](https://github.com/balajik10/distributed-rate-limiter). The supplied [nithajr98 link](https://github.com/nithajr98/Distributed-Rate-Limiter) could not be verified and was excluded.
