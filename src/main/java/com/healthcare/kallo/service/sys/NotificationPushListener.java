package com.healthcare.kallo.service.sys;

import com.healthcare.kallo.event.sys.NotificationCreatedEvent;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.sys.NotificationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.event.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component
public class NotificationPushListener {
  private final PushDispatcher pushes;
  private final NotificationRepository notifications;
  private final UserRepository users;
  private static final Logger log = LoggerFactory.getLogger(NotificationPushListener.class);

  public NotificationPushListener(PushDispatcher pushes, NotificationRepository notifications) {
    this(pushes, notifications, null);
  }

  @Autowired
  public NotificationPushListener(
      PushDispatcher pushes, NotificationRepository notifications, UserRepository users) {
    this.pushes = pushes;
    this.notifications = notifications;
    this.users = users;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void onNotificationCreated(NotificationCreatedEvent event) {
    try {
      if (users != null && !users.existsByIdAndStatus(event.userId(), UserStatus.ACTIVE)) {
        return;
      }
      pushes.dispatch(
          event.userId(),
          new PushMessage(
              event.type().name(),
              event.notificationId().toString(),
              event.pushTitle(),
              event.pushBody()));
    } catch (RuntimeException e) {
      log.error("Failed to dispatch notification {}", event.notificationId(), e);
    }
  }
}
