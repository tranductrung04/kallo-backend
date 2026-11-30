package com.healthcare.kallo.repository.auth;

import com.healthcare.kallo.model.auth.RefreshToken;
import com.healthcare.kallo.model.auth.User;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<RefreshToken> findByTokenHash(String hash);

  Optional<RefreshToken> findFirstByUserOrderByCreatedAtDesc(User user);

  Optional<RefreshToken> findFirstByUserAndRevokedAtIsNotNullOrderByCreatedAtDesc(User user);

  @Modifying
  @Query(
      "update RefreshToken r set r.revokedAt=:now where r.familyId=:familyId and r.revokedAt is null")
  int revokeByFamily(@Param("familyId") UUID familyId, @Param("now") Instant now);

  @Modifying
  @Query(
      "update RefreshToken r set r.revokedAt=:now where r.user.id=:userId and r.revokedAt is null")
  int revokeByUser(@Param("userId") UUID id, @Param("now") Instant now);

  @Modifying
  @Query(
      """
      update RefreshToken r set r.revokedAt = :now
      where r.user.id = :userId
        and r.familyId = :familyId
        and r.revokedAt is null
        and r.expiresAt > :now
      """)
  int revokeActiveByUserAndFamily(
      @Param("userId") UUID userId, @Param("familyId") UUID familyId, @Param("now") Instant now);

  @Query(
      """
      select count(distinct r.familyId) from RefreshToken r
      where r.user.id = :userId
        and r.revokedAt is null
        and r.expiresAt > :now
      """)
  long countActiveSessions(@Param("userId") UUID userId, @Param("now") Instant now);

  @Query("select max(r.createdAt) from RefreshToken r where r.user.id = :userId")
  Optional<Instant> findLastTokenIssuedAt(@Param("userId") UUID userId);

  boolean existsByFamilyIdAndRevokedAtIsNullAndExpiresAtAfter(UUID familyId, Instant now);

  @Query(
      value =
          """
          SELECT family_id AS "familyId",
                 min(created_at) AS "startedAt",
                 max(created_at) AS "lastRefreshedAt",
                 max(expires_at) FILTER (WHERE revoked_at IS NULL) AS "expiresAt",
                 (array_agg(device_info ORDER BY created_at DESC))[1] AS "deviceInfo"
          FROM refresh_tokens
          WHERE user_id = :userId
          GROUP BY family_id
          HAVING bool_or(revoked_at IS NULL AND expires_at > :now)
          ORDER BY max(created_at) DESC
          """,
      nativeQuery = true)
  List<ActiveSessionProjection> findActiveSessions(
      @Param("userId") UUID userId, @Param("now") Instant now);

  @Modifying
  @Query("delete from RefreshToken r where r.expiresAt < :now")
  int deleteExpired(@Param("now") Instant now);

  interface ActiveSessionProjection {
    UUID getFamilyId();

    Instant getStartedAt();

    Instant getLastRefreshedAt();

    Instant getExpiresAt();

    String getDeviceInfo();
  }
}
