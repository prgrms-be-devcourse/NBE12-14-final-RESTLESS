package com.restless.drop.infrastructure;

import java.time.Instant;

public record DropNotificationRecipient(Long reservationId, Long userId, Long orderId, Instant updatedAt) { }
