package com.healthcare.kallo.event.game;

import java.util.UUID;

public record FriendRequestDeclinedEvent(UUID recipientId, UUID requestId, UUID declinedByUserId) {}
