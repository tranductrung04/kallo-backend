package com.healthcare.kallo.repository.sys;

import com.healthcare.kallo.model.sys.NotificationTemplate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface NotificationTemplateRepository
    extends JpaRepository<NotificationTemplate, UUID>,
        JpaSpecificationExecutor<NotificationTemplate> {
  boolean existsByCode(String code);

  Optional<NotificationTemplate> findByCode(String code);
}
