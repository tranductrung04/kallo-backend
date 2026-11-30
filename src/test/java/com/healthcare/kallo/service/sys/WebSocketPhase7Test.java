package com.healthcare.kallo.service.sys;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
class WebSocketPhase7Test {
  @Test
  void registryRejectsFourthSessionWithStrictRegistration() {
    var registry = new WebSocketSessionRegistry();
    UUID userId = UUID.randomUUID();
    for (int i = 0; i < 3; i++) {
      assertThat(registry.register(userId, "session-" + i, 3)).isTrue();
    }
    assertThat(registry.register(userId, "session-3", 3)).isFalse();
  }

  @Test
  void registryEvictsOldestSessionForNewConnection() {
    var registry = new WebSocketSessionRegistry();
    UUID userId = UUID.randomUUID();
    for (int i = 0; i < 3; i++) registry.register(userId, "session-" + i, 3);

    assertThat(registry.registerWithEviction(userId, "session-3", Instant.MAX, 3)).isTrue();
    assertThat(registry.register(userId, "session-0-replacement", 3)).isFalse();
  }



  @Test
  void disconnectFreesSessionSlotWithoutPrincipal() {
    var registry = new WebSocketSessionRegistry();
    UUID userId = UUID.randomUUID();
    for (int i = 0; i < 5; i++) registry.register(userId, "session-" + i, 5);

    registry.unregister("session-0");

    assertThat(registry.register(userId, "session-5", 5)).isTrue();
  }

  @Test
  void expiredSessionIsRemoved() {
    var registry = new WebSocketSessionRegistry();
    UUID userId = UUID.randomUUID();
    registry.register(userId, "session-0", Instant.parse("2026-01-01T00:00:00Z"), 1);

    registry.expireSessions(Instant.parse("2026-01-01T00:00:01Z"));

    assertThat(registry.register(userId, "session-1", 1)).isTrue();
  }

  @Test
  void closeAllClosesUserSocketsAndRemovesSessionsWithoutAffectingOthers() throws Exception {
    var registry = new WebSocketSessionRegistry();
    UUID targetUser = UUID.randomUUID();
    UUID otherUser = UUID.randomUUID();
    org.springframework.web.socket.WebSocketSession socket1 =
        org.mockito.Mockito.mock(org.springframework.web.socket.WebSocketSession.class);
    org.springframework.web.socket.WebSocketSession socket2 =
        org.mockito.Mockito.mock(org.springframework.web.socket.WebSocketSession.class);
    org.mockito.Mockito.when(socket1.isOpen()).thenReturn(true);
    org.mockito.Mockito.when(socket2.isOpen()).thenReturn(true);

    registry.register(targetUser, "t-1", 1);
    registry.attach("t-1", socket1);
    registry.register(otherUser, "o-1", 1);
    registry.attach("o-1", socket2);

    registry.closeAll(targetUser);

    org.mockito.Mockito.verify(socket1)
        .close(org.springframework.web.socket.CloseStatus.POLICY_VIOLATION);
    org.mockito.Mockito.verify(socket2, org.mockito.Mockito.never()).close(org.mockito.Mockito.any());
    assertThat(registry.register(targetUser, "t-2", 1)).isTrue();
    assertThat(registry.register(otherUser, "o-2", 1)).isFalse();
  }

  @Test
  void closeByFamilyClosesOnlyMatchingFamilySessions() throws Exception {
    var registry = new WebSocketSessionRegistry();
    UUID userId = UUID.randomUUID();
    UUID familyA = UUID.randomUUID();
    UUID familyB = UUID.randomUUID();
    var socketA = org.mockito.Mockito.mock(org.springframework.web.socket.WebSocketSession.class);
    var socketB = org.mockito.Mockito.mock(org.springframework.web.socket.WebSocketSession.class);
    org.mockito.Mockito.when(socketA.isOpen()).thenReturn(true);
    org.mockito.Mockito.when(socketB.isOpen()).thenReturn(true);

    registry.registerWithEviction(userId, "s-a", familyA, Instant.MAX, 5);
    registry.attach("s-a", socketA);
    registry.registerWithEviction(userId, "s-b", familyB, Instant.MAX, 5);
    registry.attach("s-b", socketB);

    registry.closeByFamily(userId, familyA);

    org.mockito.Mockito.verify(socketA)
        .close(org.springframework.web.socket.CloseStatus.POLICY_VIOLATION);
    org.mockito.Mockito.verify(socketB, org.mockito.Mockito.never()).close(org.mockito.Mockito.any());
  }
}
