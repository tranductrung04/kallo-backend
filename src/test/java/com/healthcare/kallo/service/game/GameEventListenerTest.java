package com.healthcare.kallo.service.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import com.healthcare.kallo.event.game.DailyProgressChangedEvent;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class GameEventListenerTest {
  @Test
  void recomputesStreakForChangedDate() {
    StreakService service = Mockito.mock(StreakService.class);
    BadgeService badges = Mockito.mock(BadgeService.class);
    LeaderboardChangeNotifier leaderboard = Mockito.mock(LeaderboardChangeNotifier.class);
    GameEventListener listener = new GameEventListener(service, badges, leaderboard);
    UUID userId = UUID.randomUUID();
    LocalDate date = LocalDate.of(2026, 11, 13);

    listener.onDailyProgressChanged(new DailyProgressChangedEvent(userId, date));

    verify(service).recompute(userId);
    verify(badges).evaluate(org.mockito.ArgumentMatchers.eq(userId), org.mockito.ArgumentMatchers.anyCollection());
    verify(leaderboard).stepsChanged(userId, date);
  }

  @Test
  void usesAfterCommitAndGameExecutor() throws Exception {
    var method = GameEventListener.class.getMethod(
        "onDailyProgressChanged", DailyProgressChangedEvent.class);

    var async = method.getAnnotation(org.springframework.scheduling.annotation.Async.class);
    var transactional = method.getAnnotation(
        org.springframework.transaction.event.TransactionalEventListener.class);

    assertThat(async.value()).isEqualTo("gameTaskExecutor");
    assertThat(transactional.phase()).isEqualTo(
        org.springframework.transaction.event.TransactionPhase.AFTER_COMMIT);
    assertThat(transactional.fallbackExecution()).isFalse();
  }
}
