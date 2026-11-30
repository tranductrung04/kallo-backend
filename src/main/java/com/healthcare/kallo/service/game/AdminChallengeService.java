package com.healthcare.kallo.service.game;

import com.healthcare.kallo.common.PageResponse;
import com.healthcare.kallo.dto.request.game.AdminGameVersionedReasonRequest;
import com.healthcare.kallo.dto.request.game.CreateChallengeRequest;
import com.healthcare.kallo.dto.request.game.UpdateChallengeRequest;
import com.healthcare.kallo.dto.response.game.AdminChallengeResponse;
import com.healthcare.kallo.model.game.enums.ChallengeMetric;
import com.healthcare.kallo.model.game.enums.ChallengeTimeState;
import java.util.UUID;

public interface AdminChallengeService {
  PageResponse<AdminChallengeResponse> list(
      String q,
      Boolean active,
      ChallengeMetric metric,
      ChallengeTimeState state,
      boolean includeStats,
      String sort,
      int page,
      int size);

  AdminChallengeResponse getDetail(UUID challengeId);

  AdminChallengeResponse create(
      UUID actorId, CreateChallengeRequest request, String ipAddress);

  AdminChallengeResponse update(
      UUID actorId, UUID challengeId, UpdateChallengeRequest request, String ipAddress);

  AdminChallengeResponse deactivate(
      UUID actorId, UUID challengeId, AdminGameVersionedReasonRequest request, String ipAddress);

  AdminChallengeResponse activate(
      UUID actorId, UUID challengeId, AdminGameVersionedReasonRequest request, String ipAddress);
}
