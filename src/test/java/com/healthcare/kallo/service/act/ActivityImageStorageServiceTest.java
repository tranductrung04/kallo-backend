package com.healthcare.kallo.service.act;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.config.StorageProperties;
import com.healthcare.kallo.service.auth.StorageService;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class ActivityImageStorageServiceTest {

  @Mock private StorageService storageService;

  private ActivityImageStorageService service;

  @BeforeEach
  void setUp() {
    StorageProperties properties =
        new StorageProperties(
            "http://minio:9000",
            "access",
            "secret",
            "kallo-bucket",
            "http://localhost:9000",
            Duration.ofMinutes(15));
    service = new ActivityImageStorageService(storageService, properties);
  }

  @Test
  void uploadsValidJpegUnderActivitiesSystemPrefix() {
    var file =
        new MockMultipartFile(
            "file", "run.jpg", "image/jpeg", new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff});

    String key = service.uploadActivityImage("RUN_8KMH", file);

    assertThat(key).startsWith("activities/system/run_8kmh/").endsWith(".jpg");
    ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
    verify(storageService).upload(keyCaptor.capture(), any(), eq(3L), eq("image/jpeg"));
    assertThat(keyCaptor.getValue()).isEqualTo(key);
  }

  @Test
  void uploadsValidPngUnderActivitiesSystemPrefix() {
    var file =
        new MockMultipartFile(
            "file",
            "yoga.png",
            "image/png",
            new byte[] {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a});

    String key = service.uploadActivityImage("YOGA_HATHA", file);

    assertThat(key).startsWith("activities/system/yoga_hatha/").endsWith(".png");
    verify(storageService).upload(eq(key), any(), eq(8L), eq("image/png"));
  }

  @Test
  void rejectsEmptyUnsupportedAndOversizedFiles() {
    var empty = new MockMultipartFile("file", "empty.jpg", "image/jpeg", new byte[0]);
    assertThatThrownBy(() -> service.uploadActivityImage("SOCCER", empty))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.INVALID_FILE);

    var badMagic = new MockMultipartFile("file", "bad.jpg", "image/jpeg", new byte[] {1, 2, 3, 4});
    assertThatThrownBy(() -> service.uploadActivityImage("SOCCER", badMagic))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.UNSUPPORTED_IMAGE_TYPE);

    var tooLarge =
        new MockMultipartFile(
            "file",
            "huge.jpg",
            "image/jpeg",
            new byte[(int) ActivityImageStorageService.MAX_IMAGE_BYTES + 1]);
    assertThatThrownBy(() -> service.uploadActivityImage("SOCCER", tooLarge))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.PAYLOAD_TOO_LARGE);

    verifyNoInteractions(storageService);
  }

  @Test
  void resolvesManagedKeysToPresignedUrlsAndKeepsExternalUrls() {
    String key = "activities/system/walk_brisk/seed.jpg";
    when(storageService.presignedUrl(key, Duration.ofMinutes(15)))
        .thenReturn("http://localhost:9000/kallo-bucket/" + key + "?X-Amz-Signature=sig");

    assertThat(service.resolveImageUrl(null)).isNull();
    assertThat(service.resolveImageUrl("   ")).isNull();
    assertThat(service.resolveImageUrl("https://cdn.example.com/walk.jpg"))
        .isEqualTo("https://cdn.example.com/walk.jpg");
    assertThat(service.resolveImageUrl(key))
        .isEqualTo("http://localhost:9000/kallo-bucket/" + key + "?X-Amz-Signature=sig");
  }

  @Test
  void deletesOnlyManagedActivityKeysAndSwallowsStorageFailures() {
    String key = "activities/system/soccer/abc.jpg";
    doThrow(new IllegalStateException("minio down")).when(storageService).delete(key);

    service.deleteIfManaged("https://cdn.example.com/external.jpg");
    service.deleteIfManaged("foods/system/123/seed.jpg");
    verifyNoInteractions(storageService);

    service.deleteIfManaged(key);
    verify(storageService).delete(key);
  }

  @Test
  void detectsPresignedUrlForSameManagedKeyAndValidatesExternalUrls() {
    String key = "activities/system/badminton/seed.jpg";
    String presigned = "http://localhost:9000/kallo-bucket/" + key + "?X-Amz-Expires=900";

    assertThat(service.isPresignedUrlForKey(presigned, key)).isTrue();
    assertThat(service.isPresignedUrlForKey("https://cdn.example.com/other.jpg", key)).isFalse();

    assertThat(ActivityImageStorageService.normalizeExternalImageUrl(null)).isNull();
    assertThat(ActivityImageStorageService.normalizeExternalImageUrl("  ")).isNull();
    assertThat(ActivityImageStorageService.normalizeExternalImageUrl(" https://cdn.kallo.app/a.jpg "))
        .isEqualTo("https://cdn.kallo.app/a.jpg");

    assertThatThrownBy(
            () -> ActivityImageStorageService.normalizeExternalImageUrl("activities/system/x.jpg"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);
  }
}
