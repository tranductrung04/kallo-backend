package com.healthcare.kallo.event.game;

import java.util.UUID;

public record FriendRequestCancelledEvent(UUID recipientId, UUID requestId, UUID cancelledByUserId) {}
