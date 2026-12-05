package com.healthcare.kallo.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.healthcare.kallo.event.game.PointsChangedEvent;
import com.healthcare.kallo.event.game.PointsIncreasedEvent;
import com.healthcare.kallo.model.game.enums.LeaderboardMetric;
import com.healthcare.kallo.model.game.enums.PointSource;
import com.healthcare.kallo.repository.game.PointTransactionRepository;
import com.healthcare.kallo.service.game.impl.PointServiceImpl;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class PointServiceImplTest {
  @Test
  void awardPublishesPointsChangedAndClampedPointsIncreasedEvent() {
    UUID userId = UUID.randomUUID();
    UUID badgeId = UUID.randomUUID();
    PointTransactionRepository transactions = mock(PointTransactionRepository.class);
    LeaderboardChangeNotifier leaderboard = mock(LeaderboardChangeNotifier.class);
    ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    when(transactions.insertIfAbsent(userId, 20, PointSource.BADGE.name(), badgeId)).thenReturn(1);
    // Suppose user previously had -5 points and now has +15 (clamped transition 0 -> 15).
    when(transactions.sumAllByUser(userId)).thenReturn(15L);

    boolean awarded = new PointServiceImpl(transactions, leaderboard, events)
        .award(userId, PointSource.BADGE, badgeId, 20);

    assertThat(awarded).isTrue();
    verify(events).publishEvent(new PointsChangedEvent(userId));
    verify(events).publishEvent(new PointsIncreasedEvent(userId, 0L, 15L));
    verify(leaderboard).changed(userId, LeaderboardMetric.POINTS);
  }

  @Test
  void awardStayingNonPositiveDoesNotPublishPointsIncreasedEvent() {
    UUID userId = UUID.randomUUID();
    UUID badgeId = UUID.randomUUID();
    PointTransactionRepository transactions = mock(PointTransactionRepository.class);
    LeaderboardChangeNotifier leaderboard = mock(LeaderboardChangeNotifier.class);
    ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    when(transactions.insertIfAbsent(userId, 10, PointSource.BADGE.name(), badgeId)).thenReturn(1);
    when(transactions.sumAllByUser(userId)).thenReturn(-5L);

    new PointServiceImpl(transactions, leaderboard, events)
        .award(userId, PointSource.BADGE, badgeId, 10);

    verify(events).publishEvent(new PointsChangedEvent(userId));
    verify(events, never()).publishEvent(any(PointsIncreasedEvent.class));
  }

  @Test
  void adjustPositivePublishesPointsIncreasedWithoutPointsChangedAndNegativeSkipsIncrease() {
    UUID userId = UUID.randomUUID();
    UUID adjustmentId = UUID.randomUUID();
    PointTransactionRepository transactions = mock(PointTransactionRepository.class);
    LeaderboardChangeNotifier leaderboard = mock(LeaderboardChangeNotifier.class);
    ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    PointServiceImpl service = new PointServiceImpl(transactions, leaderboard, events);

    when(transactions.insertIfAbsent(userId, 25, PointSource.ADMIN_ADJUSTMENT.name(), adjustmentId))
        .thenReturn(1);
    when(transactions.sumAllByUser(userId)).thenReturn(55L);

    assertThat(service.adjust(userId, adjustmentId, 25)).isTrue();
    verify(events, never()).publishEvent(any(PointsChangedEvent.class));
    verify(events).publishEvent(new PointsIncreasedEvent(userId, 30L, 55L));
    verify(leaderboard).changed(userId, LeaderboardMetric.POINTS);

    UUID negativeId = UUID.randomUUID();
    ApplicationEventPublisher negativeEvents = mock(ApplicationEventPublisher.class);
    PointServiceImpl negativeService = new PointServiceImpl(transactions, leaderboard, negativeEvents);
    when(transactions.insertIfAbsent(userId, -10, PointSource.ADMIN_ADJUSTMENT.name(), negativeId))
        .thenReturn(1);

    assertThat(negativeService.adjust(userId, negativeId, -10)).isTrue();
    verify(negativeEvents, never()).publishEvent(any(Object.class));
  }

  @Test
  void duplicateInsertPublishesNoEventsAndDoesNotNotifyLeaderboard() {
    UUID userId = UUID.randomUUID();
    UUID sourceId = UUID.randomUUID();
    PointTransactionRepository transactions = mock(PointTransactionRepository.class);
    LeaderboardChangeNotifier leaderboard = mock(LeaderboardChangeNotifier.class);
    ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    when(transactions.insertIfAbsent(userId, 10, PointSource.BADGE.name(), sourceId)).thenReturn(0);

    boolean awarded = new PointServiceImpl(transactions, leaderboard, events)
        .award(userId, PointSource.BADGE, sourceId, 10);

    assertThat(awarded).isFalse();
    verify(events, never()).publishEvent(any(Object.class));
    verify(leaderboard, never()).changed(any(), any());
  }
}
