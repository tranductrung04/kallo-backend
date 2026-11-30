package com.healthcare.kallo.service.game;

import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.game.AdminGameVersionedReasonRequest;
import com.healthcare.kallo.dto.request.game.CreateBadgeRequest;
import com.healthcare.kallo.dto.request.game.UpdateBadgeRequest;
import com.healthcare.kallo.dto.response.game.AdminBadgeResponse;
import com.healthcare.kallo.model.game.enums.BadgeRuleType;
import java.util.UUID;

public interface AdminBadgeService {
  PageResponse<AdminBadgeResponse> list(
      String q,
      Boolean active,
      BadgeRuleType ruleType,
      boolean includeStats,
      String sort,
      int page,
      int size);

  AdminBadgeResponse getDetail(UUID badgeId);

  AdminBadgeResponse create(
      UUID actorId, CreateBadgeRequest request, String ipAddress);

  AdminBadgeResponse update(
      UUID actorId, UUID badgeId, UpdateBadgeRequest request, String ipAddress);

  AdminBadgeResponse deactivate(
      UUID actorId, UUID badgeId, AdminGameVersionedReasonRequest request, String ipAddress);

  AdminBadgeResponse activate(
      UUID actorId, UUID badgeId, AdminGameVersionedReasonRequest request, String ipAddress);
}
