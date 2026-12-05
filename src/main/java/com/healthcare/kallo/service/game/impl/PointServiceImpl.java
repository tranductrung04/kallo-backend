package com.healthcare.kallo.service.game.impl;

import com.healthcare.kallo.event.game.PointsChangedEvent;
import com.healthcare.kallo.event.game.PointsIncreasedEvent;
import com.healthcare.kallo.model.game.enums.LeaderboardMetric;
import com.healthcare.kallo.model.game.enums.PointSource;
import com.healthcare.kallo.repository.game.PointTransactionRepository;
import com.healthcare.kallo.service.game.LeaderboardChangeNotifier;
import com.healthcare.kallo.service.game.PointService;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PointServiceImpl implements PointService {
  private final PointTransactionRepository transactions;
  private final LeaderboardChangeNotifier leaderboard;
  private final ApplicationEventPublisher events;

  public PointServiceImpl(
      PointTransactionRepository transactions,
      LeaderboardChangeNotifier leaderboard,
      ApplicationEventPublisher events) {
    this.transactions = transactions;
    this.leaderboard = leaderboard;
    this.events = events;
  }

  @Override
  @Transactional
  public boolean award(UUID userId, PointSource source, UUID sourceId, int points) {
    if (points <= 0) return false;
    boolean inserted = transactions.insertIfAbsent(userId, points, source.name(), sourceId) == 1;
    if (inserted) {
      events.publishEvent(new PointsChangedEvent(userId));
      publishPointsIncrease(userId, points);
      afterCommit(() -> leaderboard.changed(userId, LeaderboardMetric.POINTS));
    }
    return inserted;
  }

  @Override
  @Transactional
  public boolean adjust(UUID userId, UUID adjustmentId, int delta) {
    if (delta == 0) return false;
    boolean inserted =
        transactions.insertIfAbsent(
                userId, delta, PointSource.ADMIN_ADJUSTMENT.name(), adjustmentId)
            == 1;
    if (inserted) {
      if (delta > 0) {
        publishPointsIncrease(userId, delta);
      }
      afterCommit(() -> leaderboard.changed(userId, LeaderboardMetric.POINTS));
    }
    return inserted;
  }

  private void publishPointsIncrease(UUID userId, int delta) {
    long after = transactions.sumAllByUser(userId);
    long previousPoints = Math.max(0L, after - delta);
    long newPoints = Math.max(0L, after);
    if (newPoints > previousPoints) {
      events.publishEvent(new PointsIncreasedEvent(userId, previousPoints, newPoints));
    }
  }

  private void afterCommit(Runnable action) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      action.run();
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
      @Override
      public void afterCommit() {
        action.run();
      }
    });
  }
}
