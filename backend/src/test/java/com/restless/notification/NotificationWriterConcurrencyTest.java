package com.restless.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.restless.notification.application.NotificationQueryService;
import com.restless.notification.application.NotificationRequest;
import com.restless.notification.application.NotificationWriter;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class NotificationWriterConcurrencyTest extends NotificationTestSupport {
    @Autowired NotificationWriter writer;
    @Autowired NotificationQueryService queries;

    @Test
    void 추월_알림을_묶고_오래된_사건은_무시하며_읽은_뒤에는_새_알림을_만든다() {
        Long owner = user();
        Instant firstAt = Instant.parse("2026-11-30T00:00:00Z");
        writer.save(outbid(owner, 100L, firstAt, "first"));
        writer.save(outbid(owner, 102L, firstAt.plusSeconds(1), "newer"));
        writer.save(outbid(owner, 101L, firstAt.plusSeconds(0), "stale"));
        assertThat(notificationCount(owner)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT event_key FROM notifications WHERE user_id=?", String.class, owner))
                .isEqualTo("OUTBID:102");
        Long notificationId = jdbc.queryForObject("SELECT notification_id FROM notifications WHERE user_id=?", Long.class, owner);
        queries.read(owner, notificationId);
        writer.save(outbid(owner, 103L, firstAt.plusSeconds(2), "after-read"));
        assertThat(notificationCount(owner)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE user_id=? AND read_at IS NULL AND collapse_key IS NOT NULL",
                Integer.class, owner)).isEqualTo(1);
    }

    @RepeatedTest(20)
    void 같은_경매_추월을_동시에_저장해도_교착과_중복이_없고_입찰_ID가_큰_사건이_남는다() throws Exception {
        Long owner = user();
        Instant at = Instant.now();
        var pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            var older = pool.submit(() -> { start.await(); writer.save(outbid(owner, 1L, at, "older")); return null; });
            var newer = pool.submit(() -> { start.await(); writer.save(outbid(owner, 2L, at, "newer")); return null; });
            start.countDown();
            older.get(5, TimeUnit.SECONDS);
            newer.get(5, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(notificationCount(owner)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT event_key FROM notifications WHERE user_id=?", String.class, owner))
                .isEqualTo("OUTBID:2");
    }

    @RepeatedTest(20)
    void 읽음_처리와_추월_갱신이_경합해도_최신_추월이_사라지지_않는다() throws Exception {
        Long owner = user();
        Instant at = Instant.now();
        writer.save(outbid(owner, 10L, at, "initial"));
        Long rowId = jdbc.queryForObject("SELECT notification_id FROM notifications WHERE user_id=?", Long.class, owner);
        var pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            var reading = pool.submit(() -> { start.await(); queries.read(owner, rowId); return null; });
            var outbidding = pool.submit(() -> { start.await(); writer.save(outbid(owner, 11L, at.plusMillis(1), "latest")); return null; });
            start.countDown();
            reading.get(5, TimeUnit.SECONDS);
            outbidding.get(5, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        List<String> keys = jdbc.query("SELECT event_key FROM notifications WHERE user_id=?", (rs, n) -> rs.getString(1), owner);
        assertThat(keys).contains("OUTBID:11");
    }

    private NotificationRequest outbid(Long owner, Long bidId, Instant at, String body) {
        return new NotificationRequest(owner, "AUCTION_OUTBID", "더 높은 입찰이 나왔어요", body,
                "AUCTION", 15L, "OUTBID:" + bidId, "OUTBID:15", at);
    }
}
