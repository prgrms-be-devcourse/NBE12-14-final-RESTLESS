package com.restless.notification.application;

import java.sql.Timestamp;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NotificationCleanupService {
    static final int BATCH_SIZE = 1_000;
    private final JdbcTemplate jdbc;

    @Transactional
    public int deleteExpiredBatch(Instant cutoff) {
        return jdbc.update("""
                DELETE FROM notifications
                 WHERE notification_id IN (
                    SELECT notification_id FROM (
                        SELECT notification_id FROM notifications
                         WHERE created_at < ? ORDER BY notification_id LIMIT 1000
                    ) AS expired_notifications
                 )
                """, Timestamp.from(cutoff));
    }
}
