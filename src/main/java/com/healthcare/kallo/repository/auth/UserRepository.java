package com.healthcare.kallo.repository.auth;

import com.healthcare.kallo.model.auth.User;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Pageable;
import com.healthcare.kallo.model.auth.enums.UserStatus;

public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select u from User u where u.id = :id")
  Optional<User> findByIdForUpdate(@Param("id") UUID id);

  @Query(
      value =
          """
          SELECT id FROM users
          WHERE role = 'ADMIN' AND status = 'ACTIVE' AND email_verified = TRUE
          ORDER BY id
          FOR UPDATE
          """,
      nativeQuery = true)
  List<UUID> findActiveAdminIdsForUpdate();

  boolean existsByIdAndStatus(UUID id, UserStatus status);

  long countByStatus(UserStatus status);

  @Query("select u.status as status, u.tokensValidAfter as tokensValidAfter from User u where u.id = :id")
  Optional<TokenValidity> findTokenValidityById(@Param("id") UUID id);

  @Modifying
  @Query("update User u set u.tokensValidAfter = :now, u.updatedAt = :now where u.id = :id")
  int updateTokensValidAfter(@Param("id") UUID id, @Param("now") Instant now);

  interface TokenValidity {
    UserStatus getStatus();

    Instant getTokensValidAfter();
  }
  @Query("""
      select u from User u
      where u.status = :status
        and u.emailVerified = true
        and exists (select s.userId from NotificationSettings s
                    where s.userId = u.id
                      and (s.waterReminderEnabled = true or s.mealReminderEnabled = true))
        and exists (select d.id from DeviceToken d where d.userId = u.id)
      order by u.id
      """)
  List<User> findReminderCandidates(@Param("status") UserStatus status, Pageable pageable);
  @Query("select u from User u where lower(u.email) = :email")
  Optional<User> findByNormalizedEmail(@Param("email") String email);

  @Query("select count(u) > 0 from User u where lower(u.email) = :email")
  boolean existsByNormalizedEmail(@Param("email") String email);

  Optional<User> findByGoogleSub(String googleSub);

  List<User> findByIdIn(Collection<UUID> ids);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Transactional
  @Query("update User u set u.displayName = :displayName, u.timezone = :timezone, u.updatedAt = :now where u.id = :id")
  int updateProfile(
      @Param("id") UUID id, @Param("displayName") String displayName,
      @Param("timezone") String timezone, @Param("now") Instant now);

  @Modifying
  @Transactional
  @Query("update User u set u.avatarUrl = :avatarUrl, u.updatedAt = :now where u.id = :id")
  int updateAvatarKey(
      @Param("id") UUID id, @Param("avatarUrl") String avatarUrl, @Param("now") Instant now);
}
