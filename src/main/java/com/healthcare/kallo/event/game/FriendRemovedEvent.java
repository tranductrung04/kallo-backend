package com.healthcare.kallo.event.game;

import java.util.UUID;

public record FriendRemovedEvent(UUID recipientId, UUID removedByUserId) {}
