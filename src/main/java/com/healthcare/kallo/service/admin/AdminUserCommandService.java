package com.healthcare.kallo.service.admin;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.dto.request.admin.UpdateUserRoleRequest;
import com.healthcare.kallo.dto.request.admin.UpdateUserStatusRequest;
import com.healthcare.kallo.dto.response.admin.AdminUserDetail;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.repository.auth.RefreshTokenRepository;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.sys.DeviceTokenRepository;
import com.healthcare.kallo.service.auth.EmailVerificationService;
import com.healthcare.kallo.service.auth.PasswordResetService;
import com.healthcare.kallo.service.auth.TokenRevocationStore;
import com.healthcare.kallo.service.sys.WebSocketSessionRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class AdminUserCommandService {
  private static final Logger log = LoggerFactory.getLogger(AdminUserCommandService.class);
  private static final String TARGET_TYPE_USER = "USER";

  private final UserRepository users;
  private final RefreshTokenRepository refreshTokens;
  private final DeviceTokenRepository deviceTokens;
  private final AdminAuditService auditService;
  private final AdminUserQueryService queryService;
  private final TokenRevocationStore tokenRevocationStore;
  private final WebSocketSessionRegistry webSocketSessions;
  private final EmailVerificationService emailVerification;
  private final PasswordResetService passwordReset;
  private final Clock clock;

  public AdminUserCommandService(
      UserRepository users,
      RefreshTokenRepository refreshTokens,
      DeviceTokenRepository deviceTokens,
      AdminAuditService auditService,
      AdminUserQueryService queryService,
      TokenRevocationStore tokenRevocationStore,
      WebSocketSessionRegistry webSocketSessions,
      EmailVerificationService emailVerification,
      PasswordResetService passwordReset,
      Clock clock) {
    this.users = users;
    this.refreshTokens = refreshTokens;
    this.deviceTokens = deviceTokens;
    this.auditService = auditService;
    this.queryService = queryService;
    this.tokenRevocationStore = tokenRevocationStore;
    this.webSocketSessions = webSocketSessions;
    this.emailVerification = emailVerification;
    this.passwordReset = passwordReset;
    this.clock = clock;
  }

  @Transactional
  public AdminUserDetail updateStatus(
      UUID actorId, UUID targetUserId, UpdateUserStatusRequest request, String ipAddress) {
    String reason = normalizeReason(request.reason());
    User snapshot =
        users
            .findById(targetUserId)
            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    if (snapshot.getId().equals(actorId)) {
      throw new BusinessException(ErrorCode.CANNOT_MODIFY_SELF);
    }

    List<UUID> activeAdmins = List.of();
    if (request.status() == UserStatus.DISABLED && snapshot.getRole() == Role.ADMIN) {
      activeAdmins = users.findActiveAdminIdsForUpdate();
    }

    User target =
        users
            .findByIdForUpdate(targetUserId)
            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    if (target.getStatus() == request.status()) {
      return queryService.toDetail(target);
    }

    Instant now = Instant.now(clock);
    switch (request.status()) {
      case DISABLED -> {
        if (target.getRole() == Role.ADMIN && activeAdmins.isEmpty()) {
          activeAdmins = users.findActiveAdminIdsForUpdate();
        }
        ensureNotLastActiveAdmin(actorId, target, activeAdmins);
        long revokedSessions = refreshTokens.countActiveSessions(targetUserId, now);
        target.setStatus(UserStatus.DISABLED);
        target.setTokensValidAfter(now);
        users.save(target);
        refreshTokens.revokeByUser(targetUserId, now);
        int deletedDevices = deviceTokens.deleteAllByUserId(targetUserId);
        auditService.record(
            actorId,
            AdminAction.USER_DISABLED,
            TARGET_TYPE_USER,
            targetUserId,
            reason,
            Map.of("revokedSessions", revokedSessions, "deletedDevices", deletedDevices),
            ipAddress);
        afterCommit(
            () -> {
              tokenRevocationStore.revokeBefore(targetUserId, now);
              webSocketSessions.closeAll(targetUserId);
            });
      }
      case ACTIVE -> {
        target.setStatus(UserStatus.ACTIVE);
        users.save(target);
        auditService.record(
            actorId,
            AdminAction.USER_ENABLED,
            TARGET_TYPE_USER,
            targetUserId,
            reason,
            Map.of(),
            ipAddress);
      }
    }
    return queryService.toDetail(target);
  }

  @Transactional
  public void revokeSession(UUID actorId, UUID targetUserId, UUID familyId, String ipAddress) {
    if (!users.existsById(targetUserId)) {
      throw new BusinessException(ErrorCode.USER_NOT_FOUND);
    }
    if (targetUserId.equals(actorId)) {
      throw new BusinessException(ErrorCode.CANNOT_MODIFY_SELF);
    }
    Instant now = Instant.now(clock);
    int updated = refreshTokens.revokeActiveByUserAndFamily(targetUserId, familyId, now);
    if (updated == 0) {
      throw new BusinessException(ErrorCode.SESSION_NOT_FOUND);
    }
    auditService.record(
        actorId,
        AdminAction.SESSION_REVOKED,
        TARGET_TYPE_USER,
        targetUserId,
        null,
        Map.of("familyId", familyId.toString()),
        ipAddress);
    afterCommit(
        () -> {
          tokenRevocationStore.revokeSession(familyId);
          webSocketSessions.closeByFamily(targetUserId, familyId);
        });
  }

  @Transactional
  public void revokeAllSessions(UUID actorId, UUID targetUserId, String ipAddress) {
    if (!users.existsById(targetUserId)) {
      throw new BusinessException(ErrorCode.USER_NOT_FOUND);
    }
    if (targetUserId.equals(actorId)) {
      throw new BusinessException(ErrorCode.CANNOT_MODIFY_SELF);
    }
    Instant now = Instant.now(clock);
    long revokedSessions = refreshTokens.countActiveSessions(targetUserId, now);
    users.updateTokensValidAfter(targetUserId, now);
    refreshTokens.revokeByUser(targetUserId, now);
    auditService.record(
        actorId,
        AdminAction.ALL_SESSIONS_REVOKED,
        TARGET_TYPE_USER,
        targetUserId,
        null,
        Map.of("revokedSessions", revokedSessions),
        ipAddress);
    afterCommit(
        () -> {
          tokenRevocationStore.revokeBefore(targetUserId, now);
          webSocketSessions.closeAll(targetUserId);
        });
  }

  @Transactional
  public void sendVerificationEmail(UUID actorId, UUID targetUserId, String ipAddress) {
    User target =
        users
            .findById(targetUserId)
            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    if (target.getStatus() == UserStatus.DISABLED) {
      throw new BusinessException(ErrorCode.TARGET_ACCOUNT_DISABLED);
    }
    emailVerification.resend(targetUserId);
    auditService.record(
        actorId,
        AdminAction.VERIFICATION_EMAIL_SENT,
        TARGET_TYPE_USER,
        targetUserId,
        null,
        Map.of(),
        ipAddress);
  }

  @Transactional
  public void sendPasswordReset(UUID actorId, UUID targetUserId, String ipAddress) {
    User target =
        users
            .findById(targetUserId)
            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    if (target.getStatus() == UserStatus.DISABLED) {
      throw new BusinessException(ErrorCode.TARGET_ACCOUNT_DISABLED);
    }
    if (target.getPasswordHash() == null) {
      throw new BusinessException(ErrorCode.PASSWORD_NOT_SET);
    }
    passwordReset.requestResetByAdmin(target);
    auditService.record(
        actorId,
        AdminAction.PASSWORD_RESET_SENT,
        TARGET_TYPE_USER,
        targetUserId,
        null,
        Map.of(),
        ipAddress);
  }

  @Transactional
  public AdminUserDetail updateRole(
      UUID actorId, UUID targetUserId, UpdateUserRoleRequest request, String ipAddress) {
    String reason = normalizeReason(request.reason());
    User snapshot =
        users
            .findById(targetUserId)
            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    if (snapshot.getId().equals(actorId)) {
      throw new BusinessException(ErrorCode.CANNOT_MODIFY_SELF);
    }

    List<UUID> activeAdmins = List.of();
    if (snapshot.getRole() == Role.ADMIN && request.role() != Role.ADMIN) {
      activeAdmins = users.findActiveAdminIdsForUpdate();
    }

    User target =
        users
            .findByIdForUpdate(targetUserId)
            .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    if (target.getRole() == request.role()) {
      return queryService.toDetail(target);
    }
    if (request.role() == Role.ADMIN) {
      if (!target.isEmailVerified()) {
        throw new BusinessException(ErrorCode.TARGET_EMAIL_NOT_VERIFIED);
      }
      if (target.getStatus() == UserStatus.DISABLED) {
        throw new BusinessException(ErrorCode.TARGET_ACCOUNT_DISABLED);
      }
    } else {
      if (target.getRole() == Role.ADMIN && activeAdmins.isEmpty()) {
        activeAdmins = users.findActiveAdminIdsForUpdate();
      }
      ensureNotLastActiveAdmin(actorId, target, activeAdmins);
    }

    Role previousRole = target.getRole();
    Instant now = Instant.now(clock);
    target.setRole(request.role());
    target.setTokensValidAfter(now);
    users.save(target);
    refreshTokens.revokeByUser(targetUserId, now);
    auditService.record(
        actorId,
        AdminAction.ROLE_CHANGED,
        TARGET_TYPE_USER,
        targetUserId,
        reason,
        Map.of("from", previousRole.name(), "to", request.role().name()),
        ipAddress);
    afterCommit(() -> tokenRevocationStore.revokeBefore(targetUserId, now));
    return queryService.toDetail(target);
  }

  private void ensureNotLastActiveAdmin(UUID actorId, User target, List<UUID> activeAdmins) {
    if (target.getRole() == Role.ADMIN
        && target.isEmailVerified()
        && target.getStatus() == UserStatus.ACTIVE) {
      if (!activeAdmins.contains(actorId)) {
        throw new BusinessException(ErrorCode.FORBIDDEN);
      }
      if (activeAdmins.stream().noneMatch(id -> !id.equals(target.getId()))) {
        throw new BusinessException(ErrorCode.LAST_ADMIN);
      }
    }
  }

  private static String normalizeReason(String reason) {
    if (reason == null) {
      throw new BusinessException(ErrorCode.VALIDATION_ERROR, Map.of("reason", "must not be blank"));
    }
    String trimmed = reason.trim();
    if (trimmed.length() < 5 || trimmed.length() > 500) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, Map.of("reason", "size must be between 5 and 500"));
    }
    return trimmed;
  }

  private void afterCommit(Runnable action) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      runSafely(action);
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            runSafely(action);
          }
        });
  }

  private void runSafely(Runnable action) {
    try {
      action.run();
    } catch (RuntimeException e) {
      log.error("Post-commit admin revocation action failed; DB state remains authoritative", e);
    }
  }
}
