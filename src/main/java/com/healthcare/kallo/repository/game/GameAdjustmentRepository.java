package com.healthcare.kallo.repository.game;

import com.healthcare.kallo.model.game.GameAdjustment;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GameAdjustmentRepository extends JpaRepository<GameAdjustment, UUID> {
  Optional<GameAdjustment> findByActorIdAndClientRequestId(UUID actorId, UUID clientRequestId);

  Page<GameAdjustment> findByUserIdOrderByCreatedAtDescIdDesc(UUID userId, Pageable pageable);

  List<GameAdjustment> findTop10ByUserIdOrderByCreatedAtDescIdDesc(UUID userId);
}
