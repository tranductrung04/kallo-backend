package com.healthcare.kallo.repository.food;

import com.healthcare.kallo.model.food.AiFoodClass;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AiFoodClassRepository extends JpaRepository<AiFoodClass, Integer> {

  List<AiFoodClass> findAllByOrderByClassIdAsc();

  Optional<AiFoodClass> findByLabel(String label);

  List<AiFoodClass> findByLabelIn(List<String> labels);

  boolean existsByLabelAndClassIdNot(String label, Integer classId);
}
