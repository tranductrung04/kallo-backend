package com.healthcare.kallo.dto.response.game;

import java.time.LocalDate;

public record AdminGameDailyCount(LocalDate date, long count) {}
