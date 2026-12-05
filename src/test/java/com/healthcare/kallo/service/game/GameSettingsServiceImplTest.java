package com.healthcare.kallo.service.game;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.healthcare.kallo.dto.request.game.UpdateGameSettingsRequest;
import com.healthcare.kallo.event.game.LeaderboardSharingChangedEvent;
import com.healthcare.kallo.model.game.UserGameSettings;
import com.healthcare.kallo.model.game.enums.LeaderboardMetric;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.game.UserGameSettingsRepository;
import com.healthcare.kallo.service.game.impl.GameSettingsServiceImpl;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class GameSettingsServiceImplTest {
  @Test
  void updatePublishesSharingChangedOnlyForModifiedMetrics() {
    UUID userId = UUID.randomUUID();
    UserGameSettings existing = new UserGameSettings();
    existing.setUserId(userId);
    existing.setDiscoverable(true);
    existing.setShareStreak(true);
    existing.setSharePoints(true);
    existing.setShareSteps(false);

    UserGameSettingsRepository settings = mock(UserGameSettingsRepository.class);
    UserRepository users = mock(UserRepository.class);
    ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    when(settings.findById(userId)).thenReturn(Optional.of(existing));
    GameSettingsServiceImpl service = new GameSettingsServiceImpl(settings, users, events);

    service.update(userId, new UpdateGameSettingsRequest(false, true, false, true));

    verify(events, never()).publishEvent(
        new LeaderboardSharingChangedEvent(userId, LeaderboardMetric.STREAK, true));
    verify(events).publishEvent(
        new LeaderboardSharingChangedEvent(userId, LeaderboardMetric.POINTS, false));
    verify(events).publishEvent(
        new LeaderboardSharingChangedEvent(userId, LeaderboardMetric.STEPS, true));
    verify(events, times(2)).publishEvent(any(Object.class));
  }

  @Test
  void updateDiscoverableOnlyPublishesNoSharingEvents() {
    UUID userId = UUID.randomUUID();
    UserGameSettings existing = new UserGameSettings();
    existing.setUserId(userId);
    existing.setDiscoverable(true);
    existing.setShareStreak(true);
    existing.setSharePoints(true);
    existing.setShareSteps(true);

    UserGameSettingsRepository settings = mock(UserGameSettingsRepository.class);
    UserRepository users = mock(UserRepository.class);
    ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    when(settings.findById(userId)).thenReturn(Optional.of(existing));
    GameSettingsServiceImpl service = new GameSettingsServiceImpl(settings, users, events);

    service.update(userId, new UpdateGameSettingsRequest(false, true, true, true));

    verify(events, never()).publishEvent(any(Object.class));
  }
}
