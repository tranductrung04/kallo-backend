package com.healthcare.kallo.repository.profile;

import com.healthcare.kallo.model.profile.UserChronicCondition;
import com.healthcare.kallo.model.profile.UserChronicConditionId;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface UserChronicConditionRepository extends JpaRepository<UserChronicCondition, UserChronicConditionId> {

  @Query("SELECT ucc FROM UserChronicCondition ucc JOIN FETCH ucc.condition WHERE ucc.id.userId = :userId ORDER BY ucc.condition.name ASC")
  List<UserChronicCondition> findAllByUserIdWithCondition(@Param("userId") UUID userId);

  @Modifying(clearAutomatically = true, flushAutomatically = true)
  @Query("DELETE FROM UserChronicCondition ucc WHERE ucc.id.userId = :userId")
  void deleteAllByUserId(@Param("userId") UUID userId);

  long countByConditionId(UUID conditionId);

  @Query("SELECT ucc.condition.id, COUNT(ucc) FROM UserChronicCondition ucc WHERE ucc.condition.id IN :ids GROUP BY ucc.condition.id")
  List<Object[]> countUsersByConditionIds(@Param("ids") Collection<UUID> ids);
}
