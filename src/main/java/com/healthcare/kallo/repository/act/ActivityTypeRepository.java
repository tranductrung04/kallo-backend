package com.healthcare.kallo.repository.act;

import com.healthcare.kallo.model.act.ActivityType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface ActivityTypeRepository
    extends JpaRepository<ActivityType, String>, JpaSpecificationExecutor<ActivityType> {
  Optional<ActivityType> findByCodeAndActiveTrue(String code);
  List<ActivityType> findByActiveTrueOrderBySortOrderAscCodeAsc();

  boolean existsByNameViIgnoreCase(String nameVi);

  boolean existsByNameViIgnoreCaseAndCodeNot(String nameVi, String code);

  @Query("SELECT COALESCE(MAX(a.sortOrder), 0) FROM ActivityType a")
  int findMaxSortOrder();
}
