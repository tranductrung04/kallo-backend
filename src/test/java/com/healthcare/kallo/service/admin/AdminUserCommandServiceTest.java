package com.healthcare.kallo.service.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.dto.request.admin.UpdateUserRoleRequest;
import com.healthcare.kallo.dto.request.admin.UpdateUserStatusRequest;
import com.healthcare.kallo.dto.response.admin.AdminUserDetail;
import com.healthcare.kallo.model.admin.enums.AdminAction;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.AuthProvider;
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
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AdminUserCommandServiceTest {
  @Mock UserRepository users;
  @Mock RefreshTokenRepository refreshTokens;
  @Mock DeviceTokenRepository deviceTokens;
  @Mock AdminAuditService auditService;
  @Mock AdminUserQueryService queryService;
  @Mock TokenRevocationStore tokenRevocationStore;
  @Mock WebSocketSessionRegistry webSocketSessions;
  @Mock EmailVerificationService emailVerification;
  @Mock PasswordResetService passwordReset;

  private final Instant now = Instant.parse("2026-11-29T12:00:00Z");
  private final UUID actorId = UUID.randomUUID();
  private AdminUserCommandService service;

  @BeforeEach
  void setUp() {
    service =
        new AdminUserCommandService(
            users,
            refreshTokens,
            deviceTokens,
            auditService,
            queryService,
            tokenRevocationStore,
            webSocketSessions,
            emailVerification,
            passwordReset,
            Clock.fixed(now, ZoneOffset.UTC));
  }

  @Test
  void updateStatusDisablesRegularUserWithoutLockingAdminRows() {
    UUID targetId = UUID.randomUUID();
    User target = user(targetId, Role.USER, UserStatus.ACTIVE, true, "hash");
    when(users.findById(targetId)).thenReturn(Optional.of(target));
    when(users.findByIdForUpdate(targetId)).thenReturn(Optional.of(target));
    when(refreshTokens.countActiveSessions(targetId, now)).thenReturn(2L);
    when(deviceTokens.deleteAllByUserId(targetId)).thenReturn(3);
    when(queryService.toDetail(target)).thenAnswer(inv -> detail(inv.getArgument(0)));

    AdminUserDetail result =
        service.updateStatus(
            actorId, targetId, new UpdateUserStatusRequest(UserStatus.DISABLED, "Spam activity"), "127.0.0.1");

    assertThat(result.status()).isEqualTo(UserStatus.DISABLED);
    assertThat(target.getTokensValidAfter()).isEqualTo(now);
    verify(users, never()).findActiveAdminIdsForUpdate();
    verify(users).save(target);
    verify(refreshTokens).revokeByUser(targetId, now);
    verify(deviceTokens).deleteAllByUserId(targetId);
    verify(tokenRevocationStore).revokeBefore(targetId, now);
    verify(webSocketSessions).closeAll(targetId);
    verify(auditService)
        .record(
            actorId,
            AdminAction.USER_DISABLED,
            "USER",
            targetId,
            "Spam activity",
            Map.of("revokedSessions", 2L, "deletedDevices", 3),
            "127.0.0.1");
  }

  @Test
  void updateStatusIsIdempotentAndRejectsSelfOrLastAdmin() {
    User self = user(actorId, Role.ADMIN, UserStatus.ACTIVE, true, "hash");
    when(users.findById(actorId)).thenReturn(Optional.of(self));

    assertThatThrownBy(
            () ->
                service.updateStatus(
                    actorId, actorId, new UpdateUserStatusRequest(UserStatus.DISABLED, "Self lock"), "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.CANNOT_MODIFY_SELF);

    UUID lastAdminId = UUID.randomUUID();
    User lastAdmin = user(lastAdminId, Role.ADMIN, UserStatus.ACTIVE, true, "hash");
    when(users.findById(lastAdminId)).thenReturn(Optional.of(lastAdmin));
    when(users.findByIdForUpdate(lastAdminId)).thenReturn(Optional.of(lastAdmin));
    when(users.findActiveAdminIdsForUpdate()).thenReturn(List.of(lastAdminId));

    assertThatThrownBy(
            () ->
                service.updateStatus(
                    actorId,
                    lastAdminId,
                    new UpdateUserStatusRequest(UserStatus.DISABLED, "Remove last"),
                    "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.FORBIDDEN);

    UUID targetId = UUID.randomUUID();
    User alreadyDisabled = user(targetId, Role.USER, UserStatus.DISABLED, true, "hash");
    when(users.findById(targetId)).thenReturn(Optional.of(alreadyDisabled));
    when(users.findByIdForUpdate(targetId)).thenReturn(Optional.of(alreadyDisabled));
    when(queryService.toDetail(alreadyDisabled)).thenReturn(detail(alreadyDisabled));

    service.updateStatus(
        actorId, targetId, new UpdateUserStatusRequest(UserStatus.DISABLED, "Repeat lock"), "127.0.0.1");
    verifyNoInteractions(auditService, tokenRevocationStore, webSocketSessions);
  }

  @Test
  void revokeSessionRevokesSessionTokenAndWebSocketAndWritesAudit() {
    UUID targetId = UUID.randomUUID();
    UUID familyId = UUID.randomUUID();
    when(users.existsById(targetId)).thenReturn(true);
    when(users.existsById(actorId)).thenReturn(true);

    assertThatThrownBy(() -> service.revokeSession(actorId, actorId, familyId, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.CANNOT_MODIFY_SELF);

    when(refreshTokens.revokeActiveByUserAndFamily(targetId, familyId, now)).thenReturn(0);
    assertThatThrownBy(() -> service.revokeSession(actorId, targetId, familyId, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.SESSION_NOT_FOUND);

    when(refreshTokens.revokeActiveByUserAndFamily(targetId, familyId, now)).thenReturn(1);
    service.revokeSession(actorId, targetId, familyId, "127.0.0.1");
    verify(tokenRevocationStore).revokeSession(familyId);
    verify(webSocketSessions).closeByFamily(targetId, familyId);
    verify(auditService)
        .record(
            actorId,
            AdminAction.SESSION_REVOKED,
            "USER",
            targetId,
            null,
            Map.of("familyId", familyId.toString()),
            "127.0.0.1");
  }

  @Test
  void sendVerificationAndPasswordResetValidateStateAndDelegate() {
    UUID missingId = UUID.randomUUID();
    when(users.findById(missingId)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.sendVerificationEmail(actorId, missingId, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.USER_NOT_FOUND);

    UUID disabledId = UUID.randomUUID();
    User disabled = user(disabledId, Role.USER, UserStatus.DISABLED, false, "hash");
    when(users.findById(disabledId)).thenReturn(Optional.of(disabled));
    assertThatThrownBy(() -> service.sendVerificationEmail(actorId, disabledId, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.TARGET_ACCOUNT_DISABLED);

    UUID googleId = UUID.randomUUID();
    User googleOnly = user(googleId, Role.USER, UserStatus.ACTIVE, true, null);
    when(users.findById(googleId)).thenReturn(Optional.of(googleOnly));
    assertThatThrownBy(() -> service.sendPasswordReset(actorId, googleId, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.PASSWORD_NOT_SET);

    UUID validId = UUID.randomUUID();
    User valid = user(validId, Role.USER, UserStatus.ACTIVE, false, "hash");
    when(users.findById(validId)).thenReturn(Optional.of(valid));
    service.sendVerificationEmail(actorId, validId, "127.0.0.1");
    verify(emailVerification).resend(validId);
    verify(auditService)
        .record(actorId, AdminAction.VERIFICATION_EMAIL_SENT, "USER", validId, null, Map.of(), "127.0.0.1");

    service.sendPasswordReset(actorId, validId, "127.0.0.1");
    verify(passwordReset).requestResetByAdmin(valid);
    verify(auditService)
        .record(actorId, AdminAction.PASSWORD_RESET_SENT, "USER", validId, null, Map.of(), "127.0.0.1");
  }

  @Test
  void updateRoleEnforcesGuardsSkipsAdminLockOnPromotionAndRecordsAudit() {
    UUID targetId = UUID.randomUUID();
    User unverified = user(targetId, Role.USER, UserStatus.ACTIVE, false, "hash");
    when(users.findById(targetId)).thenReturn(Optional.of(unverified));
    when(users.findByIdForUpdate(targetId)).thenReturn(Optional.of(unverified));

    assertThatThrownBy(
            () ->
                service.updateRole(
                    actorId, targetId, new UpdateUserRoleRequest(Role.ADMIN, "Promote"), "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.TARGET_EMAIL_NOT_VERIFIED);

    User verified = user(targetId, Role.USER, UserStatus.ACTIVE, true, "hash");
    when(users.findById(targetId)).thenReturn(Optional.of(verified));
    when(users.findByIdForUpdate(targetId)).thenReturn(Optional.of(verified));
    when(queryService.toDetail(verified)).thenAnswer(inv -> detail(inv.getArgument(0)));

    service.updateRole(actorId, targetId, new UpdateUserRoleRequest(Role.ADMIN, "Ops team"), "127.0.0.1");
    assertThat(verified.getRole()).isEqualTo(Role.ADMIN);
    assertThat(verified.getTokensValidAfter()).isEqualTo(now);
    verify(users, never()).findActiveAdminIdsForUpdate();
    verify(refreshTokens).revokeByUser(targetId, now);
    verify(tokenRevocationStore).revokeBefore(targetId, now);
    verify(auditService)
        .record(
            actorId,
            AdminAction.ROLE_CHANGED,
            "USER",
            targetId,
            "Ops team",
            Map.of("from", "USER", "to", "ADMIN"),
            "127.0.0.1");
  }

  private User user(UUID id, Role role, UserStatus status, boolean emailVerified, String passwordHash) {
    User u = new User();
    u.setId(id);
    u.setEmail("u@example.com");
    u.setDisplayName("User");
    u.setRole(role);
    u.setStatus(status);
    u.setEmailVerified(emailVerified);
    u.setAuthProvider(AuthProvider.LOCAL);
    u.setPasswordHash(passwordHash);
    return u;
  }

  private AdminUserDetail detail(User u) {
    return new AdminUserDetail(
        u.getId(),
        u.getEmail(),
        u.getDisplayName(),
        u.getRole(),
        u.getStatus(),
        u.isEmailVerified(),
        u.getAuthProvider(),
        u.getGoogleSub() != null,
        u.getPasswordHash() != null,
        null,
        u.getTimezone(),
        false,
        0,
        0,
        null,
        now,
        now);
  }
}
