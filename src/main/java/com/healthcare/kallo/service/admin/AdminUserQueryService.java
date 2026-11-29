package com.healthcare.kallo.service.admin;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.config.StorageProperties;
import com.healthcare.kallo.dto.response.admin.AdminDeviceResponse;
import com.healthcare.kallo.dto.response.admin.AdminSessionResponse;
import com.healthcare.kallo.dto.response.admin.AdminUserDetail;
import com.healthcare.kallo.dto.response.admin.AdminUserListItem;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.AuthProvider;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.model.sys.DeviceToken;
import com.healthcare.kallo.repository.auth.RefreshTokenRepository;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.auth.UserSpecifications;
import com.healthcare.kallo.repository.sys.DeviceTokenRepository;
import com.healthcare.kallo.service.auth.ProfileStatusProvider;
import com.healthcare.kallo.service.auth.StorageService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminUserQueryService {
  private static final ZoneId ADMIN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
  private static final Set<String> ALLOWED_SORTS = Set.of("createdAt", "email", "displayName");

  private final UserRepository users;
  private final RefreshTokenRepository refreshTokens;
  private final DeviceTokenRepository deviceTokens;
  private final StorageService storage;
  private final StorageProperties storageProperties;
  private final ProfileStatusProvider profileStatus;
  private final Clock clock;

  public AdminUserQueryService(
      UserRepository users,
      RefreshTokenRepository refreshTokens,
      DeviceTokenRepository deviceTokens,
      StorageService storage,
      StorageProperties storageProperties,
      ProfileStatusProvider profileStatus,
      Clock clock) {
    this.users = users;
    this.refreshTokens = refreshTokens;
    this.deviceTokens = deviceTokens;
    this.storage = storage;
    this.storageProperties = storageProperties;
    this.profileStatus = profileStatus;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public PageResponse<AdminUserListItem> listUsers(
      String q,
      UserStatus status,
      Role role,
      AuthProvider authProvider,
      Boolean googleLinked,
      Boolean emailVerified,
      LocalDate createdFrom,
      LocalDate createdTo,
      int page,
      int size,
      String sort) {
    if (page < 0 || size < 1 || size > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    if (q != null && q.trim().length() > 100) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    if (createdFrom != null && createdTo != null && createdFrom.isAfter(createdTo)) {
      throw new BusinessException(ErrorCode.INVALID_TIME_RANGE);
    }
    Instant fromInstant =
        createdFrom == null ? null : createdFrom.atStartOfDay(ADMIN_ZONE).toInstant();
    Instant toInstant =
        createdTo == null ? null : createdTo.plusDays(1).atStartOfDay(ADMIN_ZONE).toInstant();

    Sort resolvedSort = parseSort(sort);
    PageRequest pageable = PageRequest.of(page, size, resolvedSort);
    Page<AdminUserListItem> result =
        users
            .findAll(
                UserSpecifications.filter(
                    q,
                    status,
                    role,
                    authProvider,
                    googleLinked,
                    emailVerified,
                    fromInstant,
                    toInstant),
                pageable)
            .map(AdminUserQueryService::toListItem);
    return new PageResponse<>(
        result.getContent(),
        result.getNumber(),
        result.getSize(),
        result.getTotalElements(),
        result.getTotalPages());
  }

  @Transactional(readOnly = true)
  public AdminUserDetail getUserDetail(UUID userId) {
    User user =
        users.findById(userId).orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
    return toDetail(user);
  }

  @Transactional(readOnly = true)
  public AdminUserDetail toDetail(User user) {
    Instant now = Instant.now(clock);
    String avatarUrl =
        user.getAvatarUrl() == null || user.getAvatarUrl().isBlank()
            ? null
            : storage.presignedUrl(user.getAvatarUrl(), storageProperties.presignedUrlExpiration());
    long activeSessionCount = refreshTokens.countActiveSessions(user.getId(), now);
    long deviceCount = deviceTokens.countByUserId(user.getId());
    Instant lastTokenIssuedAt = refreshTokens.findLastTokenIssuedAt(user.getId()).orElse(null);
    return new AdminUserDetail(
        user.getId(),
        user.getEmail(),
        user.getDisplayName(),
        user.getRole(),
        user.getStatus(),
        user.isEmailVerified(),
        user.getAuthProvider(),
        user.getGoogleSub() != null,
        user.getPasswordHash() != null,
        avatarUrl,
        user.getTimezone(),
        profileStatus.isCompleted(user),
        activeSessionCount,
        deviceCount,
        lastTokenIssuedAt,
        user.getCreatedAt(),
        user.getUpdatedAt());
  }

  @Transactional(readOnly = true)
  public List<AdminDeviceResponse> listUserDevices(UUID userId) {
    if (!users.existsById(userId)) {
      throw new BusinessException(ErrorCode.USER_NOT_FOUND);
    }
    return deviceTokens.findByUserIdOrderByLastSeenAtDesc(userId).stream()
        .map(AdminUserQueryService::toDeviceResponse)
        .toList();
  }

  @Transactional(readOnly = true)
  public List<AdminSessionResponse> listUserSessions(UUID userId) {
    if (!users.existsById(userId)) {
      throw new BusinessException(ErrorCode.USER_NOT_FOUND);
    }
    Instant now = Instant.now(clock);
    return refreshTokens.findActiveSessions(userId, now).stream()
        .map(
            row ->
                new AdminSessionResponse(
                    row.getFamilyId(),
                    row.getStartedAt(),
                    row.getLastRefreshedAt(),
                    row.getExpiresAt(),
                    row.getDeviceInfo()))
        .toList();
  }

  private static AdminUserListItem toListItem(User user) {
    return new AdminUserListItem(
        user.getId(),
        user.getEmail(),
        user.getDisplayName(),
        user.getRole(),
        user.getStatus(),
        user.isEmailVerified(),
        user.getAuthProvider(),
        user.getGoogleSub() != null,
        user.getCreatedAt());
  }

  private static AdminDeviceResponse toDeviceResponse(DeviceToken device) {
    String token = device.getToken();
    String suffix =
        token == null
            ? null
            : (token.length() <= 6 ? token : token.substring(token.length() - 6));
    return new AdminDeviceResponse(
        device.getId(),
        device.getPlatform(),
        device.getLocale(),
        device.getAppVersion(),
        device.getLastSeenAt(),
        device.getCreatedAt(),
        suffix);
  }

  private static Sort parseSort(String sort) {
    if (sort == null || sort.isBlank()) {
      return Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
    }
    String[] parts = sort.split(",", -1);
    if (parts.length > 2) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    String property = parts[0].trim();
    if (!ALLOWED_SORTS.contains(property)) {
      throw new BusinessException(ErrorCode.INVALID_PARAMETER);
    }
    Sort.Direction direction;
    if (parts.length == 1 || parts[1].isBlank()) {
      direction = "createdAt".equals(property) ? Sort.Direction.DESC : Sort.Direction.ASC;
    } else {
      String dir = parts[1].trim().toLowerCase(Locale.ROOT);
      if ("asc".equals(dir)) {
        direction = Sort.Direction.ASC;
      } else if ("desc".equals(dir)) {
        direction = Sort.Direction.DESC;
      } else {
        throw new BusinessException(ErrorCode.INVALID_PARAMETER);
      }
    }
    return Sort.by(new Sort.Order(direction, property), Sort.Order.asc("id"));
  }
}
