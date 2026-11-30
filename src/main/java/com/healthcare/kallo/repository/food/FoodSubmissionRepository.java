package com.healthcare.kallo.repository.food;

import com.healthcare.kallo.model.food.FoodSubmission;
import com.healthcare.kallo.model.food.enums.FoodSubmissionStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface FoodSubmissionRepository extends JpaRepository<FoodSubmission, UUID> {

  boolean existsByFoodIdAndStatus(UUID foodId, FoodSubmissionStatus status);

  long countByUserIdAndCreatedAtAfter(UUID userId, Instant since);

  List<FoodSubmission> findByUserIdOrderByCreatedAtDesc(UUID userId);

  Page<FoodSubmission> findByStatusOrderByCreatedAtAsc(
      FoodSubmissionStatus status, Pageable pageable);

  Page<FoodSubmission> findAllByOrderByCreatedAtDesc(Pageable pageable);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT s FROM FoodSubmission s WHERE s.id = :id")
  Optional<FoodSubmission> findByIdForUpdate(@Param("id") UUID id);
}
