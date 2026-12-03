package com.healthcare.kallo.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("app.storage")
@Validated
public record StorageProperties(
    String endpoint,
    String accessKey,
    String secretKey,
    String bucket,
    String publicEndpoint,
    Duration presignedUrlExpiration,
    String region) {

  public static final String DEFAULT_REGION = "us-east-1";

  @ConstructorBinding
  public StorageProperties {
    if (region == null || region.isBlank()) {
      region = DEFAULT_REGION;
    }
  }

  public StorageProperties(
      String endpoint,
      String accessKey,
      String secretKey,
      String bucket,
      String publicEndpoint,
      Duration presignedUrlExpiration) {
    this(endpoint, accessKey, secretKey, bucket, publicEndpoint, presignedUrlExpiration, DEFAULT_REGION);
  }
}
