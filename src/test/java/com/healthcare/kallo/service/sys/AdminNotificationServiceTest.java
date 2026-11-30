package com.healthcare.kallo.service.sys;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.healthcare.kallo.common.BusinessException;
import com.healthcare.kallo.common.ErrorCode;
import com.healthcare.kallo.config.AdminNotificationProperties;
import com.healthcare.kallo.dto.request.sys.CreateNotificationCampaignRequest;
import com.healthcare.kallo.dto.request.sys.NotificationVersionedReasonRequest;
import com.healthcare.kallo.dto.request.sys.ScheduleNotificationCampaignRequest;
import com.healthcare.kallo.model.sys.NotificationCampaign;
import com.healthcare.kallo.model.sys.enums.CampaignSendMode;
import com.healthcare.kallo.model.sys.enums.NotificationCampaignStatus;
import com.healthcare.kallo.model.sys.enums.NotificationType;
import com.healthcare.kallo.repository.sys.NotificationCampaignRepository;
import com.healthcare.kallo.repository.sys.NotificationRepository;
import com.healthcare.kallo.service.admin.AdminAuditService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSource;

class AdminNotificationServiceTest {
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-11-30T10:00:00Z"), ZoneOffset.UTC);

  @Test
  void rejectsHealthPlaceholdersAndInterpolatesSafeVariables() {
    assertThatThrownBy(
            () -> AdminNotificationSupport.requireText("Cân nặng {{weight}}", "bodyVi", 1, 1000))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.VALIDATION_ERROR);

    String rendered =
        AdminNotificationSupport.renderText(
            "Chào {{displayName}}, sự kiện {{event}} đã bắt đầu!",
            Map.of("event", "Tết Xanh"),
            "An",
            200);
    assertThat(rendered).isEqualTo("Chào An, sự kiện Tết Xanh đã bắt đầu!");
  }

  @Test
  void messageFactorySupportsCustomSystemNotificationParams() {
    MessageSource messageSource = mock(MessageSource.class);
    DefaultNotificationMessageFactory factory = new DefaultNotificationMessageFactory(messageSource);
    NotificationContent content =
        factory.render(
            NotificationType.SYSTEM,
            Locale.forLanguageTag("vi"),
            Map.of("title", "Bảo trì", "body", "Hệ thống bảo trì lúc 23h"));
    assertThat(content.title()).isEqualTo("Bảo trì");
    assertThat(content.body()).isEqualTo("Hệ thống bảo trì lúc 23h");
  }

  @Test
  void blocksSendAndScheduleWhenBroadcastDisabledAndAllowsDraft() {
    NotificationCampaignRepository campaigns = mock(NotificationCampaignRepository.class);
    NotificationRepository notifications = mock(NotificationRepository.class);
    AdminNotificationTemplateService templateService = mock(AdminNotificationTemplateService.class);
    AdminNotificationAudienceService audienceService = mock(AdminNotificationAudienceService.class);
    NotificationCampaignDispatcher dispatcher = mock(NotificationCampaignDispatcher.class);
    AdminAuditService auditService = mock(AdminAuditService.class);
    AdminNotificationProperties props =
        new AdminNotificationProperties(false, 500, 50, Duration.ofSeconds(15));

    AdminNotificationCampaignService service =
        new AdminNotificationCampaignService(
            campaigns,
            notifications,
            templateService,
            audienceService,
            dispatcher,
            auditService,
            props,
            FIXED_CLOCK);

    UUID actorId = UUID.randomUUID();
    CreateNotificationCampaignRequest sendNow =
        new CreateNotificationCampaignRequest(
            UUID.randomUUID(),
            "Broadcast disabled test",
            CampaignSendMode.SEND_NOW,
            null,
            null,
            null,
            "Tiêu đề",
            "Nội dung",
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            true,
            "Gửi thử khi cờ tắt");

    assertThatThrownBy(() -> service.create(actorId, sendNow, "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.ADMIN_BROADCAST_DISABLED);

    UUID campaignId = UUID.randomUUID();
    NotificationCampaign existing = new NotificationCampaign();
    existing.setId(campaignId);
    existing.setStatus(NotificationCampaignStatus.DRAFT);
    existing.setVersion(0);
    when(campaigns.findById(campaignId)).thenReturn(Optional.of(existing));

    assertThatThrownBy(
            () ->
                service.schedule(
                    actorId,
                    campaignId,
                    new ScheduleNotificationCampaignRequest(
                        0, Instant.parse("2026-12-01T10:00:00Z"), "Lên lịch khi cờ tắt"),
                    "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.ADMIN_BROADCAST_DISABLED);

    existing.setStatus(NotificationCampaignStatus.COMPLETED);
    assertThatThrownBy(
            () ->
                service.cancel(
                    actorId,
                    campaignId,
                    new NotificationVersionedReasonRequest(0, "Hủy chiến dịch đã xong"),
                    "127.0.0.1"))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.CAMPAIGN_NOT_CANCELLABLE);

    verify(dispatcher, never()).processClaimedAsync(any());
  }
}
