package com.restless.common.concurrency;

import com.restless.common.concurrency.DomainConcurrencyProperties.Domain;
import com.restless.common.concurrency.DomainConcurrencyProperties.Limit;
import com.restless.common.error.ErrorCode;
import com.restless.common.error.ErrorResponse;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * ADR-0011. 한 도메인이 서버의 요청 스레드와 DB 커넥션을 독점하지 못하게 도메인마다 동시 처리 수를 막는다.
 * 자리가 없으면 maxWait까지 기다리고, 기다리는 요청이 maxWaiting을 넘거나 시간이 지나면 503으로 거절한다.
 * 거절은 컨트롤러와 트랜잭션에 닿기 전이라 도메인 상태를 바꾸지 않는다.
 * 비동기 디스패치는 거르지 않는다. SSE 연결은 시작 요청이 끝나는 순간 자리를 돌려준다.
 */
public class DomainConcurrencyFilter extends OncePerRequestFilter {

    private static final Pattern DROP_RESERVATION = Pattern.compile("^/api/drops/[^/]+/reservations(/.*)?$");

    private final Map<Domain, Bulkhead> bulkheads = new EnumMap<>(Domain.class);
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public DomainConcurrencyFilter(DomainConcurrencyProperties properties, JsonMapper jsonMapper, Clock clock,
                                   MeterRegistry registry) {
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        properties.limits().forEach((domain, limit) -> bulkheads.put(domain, new Bulkhead(domain, limit, registry)));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Domain domain = classify(request.getRequestURI());
        Bulkhead bulkhead = domain == null ? null : bulkheads.get(domain);
        if (bulkhead == null) {
            chain.doFilter(request, response);
            return;
        }
        if (!bulkhead.acquire()) {
            reject(response);
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            bulkhead.release();
        }
    }

    /** 경로 앞부분으로 도메인을 고른다. 관리자와 주최자 경로, 결제, 인증은 막지 않는다. */
    static Domain classify(String uri) {
        if (uri == null) return null;
        if (uri.startsWith("/api/auctions/") || uri.equals("/api/auctions")) {
            // 관전 SSE는 오래 열려 있는 연결이라 대상이 아니다. 연결 수는 AUCTION_STREAM_BUSY 상한이 따로 막는다.
            return uri.endsWith("/stream") ? null : Domain.AUCTION;
        }
        if (uri.startsWith("/api/fan-meetings")) return Domain.FANMEETING;
        if (uri.startsWith("/api/performances") || uri.startsWith("/api/ticket-reservations")
                || uri.startsWith("/api/tickets")) {
            return Domain.TICKETING;
        }
        if (uri.startsWith("/api/drops")) {
            return DROP_RESERVATION.matcher(uri).matches() ? Domain.DROP_RESERVATION : Domain.DROP;
        }
        return null;
    }

    private void reject(HttpServletResponse response) throws IOException {
        ErrorCode code = ErrorCode.SERVER_BUSY;
        response.setStatus(code.getHttpStatus().value());
        response.setHeader(HttpHeaders.RETRY_AFTER, "1");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(jsonMapper.writeValueAsString(ErrorResponse.of(code, clock.instant())));
    }

    private static final class Bulkhead {
        private final Semaphore permits;
        private final Limit limit;
        private final AtomicInteger waiting = new AtomicInteger();
        private final Counter rejected;
        private final Timer waitAcquired;
        private final Timer waitRejected;

        Bulkhead(Domain domain, Limit limit, MeterRegistry registry) {
            this.limit = limit;
            this.permits = new Semaphore(limit.maxConcurrent());
            String tag = domain.name().toLowerCase();
            this.rejected = Counter.builder("restless.concurrency.rejected").tag("domain", tag).register(registry);
            // 자리를 얻거나 거절되기까지 기다린 시간. 이 필터는 http.server.requests 관측보다 앞에서 돌아
            // 여기서 기다린 시간은 요청 지연 지표에 들어가지 않는다 (#652).
            this.waitAcquired = waitTimer(registry, tag, "acquired");
            this.waitRejected = waitTimer(registry, tag, "rejected");
            Gauge.builder("restless.concurrency.active", permits,
                            p -> limit.maxConcurrent() - p.availablePermits())
                    .tag("domain", tag).register(registry);
            Gauge.builder("restless.concurrency.waiting", waiting, AtomicInteger::get)
                    .tag("domain", tag).register(registry);
        }

        private static Timer waitTimer(MeterRegistry registry, String tag, String outcome) {
            return Timer.builder("restless.concurrency.wait").tag("domain", tag).tag("outcome", outcome)
                    .publishPercentileHistogram().register(registry);
        }

        boolean acquire() {
            long started = System.nanoTime();
            boolean acquired = tryAcquire();
            (acquired ? waitAcquired : waitRejected).record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
            return acquired;
        }

        private boolean tryAcquire() {
            if (permits.tryAcquire()) return true;
            if (waiting.incrementAndGet() > limit.maxWaiting()) {
                waiting.decrementAndGet();
                rejected.increment();
                return false;
            }
            try {
                if (permits.tryAcquire(limit.maxWait().toNanos(), TimeUnit.NANOSECONDS)) return true;
                rejected.increment();
                return false;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                rejected.increment();
                return false;
            } finally {
                waiting.decrementAndGet();
            }
        }

        void release() {
            permits.release();
        }
    }
}
