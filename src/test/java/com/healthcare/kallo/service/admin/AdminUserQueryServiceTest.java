package com.healthcare.kallo.service.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.config.StorageProperties;
import com.healthcare.kallo.dto.response.admin.AdminDeviceResponse;
import com.healthcare.kallo.dto.response.admin.AdminUserDetail;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.AuthProvider;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.model.sys.DeviceToken;
import com.healthcare.kallo.model.sys.enums.DevicePlatform;
import com.healthcare.kallo.repository.auth.RefreshTokenRepository;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.sys.DeviceTokenRepository;
import com.healthcare.kallo.service.auth.ProfileStatusProvider;
import com.healthcare.kallo.service.auth.StorageService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

@ExtendWith(MockitoExtension.class)
class AdminUserQueryServiceTest {
  @Mock UserRepository users;
  @Mock RefreshTokenRepository refreshTokens;
  @Mock DeviceTokenRepository deviceTokens;
  @Mock StorageService storage;
  @Mock ProfileStatusProvider profileStatus;

  private final Instant now = Instant.parse("2026-11-29T12:00:00Z");
  private AdminUserQueryService service;

  @BeforeEach
  void setUp() {
    service =
        new AdminUserQueryService(
            users,
            refreshTokens,
            deviceTokens,
            storage,
            new StorageProperties(
                "http://minio:9000",
                "access",
                "secret",
                "kallo",
                "http://localhost:9000",
                Duration.ofMinutes(15)),
            profileStatus,
            Clock.fixed(now, ZoneOffset.UTC));
  }

  @Test
  void rejectsInvalidListParameters() {
    assertThatThrownBy(() -> service.listUsers("x".repeat(101), null, null, null, null, null, null, null, 0, 20, "createdAt,desc"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_PARAMETER);

    assertThatThrownBy(() -> service.listUsers(null, null, null, null, null, null, null, null, -1, 20, "createdAt,desc"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_PARAMETER);

    assertThatThrownBy(() -> service.listUsers(null, null, null, null, null, null, null, null, 0, 101, "createdAt,desc"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_PARAMETER);

    assertThatThrownBy(() -> service.listUsers(null, null, null, null, null, null, null, null, 0, 20, "passwordHash,asc"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_PARAMETER);

    assertThatThrownBy(() -> service.listUsers(null, null, null, null, null, null, LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 19), 0, 20, "createdAt,desc"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.INVALID_TIME_RANGE);
  }

  @Test
  @SuppressWarnings("unchecked")
  void listUsersAddsSecondaryIdSortForStablePagination() {
    when(users.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of()));

    service.listUsers(null, null, null, null, null, null, null, null, 0, 20, "email,asc");

    ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
    verify(users).findAll(any(Specification.class), pageableCaptor.capture());
    Sort sort = pageableCaptor.getValue().getSort();
    assertThat(sort.getOrderFor("email").getDirection()).isEqualTo(Sort.Direction.ASC);
    assertThat(sort.getOrderFor("id").getDirection()).isEqualTo(Sort.Direction.ASC);
  }

  @Test
  void getUserDetailThrowsNotFoundAndOtherwiseReturnsSanitizedDetail() {
    UUID missingId = UUID.randomUUID();
    when(users.findById(missingId)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.getUserDetail(missingId))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.USER_NOT_FOUND);

    UUID userId = UUID.randomUUID();
    User user = new User();
    user.setId(userId);
    user.setEmail("an@example.com");
    user.setDisplayName("Nguyễn An");
    user.setRole(Role.USER);
    user.setStatus(UserStatus.ACTIVE);
    user.setEmailVerified(true);
    user.setAuthProvider(AuthProvider.LOCAL);
    user.setGoogleSub("secret-google-sub");
    user.setPasswordHash("secret-bcrypt-hash");
    user.setAvatarUrl("avatars/" + userId + "/pic.png");
    user.setTimezone("Asia/Ho_Chi_Minh");
    user.setCreatedAt(now.minusSeconds(3600));
    user.setUpdatedAt(now.minusSeconds(60));

    when(users.findById(userId)).thenReturn(Optional.of(user));
    when(storage.presignedUrl("avatars/" + userId + "/pic.png", Duration.ofMinutes(15)))
        .thenReturn("http://localhost:9000/signed-pic.png");
    when(profileStatus.isCompleted(user)).thenReturn(true);
    when(refreshTokens.countActiveSessions(userId, now)).thenReturn(2L);
    when(deviceTokens.countByUserId(userId)).thenReturn(1L);
    Instant lastIssued = now.minusSeconds(120);
    when(refreshTokens.findLastTokenIssuedAt(userId)).thenReturn(Optional.of(lastIssued));

    AdminUserDetail detail = service.getUserDetail(userId);
    assertThat(detail.googleLinked()).isTrue();
    assertThat(detail.hasPassword()).isTrue();
    assertThat(detail.avatarUrl()).isEqualTo("http://localhost:9000/signed-pic.png");
    assertThat(detail.profileCompleted()).isTrue();
    assertThat(detail.activeSessionCount()).isEqualTo(2L);
    assertThat(detail.deviceCount()).isEqualTo(1L);
    assertThat(detail.lastTokenIssuedAt()).isEqualTo(lastIssued);
  }

  @Test
  void listUserDevicesMasksFullFcmTokenToLastSixChars() {
    UUID userId = UUID.randomUUID();
    when(users.existsById(userId)).thenReturn(true);
    DeviceToken d = new DeviceToken();
    d.setId(UUID.randomUUID());
    d.setUserId(userId);
    d.setPlatform(DevicePlatform.ANDROID);
    d.setLocale("vi-VN");
    d.setAppVersion("1.2.0");
    d.setToken("fcm-very-long-secret-token-xyz123");
    d.setCreatedAt(now.minusSeconds(100));
    d.setLastSeenAt(now);
    when(deviceTokens.findByUserIdOrderByLastSeenAtDesc(userId)).thenReturn(List.of(d));

    List<AdminDeviceResponse> devices = service.listUserDevices(userId);
    assertThat(devices).hasSize(1);
    assertThat(devices.getFirst().tokenSuffix()).isEqualTo("xyz123");
  }
}
