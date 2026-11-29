package com.healthcare.kallo.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.config.JwtProperties;
import com.healthcare.kallo.model.auth.RefreshToken;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.repository.auth.RefreshTokenRepository;
import com.healthcare.kallo.service.auth.impl.JwtTokenService;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

@ExtendWith(MockitoExtension.class)
class JwtTokenServiceTest {
  @Mock RefreshTokenRepository repo;

  private JwtTokenService service;

  @BeforeEach
  void setUp() {
    JwtProperties props =
        new JwtProperties("test-secret-with-at-least-32-bytes-for-tests", 900_000, 604_800_000, 3000);
    JwtEncoder encoder =
        new NimbusJwtEncoder(new ImmutableSecret<>(props.secret().getBytes(StandardCharsets.UTF_8)));
    service = new JwtTokenService(encoder, props, repo);
  }

  @Test
  void issueAndIssueAccessTokenRejectDisabledUsers() {
    User disabled = user(UserStatus.DISABLED);

    assertThatThrownBy(() -> service.issue(disabled))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_DISABLED);

    assertThatThrownBy(() -> service.issueAccessToken(disabled))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.ACCOUNT_DISABLED);

    verifyNoInteractions(repo);
  }

  @Test
  void issueStoresNormalizedAndTruncatedDeviceInfo() {
    User active = user(UserStatus.ACTIVE);
    String oversized = "Android 15; " + "x".repeat(300);

    service.issue(active, oversized);

    ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
    verify(repo).save(captor.capture());
    assertThat(captor.getValue().getDeviceInfo()).hasSize(255);
    assertThat(captor.getValue().getDeviceInfo()).startsWith("Android 15; ");
  }

  @Test
  void rotatePreservesPreviousDeviceInfoWhenHeaderMissing() {
    User active = user(UserStatus.ACTIVE);
    RefreshToken current = new RefreshToken();
    current.setUser(active);
    current.setFamilyId(UUID.randomUUID());
    current.setExpiresAt(Instant.now().plusSeconds(3600));
    current.setDeviceInfo("Pixel 8");
    when(repo.findByTokenHash(any())).thenReturn(Optional.of(current));

    service.rotate("raw-refresh-token", null);

    ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
    verify(repo, times(2)).save(captor.capture());
    assertThat(captor.getAllValues().get(1).getDeviceInfo()).isEqualTo("Pixel 8");
  }

  private User user(UserStatus status) {
    User user = new User();
    user.setId(UUID.randomUUID());
    user.setEmail("user@example.com");
    user.setDisplayName("User");
    user.setRole(Role.USER);
    user.setStatus(status);
    user.setEmailVerified(true);
    return user;
  }
}
