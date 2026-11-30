package com.healthcare.kallo.exception;

import com.healthcare.kallo.common.*;
import jakarta.persistence.OptimisticLockException;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.ConversionNotSupportedException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  @ExceptionHandler(BusinessException.class)
  public ResponseEntity<ApiResponse<?>> business(BusinessException e) {
    ResponseEntity.BodyBuilder response = ResponseEntity.status(e.getErrorCode().status());
    if (e.getErrorCode() == ErrorCode.TOO_MANY_REQUESTS && e.getDetails() instanceof Number retryAfter) {
      response.header(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, retryAfter.longValue())));
    }
    return response.body(ApiResponse.errorListDataMessages(
        e.getErrorCode().name(), e.getErrorCode().message(), e.getDetails()));
  }

  @ExceptionHandler(com.healthcare.kallo.service.chat.ChatSseException.class)
  public ResponseEntity<ApiResponse<?>> chatSse(com.healthcare.kallo.service.chat.ChatSseException e) {
    return ResponseEntity.status(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE)
        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
        .body(ApiResponse.error(e.code(), e.getMessage() == null ? "Chat stream unavailable" : e.getMessage()));
  }

  @ExceptionHandler(com.healthcare.kallo.service.profile.ProfileException.class)
  public ResponseEntity<ApiResponse<?>> profileException(com.healthcare.kallo.service.profile.ProfileException e) {
    org.springframework.http.HttpStatus status = org.springframework.http.HttpStatus.BAD_REQUEST;
    if (e.getErrorCode() == com.healthcare.kallo.model.profile.ProfileErrorCode.PROFILE_NOT_FOUND) {
      status = org.springframework.http.HttpStatus.NOT_FOUND;
    }
    return ResponseEntity.status(status).body(
        ApiResponse.error(e.getErrorCode().name(), e.getErrorCode().getMessage()));
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    Map<String, String> details =
        e.getBindingResult().getFieldErrors().stream()
            .collect(
                Collectors.toMap(
                    f -> validationField(f.getField()),
                    f -> f.getDefaultMessage() == null ? "invalid" : f.getDefaultMessage(),
                    (a, b) -> a));
    return ResponseEntity.badRequest()
        .body(
            ApiResponse.errorListDataMessages(
                ErrorCode.VALIDATION_ERROR.name(), ErrorCode.VALIDATION_ERROR.message(), details));
  }

  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return ResponseEntity.badRequest().body(ApiResponse.error(ErrorCode.MALFORMED_REQUEST.name(), ErrorCode.MALFORMED_REQUEST.message()));
  }

  @Override
  protected ResponseEntity<Object> handleHttpRequestMethodNotSupported(
      HttpRequestMethodNotSupportedException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return new ResponseEntity<>(
        ApiResponse.error(ErrorCode.METHOD_NOT_ALLOWED.name(), ErrorCode.METHOD_NOT_ALLOWED.message()), headers, status);
  }

  @Override
  protected ResponseEntity<Object> handleNoResourceFoundException(
      NoResourceFoundException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    return ResponseEntity.status(status).body(ApiResponse.error(ErrorCode.NOT_FOUND.name(), ErrorCode.NOT_FOUND.message()));
  }

  @Override
  protected ResponseEntity<Object> handleHttpMediaTypeNotSupported(
      org.springframework.web.HttpMediaTypeNotSupportedException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return new ResponseEntity<>(
        ApiResponse.error(ErrorCode.UNSUPPORTED_MEDIA_TYPE.name(), ErrorCode.UNSUPPORTED_MEDIA_TYPE.message()), headers, status);
  }

  @Override
  protected ResponseEntity<Object> handleMissingServletRequestParameter(
      MissingServletRequestParameterException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return ResponseEntity.badRequest()
        .body(ApiResponse.error(ErrorCode.MISSING_PARAMETER.name(), ErrorCode.MISSING_PARAMETER.message()));
  }

  @Override
  protected ResponseEntity<Object> handleTypeMismatch(
      TypeMismatchException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    return ResponseEntity.badRequest()
        .body(ApiResponse.error(ErrorCode.INVALID_PARAMETER.name(), ErrorCode.INVALID_PARAMETER.message()));
  }

  @Override
  protected ResponseEntity<Object> handleConversionNotSupported(
      ConversionNotSupportedException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return ResponseEntity.internalServerError()
        .body(
            ApiResponse.error(ErrorCode.INTERNAL_ERROR.name(), ErrorCode.INTERNAL_ERROR.message()));
  }

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    if (e instanceof MaxUploadSizeExceededException) {
      return ResponseEntity.status(ErrorCode.PAYLOAD_TOO_LARGE.status())
          .body(
              ApiResponse.error(
                  ErrorCode.PAYLOAD_TOO_LARGE.name(), ErrorCode.PAYLOAD_TOO_LARGE.message()));
    }

    if (status.is4xxClientError()) {
      return ResponseEntity.status(status)
          .body(ApiResponse.error("REQUEST_ERROR", "Request could not be processed"));
    }
    return ResponseEntity.status(status)
        .body(
            ApiResponse.error(ErrorCode.INTERNAL_ERROR.name(), ErrorCode.INTERNAL_ERROR.message()));
  }

  @Override
  protected ResponseEntity<Object> handleMissingServletRequestPart(
      MissingServletRequestPartException e,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return ResponseEntity.badRequest()
        .body(ApiResponse.error(ErrorCode.INVALID_FILE.name(), ErrorCode.INVALID_FILE.message()));
  }

  @ExceptionHandler(MultipartException.class)
  public ResponseEntity<ApiResponse<Void>> multipart(MultipartException e) {
    return ResponseEntity.badRequest()
        .body(ApiResponse.error(ErrorCode.INVALID_FILE.name(), ErrorCode.INVALID_FILE.message()));
  }

  @ExceptionHandler({ObjectOptimisticLockingFailureException.class, OptimisticLockException.class})
  public ResponseEntity<ApiResponse<Void>> optimisticLock(Exception e) {
    return ResponseEntity.status(ErrorCode.VERSION_CONFLICT.status())
        .body(
            ApiResponse.error(
                ErrorCode.VERSION_CONFLICT.name(), ErrorCode.VERSION_CONFLICT.message()));
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  public ResponseEntity<ApiResponse<Void>> conflict(DataIntegrityViolationException e) {
    log.warn("Data integrity violation while processing request");
    String message = rootMessage(e);
    if (message.contains("uq_users_email")) {
      return ResponseEntity.status(409)
          .body(ApiResponse.error("EMAIL_ALREADY_EXISTS", "Email already exists"));
    }
    if (message.contains("uq_foods_shared_barcode")) {
      return ResponseEntity.status(ErrorCode.DUPLICATE_BARCODE.status())
          .body(
              ApiResponse.error(
                  ErrorCode.DUPLICATE_BARCODE.name(), ErrorCode.DUPLICATE_BARCODE.message()));
    }
    if (message.contains("uq_ingredients_system_code")) {
      return ResponseEntity.status(ErrorCode.INGREDIENT_CODE_EXISTS.status())
          .body(
              ApiResponse.error(
                  ErrorCode.INGREDIENT_CODE_EXISTS.name(),
                  ErrorCode.INGREDIENT_CODE_EXISTS.message()));
    }
    if (message.contains("uq_food_submissions_pending")) {
      return ResponseEntity.status(ErrorCode.SUBMISSION_ALREADY_PENDING.status())
          .body(
              ApiResponse.error(
                  ErrorCode.SUBMISSION_ALREADY_PENDING.name(),
                  ErrorCode.SUBMISSION_ALREADY_PENDING.message()));
    }
    if (message.contains("uq_activity_types_name_vi")
        || message.contains("uq_chronic_conditions_name")) {
      return ResponseEntity.status(ErrorCode.CATALOG_NAME_EXISTS.status())
          .body(
              ApiResponse.error(
                  ErrorCode.CATALOG_NAME_EXISTS.name(), ErrorCode.CATALOG_NAME_EXISTS.message()));
    }
    if (message.contains("activity_types_pkey")) {
      return ResponseEntity.status(ErrorCode.ACTIVITY_TYPE_CODE_EXISTS.status())
          .body(
              ApiResponse.error(
                  ErrorCode.ACTIVITY_TYPE_CODE_EXISTS.name(),
                  ErrorCode.ACTIVITY_TYPE_CODE_EXISTS.message()));
    }
    if (message.contains("chronic_conditions_code_key")) {
      return ResponseEntity.status(ErrorCode.CHRONIC_CONDITION_CODE_EXISTS.status())
          .body(
              ApiResponse.error(
                  ErrorCode.CHRONIC_CONDITION_CODE_EXISTS.name(),
                  ErrorCode.CHRONIC_CONDITION_CODE_EXISTS.message()));
    }
    if (message.contains("badges_code_key")) {
      return ResponseEntity.status(ErrorCode.BADGE_CODE_EXISTS.status())
          .body(
              ApiResponse.error(
                  ErrorCode.BADGE_CODE_EXISTS.name(),
                  ErrorCode.BADGE_CODE_EXISTS.message()));
    }
    if (message.contains("uq_game_adjustments_request")
        || message.contains("uq_notification_campaigns_request")) {
      return ResponseEntity.status(ErrorCode.IDEMPOTENCY_KEY_REUSED.status())
          .body(
              ApiResponse.error(
                  ErrorCode.IDEMPOTENCY_KEY_REUSED.name(),
                  ErrorCode.IDEMPOTENCY_KEY_REUSED.message()));
    }
    if (message.contains("notification_templates_code_key")) {
      return ResponseEntity.status(ErrorCode.NOTIFICATION_TEMPLATE_CODE_EXISTS.status())
          .body(
              ApiResponse.error(
                  ErrorCode.NOTIFICATION_TEMPLATE_CODE_EXISTS.name(),
                  ErrorCode.NOTIFICATION_TEMPLATE_CODE_EXISTS.message()));
    }
    if (message.contains("chk_badges_code")
        || message.contains("chk_badges_rule_type")
        || message.contains("chk_badges_threshold")
        || message.contains("chk_point_transactions_points")
        || message.contains("chk_challenges_dates")
        || message.contains("chk_notification_templates_code")) {
      return ResponseEntity.status(ErrorCode.VALIDATION_ERROR.status())
          .body(
              ApiResponse.error(
                  ErrorCode.VALIDATION_ERROR.name(),
                  ErrorCode.VALIDATION_ERROR.message()));
    }

    return ResponseEntity.internalServerError()
        .body(
            ApiResponse.error(ErrorCode.INTERNAL_ERROR.name(), ErrorCode.INTERNAL_ERROR.message()));
  }

  @ExceptionHandler(AuthenticationException.class)
  public ResponseEntity<ApiResponse<Void>> authentication(AuthenticationException e) {
    return ResponseEntity.status(401)
        .body(ApiResponse.error(ErrorCode.UNAUTHORIZED.name(), ErrorCode.UNAUTHORIZED.message()));
  }

  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<ApiResponse<Void>> accessDenied(AccessDeniedException e) {
    return ResponseEntity.status(403).body(ApiResponse.error(ErrorCode.FORBIDDEN.name(), ErrorCode.FORBIDDEN.message()));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ApiResponse<Void>> unexpected(Exception e) {
    log.error("Unhandled request error", e);
    return ResponseEntity.internalServerError()
        .body(
            ApiResponse.error(ErrorCode.INTERNAL_ERROR.name(), ErrorCode.INTERNAL_ERROR.message()));
  }

  private String rootMessage(Throwable error) {
    Throwable current = error;
    while (current.getCause() != null) current = current.getCause();
    return current.getMessage() == null ? "" : current.getMessage();
  }

  private String validationField(String field) {
    return field.replaceFirst("WithinBcryptLimit$", "");
  }
}
