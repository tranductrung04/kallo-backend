package com.healthcare.kallo.service.auth.impl;

import com.healthcare.kallo.config.StorageProperties;
import com.healthcare.kallo.service.auth.StorageService;
import io.minio.*;
import io.minio.http.Method;
import io.minio.messages.Item;
import java.io.InputStream;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Qualifier;

@Service
public class MinioStorageService implements StorageService {
  private final MinioClient client;
  private final MinioClient presigningClient;
  private final StorageProperties properties;
  private volatile boolean bucketVerified;

  public MinioStorageService(
      @Qualifier("storageClient") MinioClient client,
      @Qualifier("presigningClient") MinioClient presigningClient,
      StorageProperties properties) {
    this.client = client;
    this.presigningClient = presigningClient;
    this.properties = properties;
  }

  @Override
  public void upload(String objectKey, InputStream content, long size, String contentType) {
    try {
      ensureBucketExists();
      client.putObject(
          PutObjectArgs.builder()
              .bucket(properties.bucket())
              .object(objectKey)
              .stream(content, size, -1)
              .contentType(contentType)
              .build());
    } catch (Exception e) {
      throw new IllegalStateException("Unable to upload object", e);
    }
  }

  private void ensureBucketExists() throws Exception {
    if (bucketVerified) {
      return;
    }
    synchronized (this) {
      if (bucketVerified) {
        return;
      }
      boolean bucketExists =
          client.bucketExists(
              BucketExistsArgs.builder().bucket(properties.bucket()).build());
      if (!bucketExists) {
        client.makeBucket(MakeBucketArgs.builder().bucket(properties.bucket()).build());
      }
      bucketVerified = true;
    }
  }

  @Override
  public void copy(String sourceObjectKey, String targetObjectKey) {
    try {
      client.copyObject(
          CopyObjectArgs.builder()
              .bucket(properties.bucket())
              .object(targetObjectKey)
              .source(
                  CopySource.builder()
                      .bucket(properties.bucket())
                      .object(sourceObjectKey)
                      .build())
              .build());
    } catch (Exception e) {
      throw new IllegalStateException("Unable to copy object", e);
    }
  }

  @Override
  public void delete(String objectKey) {
    if (isExternalUrl(objectKey)) {
      return;
    }
    try {
      client.removeObject(
          RemoveObjectArgs.builder().bucket(properties.bucket()).object(objectKey).build());
    } catch (Exception e) {
      throw new IllegalStateException("Unable to delete object", e);
    }
  }

  @Override
  public void deletePrefix(String prefix) {
    try {
      Iterable<Result<Item>> objects =
          client.listObjects(
              ListObjectsArgs.builder()
                  .bucket(properties.bucket())
                  .prefix(prefix)
                  .recursive(true)
                  .build());
      for (Result<Item> result : objects) {
        client.removeObject(
            RemoveObjectArgs.builder()
                .bucket(properties.bucket())
                .object(result.get().objectName())
                .build());
      }
    } catch (Exception e) {
      throw new IllegalStateException("Unable to delete objects", e);
    }
  }

  @Override
  public String presignedUrl(String objectKey, Duration expiration) {
    if (isExternalUrl(objectKey)) {
      return objectKey;
    }
    try {
      return presigningClient.getPresignedObjectUrl(
          GetPresignedObjectUrlArgs.builder()
              .method(Method.GET)
              .bucket(properties.bucket())
              .object(objectKey)
              .expiry((int) Math.min(expiration.toSeconds(), 7 * 24 * 60 * 60), TimeUnit.SECONDS)
              .build());
    } catch (Exception e) {
      throw new IllegalStateException("Unable to create object URL", e);
    }
  }

  private boolean isExternalUrl(String objectKey) {
    return objectKey != null
        && (objectKey.startsWith("https://") || objectKey.startsWith("http://"));
  }
}
