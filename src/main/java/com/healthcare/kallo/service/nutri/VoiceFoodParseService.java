package com.healthcare.kallo.service.nutri;

import com.healthcare.kallo.dto.response.nutri.VoiceFoodParseResponse;
import com.healthcare.kallo.model.food.enums.MealType;
import java.util.UUID;

public interface VoiceFoodParseService {
  VoiceFoodParseResponse parseTranscript(UUID userId, String transcript, MealType defaultMealType);
}
