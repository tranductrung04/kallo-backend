package com.healthcare.kallo.config;

import com.healthcare.kallo.security.auth.ActiveAdminAuthorizationManager;
import com.healthcare.kallo.security.auth.CustomAccessDeniedHandler;
import com.healthcare.kallo.security.auth.CustomAuthenticationEntryPoint;
import com.healthcare.kallo.security.auth.RevokedTokenValidator;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;
import com.healthcare.kallo.service.auth.GoogleTokenVerifier;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.http.HttpMethod;
import java.util.List;

@Configuration
public class SecurityConfig {
  static final RequestMatcher[] PUBLIC_AUTH_ENDPOINTS = {
    path("/api/auth/register"),
    path("/api/auth/login"),
    path("/api/auth/refresh"),
    path("/api/auth/logout"),
    path("/api/auth/google"),
    path("/api/auth/forgot-password"),
    path("/api/auth/reset-password"),
    path("/api/app/attributions"),
    path("/ws")
  };

  private static RequestMatcher path(String expected) {
    return request -> {
      String contextPath = request.getContextPath();
      String requestPath = request.getRequestURI().substring(contextPath.length());
      return expected.equals(requestPath);
    };
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder(12);
  }

  @Bean
  JwtEncoder jwtEncoder(JwtProperties p) {
    return new NimbusJwtEncoder(new ImmutableSecret<>(p.secret().getBytes(StandardCharsets.UTF_8)));
  }

  @Bean
  @Primary
  JwtDecoder jwtDecoder(
      JwtProperties p, ObjectProvider<RevokedTokenValidator> revokedTokenValidatorProvider) {
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withSecretKey(
                new SecretKeySpec(p.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
            .macAlgorithm(org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256)
            .build();
    RevokedTokenValidator revokedTokenValidator = revokedTokenValidatorProvider.getIfAvailable();
    if (revokedTokenValidator != null) {
      decoder.setJwtValidator(
          new DelegatingOAuth2TokenValidator<>(
              JwtValidators.createDefault(), revokedTokenValidator));
    }
    return decoder;
  }

  @Bean("googleJwtDecoder")
  JwtDecoder googleJwtDecoder(GoogleProperties p) {
    SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
    requestFactory.setConnectTimeout(2000);
    requestFactory.setReadTimeout(3000);
    RestTemplate restTemplate = new RestTemplate(requestFactory);
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withJwkSetUri(p.jwksUri())
            .restOperations(restTemplate)
            .build();
    decoder.setJwtValidator(GoogleTokenVerifier.validator(p.clientIdList()));
    return decoder;
  }

  @Bean
  BearerTokenResolver bearerTokenResolver() {
    DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();
    return request -> isPublicAuthEndpoint(request) ? null : delegate.resolve(request);
  }

  private boolean isPublicAuthEndpoint(HttpServletRequest request) {
    for (RequestMatcher matcher : PUBLIC_AUTH_ENDPOINTS) if (matcher.matches(request)) return true;
    return false;
  }

  @Bean
  CorsConfigurationSource corsConfigurationSource(
      @Value("${app.cors.allowed-origins:*}") String allowedOrigins) {
    CorsConfiguration configuration = new CorsConfiguration();
    List<String> originPatterns =
        Arrays.stream(allowedOrigins.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();
    configuration.setAllowedOriginPatterns(originPatterns);
    configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD"));
    configuration.setAllowedHeaders(List.of("*"));
    configuration.setExposedHeaders(List.of("Authorization", "Content-Type", "Retry-After", "X-Total-Count"));
    configuration.setAllowCredentials(true);
    configuration.setMaxAge(3600L);

    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", configuration);
    return source;
  }

  @Bean
  SecurityFilterChain filterChain(
      HttpSecurity http,
      CustomAuthenticationEntryPoint ep,
      CustomAccessDeniedHandler denied,
      BearerTokenResolver resolver,
      CorsConfigurationSource corsConfigurationSource,
      ObjectProvider<ActiveAdminAuthorizationManager> activeAdminManagerProvider)
      throws Exception {
    ActiveAdminAuthorizationManager activeAdminManager = activeAdminManagerProvider.getIfAvailable();
    AuthorizationManager<org.springframework.security.web.access.intercept.RequestAuthorizationContext>
        adminAccessManager =
            activeAdminManager != null
                ? AuthorizationManagers.allOf(
                    AuthorityAuthorizationManager.hasRole("ADMIN"),
                    emailVerifiedManager(),
                    activeAdminManager)
                : AuthorizationManagers.allOf(
                    AuthorityAuthorizationManager.hasRole("ADMIN"), emailVerifiedManager());

    return http.cors(c -> c.configurationSource(corsConfigurationSource))
        .csrf(c -> c.disable())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .exceptionHandling(e -> e.authenticationEntryPoint(ep).accessDeniedHandler(denied))
        .authorizeHttpRequests(
            a ->
                a.requestMatchers(HttpMethod.OPTIONS, "/**")
                    .permitAll()
                    .requestMatchers(PUBLIC_AUTH_ENDPOINTS)
                    .permitAll()
                    .requestMatchers("/error", "/swagger-ui/**", "/v3/api-docs/**")
                    .permitAll()
                    .requestMatchers("/actuator/health/**")
                    .permitAll()
                    .requestMatchers("/actuator/**")
                    .access(adminAccessManager)
                    .requestMatchers("/api/auth/change-password")
                    .authenticated()
                    .requestMatchers("/api/auth/verify-email", "/api/auth/resend-verification")
                    .authenticated()
                    .requestMatchers("/api/admin/**")
                    .access(adminAccessManager)
                    .anyRequest().access(emailVerifiedManager()))
        .oauth2ResourceServer(
            o ->
                o.bearerTokenResolver(resolver)
                    .authenticationEntryPoint(ep)
                    .accessDeniedHandler(denied)
                    .jwt(j -> j.jwtAuthenticationConverter(jwtAuthenticationConverter())))
        .build();
  }

  private AuthorizationManager<org.springframework.security.web.access.intercept.RequestAuthorizationContext>
      emailVerifiedManager() {
    return (authentication, context) -> {
      HttpServletRequest request = context.getRequest();
      Authentication auth = authentication.get();
      if (auth == null || !auth.isAuthenticated()) return new AuthorizationDecision(false);
      if (!(auth.getPrincipal() instanceof Jwt jwt)) return new AuthorizationDecision(false);
      if (request.getMethod().equals("GET") && request.getRequestURI().equals("/api/users/me")) {
        return new AuthorizationDecision(true);
      }
      return new AuthorizationDecision(Boolean.TRUE.equals(jwt.getClaim("email_verified")));
    };
  }

  @Bean
  JwtAuthenticationConverter jwtAuthenticationConverter() {
    JwtAuthenticationConverter c = new JwtAuthenticationConverter();
    c.setJwtGrantedAuthoritiesConverter(
        jwt -> {
          String role = jwt.getClaimAsString("role");
          if (role == null || role.isBlank()) return java.util.List.of();
          return java.util.List.of(
              new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_" + role));
        });
    return c;
  }
}
