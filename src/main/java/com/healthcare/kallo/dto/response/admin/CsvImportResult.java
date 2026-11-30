package com.healthcare.kallo.dto.response.admin;

import java.util.List;

public record CsvImportResult(
    int toCreate,
    int toUpdate,
    int unchanged,
    List<CsvRowError> errors) {

  public record CsvRowError(int row, String column, String message) {}
}
