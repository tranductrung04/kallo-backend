package com.healthcare.kallo.repository.plan;

import com.healthcare.kallo.model.plan.MealPlanFood;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface MealPlanFoodRepository extends JpaRepository<MealPlanFood, UUID> {

  Optional<MealPlanFood> findByIdAndMealPlanId(UUID id, UUID mealPlanId);

  @Query("""
      SELECT COUNT(DISTINCT mpf.mealPlan.id)
      FROM MealPlanFood mpf
      WHERE mpf.foodId = :foodId
        AND mpf.mealPlan.status = com.healthcare.kallo.model.plan.enums.MealPlanStatus.SAVED
      """)
  long countSavedMealPlansUsingFood(@Param("foodId") UUID foodId);
}
