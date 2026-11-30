package com.restless.notification.application;

import java.sql.Timestamp;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NotificationWriter {
    private final JdbcTemplate jdbc;
    private final NotificationMetrics metrics;
    private final NotificationUserLock userLock;

    @Transactional
    public void save(NotificationRequest n) {
        userLock.acquire(n.userId());
        int changed = n.collapseKey() == null ? insertOnce(n) : upsertOutbid(n);
        if (changed > 0) metrics.saved(n.type());
    }

    private int insertOnce(NotificationRequest n) {
        return jdbc.update("""
                INSERT INTO notifications
                    (user_id, type, title, body, target_type, target_id, event_key, collapse_key,
                     occurred_at, read_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, NULL, ?, NULL, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                ON DUPLICATE KEY UPDATE notification_id = notification_id
                """, n.userId(), n.type(), n.title(), n.body(), n.targetType(), n.targetId(), n.eventKey(),
                Timestamp.from(n.occurredAt()));
    }

    private int upsertOutbid(NotificationRequest n) {
        Instant occurredAt = n.occurredAt();
        return jdbc.update("""
                INSERT INTO notifications
                    (user_id, type, title, body, target_type, target_id, event_key, collapse_key,
                     occurred_at, read_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                ON DUPLICATE KEY UPDATE
                    title = IF(read_at IS NULL AND event_key <> VALUES(event_key) AND
                        (VALUES(occurred_at) > occurred_at OR
                         (VALUES(occurred_at) = occurred_at AND
                          CAST(SUBSTRING_INDEX(VALUES(event_key), ':', -1) AS UNSIGNED) >
                          CAST(SUBSTRING_INDEX(event_key, ':', -1) AS UNSIGNED))), VALUES(title), title),
                    body = IF(read_at IS NULL AND event_key <> VALUES(event_key) AND
                        (VALUES(occurred_at) > occurred_at OR
                         (VALUES(occurred_at) = occurred_at AND
                          CAST(SUBSTRING_INDEX(VALUES(event_key), ':', -1) AS UNSIGNED) >
                          CAST(SUBSTRING_INDEX(event_key, ':', -1) AS UNSIGNED))), VALUES(body), body),
                    target_type = IF(read_at IS NULL AND event_key <> VALUES(event_key) AND
                        (VALUES(occurred_at) > occurred_at OR
                         (VALUES(occurred_at) = occurred_at AND
                          CAST(SUBSTRING_INDEX(VALUES(event_key), ':', -1) AS UNSIGNED) >
                          CAST(SUBSTRING_INDEX(event_key, ':', -1) AS UNSIGNED))), VALUES(target_type), target_type),
                    target_id = IF(read_at IS NULL AND event_key <> VALUES(event_key) AND
                        (VALUES(occurred_at) > occurred_at OR
                         (VALUES(occurred_at) = occurred_at AND
                          CAST(SUBSTRING_INDEX(VALUES(event_key), ':', -1) AS UNSIGNED) >
                          CAST(SUBSTRING_INDEX(event_key, ':', -1) AS UNSIGNED))), VALUES(target_id), target_id),
                    updated_at = IF(read_at IS NULL AND event_key <> VALUES(event_key) AND
                        (VALUES(occurred_at) > occurred_at OR
                         (VALUES(occurred_at) = occurred_at AND
                          CAST(SUBSTRING_INDEX(VALUES(event_key), ':', -1) AS UNSIGNED) >
                          CAST(SUBSTRING_INDEX(event_key, ':', -1) AS UNSIGNED))), VALUES(updated_at), updated_at),
                    occurred_at = IF(read_at IS NULL AND event_key <> VALUES(event_key) AND
                        (VALUES(occurred_at) > occurred_at OR
                         (VALUES(occurred_at) = occurred_at AND
                          CAST(SUBSTRING_INDEX(VALUES(event_key), ':', -1) AS UNSIGNED) >
                          CAST(SUBSTRING_INDEX(event_key, ':', -1) AS UNSIGNED))), VALUES(occurred_at), occurred_at),
                    event_key = IF(read_at IS NULL AND event_key <> VALUES(event_key) AND
                        (VALUES(occurred_at) > occurred_at OR
                         (VALUES(occurred_at) = occurred_at AND
                          CAST(SUBSTRING_INDEX(VALUES(event_key), ':', -1) AS UNSIGNED) >
                          CAST(SUBSTRING_INDEX(event_key, ':', -1) AS UNSIGNED))), VALUES(event_key), event_key)
                """, n.userId(), n.type(), n.title(), n.body(), n.targetType(), n.targetId(), n.eventKey(),
                n.collapseKey(), Timestamp.from(occurredAt));
    }
}
