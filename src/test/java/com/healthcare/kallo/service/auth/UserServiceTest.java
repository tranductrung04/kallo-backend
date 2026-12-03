package com.healthcare.kallo.service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.config.StorageProperties;
import com.healthcare.kallo.dto.request.auth.DeleteAccountRequest;
import com.healthcare.kallo.dto.request.auth.UpdateUserRequest;
import com.healthcare.kallo.model.auth.User;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import com.healthcare.kallo.repository.auth.UserRepository;
import com.healthcare.kallo.repository.act.WeightLogRepository;
import com.healthcare.kallo.service.auth.impl.UserServiceImpl;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {
  @Mock UserRepository users;
  @Mock WeightLogRepository weightLogs;
  @Mock
  StorageService storage;
  @Mock PasswordEncoder passwordEncoder;
  @Mock
  GoogleTokenVerifier googleTokenVerifier;

  private UserServiceImpl service;
  private User user;

  @BeforeEach
  void setUp() {
    service =
        new UserServiceImpl(
            users,
            weightLogs,
            storage,
            new StorageProperties(
                "http://minio:9000",
                "access",
                "secret",
                "kallo",
                "http://localhost:9000",
                Duration.ofMinutes(15)),
            passwordEncoder,
            googleTokenVerifier);
    user = new User();
    user.setId(UUID.randomUUID());
    user.setEmail("user@example.com");
    user.setDisplayName("User");
    user.setTimezone("Asia/Ho_Chi_Minh");
    user.setRole(Role.USER);
    user.setEmailVerified(true);
    user.setPasswordHash("hash");
    lenient().when(users.findById(user.getId())).thenReturn(Optional.of(user));
  }

  @Test
  void updatesProfileWithValidTimezone() {
    doAnswer(
            invocation -> {
              user.setDisplayName("Updated");
              user.setTimezone("Europe/Paris");
              return 1;
            })
        .when(users)
        .updateProfile(eq(user.getId()), eq("Updated"), eq("Europe/Paris"), any());
    var result =
        service.updateMe(user.getId(), new UpdateUserRequest(" Updated ", "Europe/Paris"));

    assertThat(result.displayName()).isEqualTo("Updated");
    assertThat(result.timezone()).isEqualTo("Europe/Paris");
    verify(users).updateProfile(eq(user.getId()), eq("Updated"), eq("Europe/Paris"), any());
  }

  @Test
  void rejectsAvatarWithInvalidMagicBytes() {
    var file = new MockMultipartFile("file", "avatar.jpg", "image/jpeg", new byte[] {1, 2, 3});

    assertThatThrownBy(() -> service.updateAvatar(user.getId(), file))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Invalid file");
    verifyNoInteractions(storage);
  }

  @Test
  void rejectsCorruptImageWithValidJpegMagicBytes() {
    var file =
        new MockMultipartFile(
            "file", "avatar.jpg", "image/jpeg", new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff});

    assertThatThrownBy(() -> service.updateAvatar(user.getId(), file))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Invalid file");
    verifyNoInteractions(storage);
  }

  @Test
  void doesNotUploadAvatarWhenUserDoesNotExist() throws Exception {
    UUID unknownId = UUID.randomUUID();
    when(users.findById(unknownId)).thenReturn(Optional.empty());
    var file = new MockMultipartFile("file", "avatar.jpg", "image/jpeg", jpegBytes(100, 100));

    assertThatThrownBy(() -> service.updateAvatar(unknownId, file))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Authentication required");
    verifyNoInteractions(storage);
  }

  @Test
  void uploadsValidJpegAndReturnsPresignedUrl() throws Exception {
    var file = new MockMultipartFile("file", "avatar.png", "image/png", jpegBytes(200, 200));
    when(storage.presignedUrl(anyString(), any())).thenReturn("http://localhost:9000/avatar");
    when(users.updateAvatarKey(eq(user.getId()), anyString(), any())).thenReturn(1);
    user.setAvatarUrl("avatars/" + user.getId() + "/old.jpg");

    var result = service.updateAvatar(user.getId(), file);

    assertThat(result.avatarUrl()).isEqualTo("http://localhost:9000/avatar");
    verify(storage).upload(anyString(), any(), anyLong(), eq("image/jpeg"));
    verify(users).updateAvatarKey(eq(user.getId()), anyString(), any());
    verify(storage).delete("avatars/" + user.getId() + "/old.jpg");
  }

  @Test
  void resizesOversizedAvatarAndStripsExifMetadata() throws Exception {
    byte[] rawWithExif = injectFakeExifSegment(jpegBytes(1200, 800));
    var file = new MockMultipartFile("file", "avatar.jpg", "image/jpeg", rawWithExif);
    when(storage.presignedUrl(anyString(), any())).thenReturn("http://localhost:9000/avatar");
    when(users.updateAvatarKey(eq(user.getId()), anyString(), any())).thenReturn(1);

    final byte[][] uploadedBytes = new byte[1][];
    doAnswer(
            invocation -> {
              InputStream in = invocation.getArgument(1);
              uploadedBytes[0] = in.readAllBytes();
              return null;
            })
        .when(storage)
        .upload(anyString(), any(), anyLong(), eq("image/jpeg"));

    service.updateAvatar(user.getId(), file);

    assertThat(uploadedBytes[0]).isNotNull();
    BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(uploadedBytes[0]));
    assertThat(decoded).isNotNull();
    assertThat(decoded.getWidth()).isEqualTo(512);
    assertThat(decoded.getHeight()).isEqualTo(341);
    assertThat(new String(uploadedBytes[0], java.nio.charset.StandardCharsets.ISO_8859_1))
        .doesNotContain("FAKE-GPS-EXIF");
  }

  @Test
  void keepsNewAvatarWhenOldObjectDeletionFails() throws Exception {
    var file = new MockMultipartFile("file", "avatar.jpg", "image/jpeg", jpegBytes(100, 100));
    when(storage.presignedUrl(anyString(), any())).thenReturn("http://localhost:9000/avatar");
    when(users.updateAvatarKey(eq(user.getId()), anyString(), any())).thenReturn(1);
    user.setAvatarUrl("avatars/" + user.getId() + "/old.jpg");
    doThrow(new IllegalStateException("storage unavailable"))
        .when(storage)
        .delete("avatars/" + user.getId() + "/old.jpg");

    var result = service.updateAvatar(user.getId(), file);

    assertThat(result.avatarUrl()).isEqualTo("http://localhost:9000/avatar");
    verify(users).updateAvatarKey(eq(user.getId()), anyString(), any());
  }

  @Test
  void cleansUpUploadedOrphanWhenDatabaseUpdateAffectsNoUser() throws Exception {
    var file = new MockMultipartFile("file", "avatar.jpg", "image/jpeg", jpegBytes(100, 100));
    when(users.updateAvatarKey(eq(user.getId()), anyString(), any())).thenReturn(0);
    ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);

    assertThatThrownBy(() -> service.updateAvatar(user.getId(), file))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Authentication required");
    verify(storage).upload(keyCaptor.capture(), any(), anyLong(), eq("image/jpeg"));
    verify(storage).delete(keyCaptor.getValue());
  }

  @Test
  void cleansUpUploadedOrphanWhenDatabaseUpdateThrows() throws Exception {
    var file = new MockMultipartFile("file", "avatar.jpg", "image/jpeg", jpegBytes(100, 100));
    when(users.updateAvatarKey(eq(user.getId()), anyString(), any()))
        .thenThrow(new IllegalStateException("db down"));
    ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);

    assertThatThrownBy(() -> service.updateAvatar(user.getId(), file))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("db down");
    verify(storage).upload(keyCaptor.capture(), any(), anyLong(), eq("image/jpeg"));
    verify(storage).delete(keyCaptor.getValue());
  }

  @Test
  void getMeReturnsNullAvatarUrlWhenStoredKeyIsBlank() {
    user.setAvatarUrl("   ");

    var profile = service.getMe(user.getId());

    assertThat(profile.avatarUrl()).isNull();
    verifyNoInteractions(storage);
  }

  @Test
  void rejectsAvatarOverTwoMegabytes() {
    var file =
        new MockMultipartFile(
            "file", "avatar.jpg", "image/jpeg", new byte[(2 * 1024 * 1024) + 1]);

    assertThatThrownBy(() -> service.updateAvatar(user.getId(), file))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("too large");
    verifyNoInteractions(storage);
  }

  @Test
  void deletesAccountAndCleansAllAvatarObjectsEvenWhenStorageFails() {
    when(passwordEncoder.matches("Password1", "hash")).thenReturn(true);
    doThrow(new IllegalStateException("storage unavailable"))
        .when(storage)
        .deletePrefix("avatars/" + user.getId() + "/");

    service.deleteAccount(user.getId(), new DeleteAccountRequest("Password1", null));

    verify(storage).deletePrefix("avatars/" + user.getId() + "/");
    verify(users).delete(user);
  }

  @Test
  void rejectsAccountDeletionWithWrongPassword() {
    when(passwordEncoder.matches("WrongPassword1", "hash")).thenReturn(false);

    assertThatThrownBy(
            () -> service.deleteAccount(user.getId(), new DeleteAccountRequest("WrongPassword1", null)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("confirmation is invalid");
    verify(users, never()).delete(user);
  }

  @Test
  void deletesGoogleAccountWithFreshMatchingToken() {
    user.setPasswordHash(null);
    user.setGoogleSub("google-sub");
    when(googleTokenVerifier.verifyFresh("fresh-token"))
        .thenReturn(new GoogleTokenVerifier.GoogleClaims("google-sub", "user@example.com", "User", null));

    service.deleteAccount(user.getId(), new DeleteAccountRequest(null, "fresh-token"));

    verify(googleTokenVerifier).verifyFresh("fresh-token");
    verify(storage).deletePrefix("avatars/" + user.getId() + "/");
    verify(users).delete(user);
  }

  @Test
  void googleAccountDeletionRequiresFreshGoogleToken() {
    user.setPasswordHash(null);
    user.setGoogleSub("google-sub");
    when(googleTokenVerifier.verifyFresh("old-token"))
        .thenThrow(new BusinessException(com.healthcare.kallo.common.ErrorCode.GOOGLE_TOKEN_INVALID));

    assertThatThrownBy(
            () -> service.deleteAccount(user.getId(), new DeleteAccountRequest(null, "old-token")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Google token is invalid");
    verify(users, never()).delete(user);
  }

  @Test
  void rejectsDeletionOfLastActiveAdmin() {
    user.setRole(Role.ADMIN);
    user.setStatus(UserStatus.ACTIVE);
    user.setEmailVerified(true);
    when(passwordEncoder.matches("Password1", "hash")).thenReturn(true);
    when(users.findActiveAdminIdsForUpdate()).thenReturn(java.util.List.of(user.getId()));

    assertThatThrownBy(
            () -> service.deleteAccount(user.getId(), new DeleteAccountRequest("Password1", null)))
        .isInstanceOf(BusinessException.class)
        .extracting(e -> ((BusinessException) e).getErrorCode())
        .isEqualTo(com.healthcare.kallo.common.ErrorCode.LAST_ADMIN);
    verify(users, never()).delete(user);
  }

  @Test
  void allowsAdminDeletionWhenAnotherActiveAdminExists() {
    user.setRole(Role.ADMIN);
    user.setStatus(UserStatus.ACTIVE);
    user.setEmailVerified(true);
    when(passwordEncoder.matches("Password1", "hash")).thenReturn(true);
    when(users.findActiveAdminIdsForUpdate())
        .thenReturn(java.util.List.of(user.getId(), UUID.randomUUID()));

    service.deleteAccount(user.getId(), new DeleteAccountRequest("Password1", null));

    verify(users).delete(user);
  }

  private static byte[] jpegBytes(int width, int height) throws Exception {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    g.setColor(Color.BLUE);
    g.fillRect(0, 0, width, height);
    g.dispose();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpg", out);
    return out.toByteArray();
  }

  private static byte[] injectFakeExifSegment(byte[] jpeg) {
    byte[] payload = "Exif\0\0FAKE-GPS-EXIF".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
    int segmentLength = payload.length + 2;
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    // SOI marker (FF D8)
    out.write(jpeg, 0, 2);
    // APP1 EXIF marker (FF E1)
    out.write(0xFF);
    out.write(0xE1);
    out.write((segmentLength >> 8) & 0xFF);
    out.write(segmentLength & 0xFF);
    out.write(payload, 0, payload.length);
    // Remaining JPEG bytes
    out.write(jpeg, 2, jpeg.length - 2);
    return out.toByteArray();
  }
}
