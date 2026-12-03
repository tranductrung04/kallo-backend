package com.healthcare.kallo.service.auth.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.healthcare.kallo.config.StorageProperties;
import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MinioStorageServiceTest {

  @Mock MinioClient storageClient;
  @Mock MinioClient presigningClient;

  @Test
  void checksBucketOnlyOnceAcrossMultipleUploads() throws Exception {
    when(storageClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);
    StorageProperties props =
        new StorageProperties(
            "http://minio:9000",
            "access",
            "secret",
            "kallo",
            "http://localhost:9000",
            Duration.ofMinutes(15),
            "ap-southeast-1");
    MinioStorageService service = new MinioStorageService(storageClient, presigningClient, props);

    service.upload("avatars/1.jpg", new ByteArrayInputStream(new byte[] {1, 2}), 2, "image/jpeg");
    service.upload("avatars/2.jpg", new ByteArrayInputStream(new byte[] {3, 4}), 2, "image/jpeg");

    verify(storageClient, times(1)).bucketExists(any(BucketExistsArgs.class));
    verify(storageClient, never()).makeBucket(any(MakeBucketArgs.class));
    verify(storageClient, times(2)).putObject(any(PutObjectArgs.class));
    assertThat(props.region()).isEqualTo("ap-southeast-1");
  }

  @Test
  void createsBucketOnceWhenMissing() throws Exception {
    when(storageClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);
    StorageProperties props =
        new StorageProperties(
            "http://minio:9000",
            "access",
            "secret",
            "kallo",
            "http://localhost:9000",
            Duration.ofMinutes(15),
            "  ");
    MinioStorageService service = new MinioStorageService(storageClient, presigningClient, props);

    service.upload("avatars/1.jpg", new ByteArrayInputStream(new byte[] {1}), 1, "image/jpeg");
    service.upload("avatars/2.jpg", new ByteArrayInputStream(new byte[] {2}), 1, "image/jpeg");

    verify(storageClient, times(1)).bucketExists(any(BucketExistsArgs.class));
    verify(storageClient, times(1)).makeBucket(any(MakeBucketArgs.class));
    verify(storageClient, times(2)).putObject(any(PutObjectArgs.class));
    assertThat(props.region()).isEqualTo(StorageProperties.DEFAULT_REGION);
  }
}
