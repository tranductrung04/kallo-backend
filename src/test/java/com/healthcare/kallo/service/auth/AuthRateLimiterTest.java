package com.healthcare.kallo.service.auth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.config.AuthProperties;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class AuthRateLimiterTest {
  @Test
  void checkLoginUsesMaxAttemptsAndLockDurationByIpAndNormalizedEmail() {
    RateLimiter limiter = mock(RateLimiter.class);
    when(limiter.check(any(), eq(5), eq(Duration.ofMinutes(15))))
        .thenReturn(RateLimiter.Result.permit())
        .thenReturn(RateLimiter.Result.rejected(120));
    AuthProperties props =
        new AuthProperties(5, Duration.ofMinutes(15), Duration.ofMinutes(15), 5, Duration.ofSeconds(60), 3);
    AuthRateLimiter authRateLimiter = new AuthRateLimiter(limiter, 10, 10, 10, props);

    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setRemoteAddr("203.0.113.10");

    authRateLimiter.checkLogin(request, " User@Example.com ");

    assertThatThrownBy(() -> authRateLimiter.checkLogin(request, "user@example.com"))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(ErrorCode.TOO_MANY_REQUESTS);

    verify(limiter, times(2)).check(argThat(key -> key.startsWith("auth:login:ip:")), eq(5), eq(Duration.ofMinutes(15)));
  }

  @Test
  void checkLoginFailsOpenWhenRedisUnavailable() {
    RateLimiter limiter = mock(RateLimiter.class);
    when(limiter.check(any(), anyInt(), any())).thenThrow(new IllegalStateException("redis down"));
    AuthProperties props =
        new AuthProperties(5, Duration.ofMinutes(15), Duration.ofMinutes(15), 5, Duration.ofSeconds(60), 3);
    AuthRateLimiter authRateLimiter = new AuthRateLimiter(limiter, 10, 10, 10, props);

    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setRemoteAddr("203.0.113.10");

    authRateLimiter.checkLogin(request, "user@example.com");
  }
}
