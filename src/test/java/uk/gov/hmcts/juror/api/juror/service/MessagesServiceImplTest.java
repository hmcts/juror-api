package uk.gov.hmcts.juror.api.juror.service;

import com.querydsl.core.types.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.config.NotifyConfigurationProperties;
import uk.gov.hmcts.juror.api.config.NotifyRegionsConfigurationProperties;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.moj.client.contracts.SchedulerServiceClient.Result;
import uk.gov.hmcts.juror.api.moj.domain.CourtRegionMod;
import uk.gov.hmcts.juror.api.moj.domain.RegionNotifyTemplateMod;
import uk.gov.hmcts.juror.api.moj.domain.messages.Message;
import uk.gov.hmcts.juror.api.moj.repository.CourtRegionModRepository;
import uk.gov.hmcts.juror.api.moj.repository.MessageQueries;
import uk.gov.hmcts.juror.api.moj.repository.MessageRepository;
import uk.gov.hmcts.juror.api.moj.repository.RegionNotifyTemplateQueriesMod;
import uk.gov.hmcts.juror.api.moj.repository.RegionNotifyTemplateRepositoryMod;
import uk.gov.hmcts.juror.api.moj.service.AppSettingService;
import uk.gov.service.notify.NotificationClient;
import uk.gov.service.notify.NotificationClientException;
import uk.gov.service.notify.SendEmailResponse;
import uk.gov.service.notify.SendSmsResponse;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.ExcessiveImports"})
class MessagesServiceImplTest {

    private static final String REGION_ID = "3";
    private static final int MESSAGE_ID = 41;
    private static final String TEXT = "Please contact the court about your jury service.";
    private static final String WELSH_SUBJECT = "Neges gan y llys";
    private static final String EMAIL = "juror@example.test";
    private static final String MOBILE = "07700900123";
    private static final UUID RECEIPT = UUID.fromString("bccd534b-ffa7-4fbe-afe3-c992a1c9710e");

    @Mock
    private AppSettingService appSettings;
    @Mock
    private MessageRepository messageRepository;
    @Mock
    private CourtRegionModRepository courtRegionRepository;
    @Mock
    private RegionNotifyTemplateRepositoryMod templateRepository;

    private final CourtLocation court = new CourtLocation();
    private final NotifyRegionsConfigurationProperties notifyRegions = new NotifyRegionsConfigurationProperties();
    private MessagesServiceImpl service;

    @BeforeEach
    void setUp() {
        CourtRegionMod region = new CourtRegionMod();
        region.setRegionId(REGION_ID);
        court.setCourtRegion(region);

        notifyRegions.setRegionkeys(List.of("synthetic-notify-key"));
        when(courtRegionRepository.findAllByOrderByRegionIdAsc()).thenReturn(List.of(region));
        when(appSettings.getWelshTranslation()).thenReturn(WELSH_SUBJECT);
        service = new MessagesServiceImpl(appSettings, messageRepository, courtRegionRepository, templateRepository,
            new NotifyConfigurationProperties(), notifyRegions);
    }

    @Test
    void routesByLanguageAndChannelAndReusesTheTemplatesForMessagesFromTheSameRegion()
        throws NotificationClientException {
        Message englishEmail = message("123456781", "Court message", EMAIL, MOBILE);
        Message welshSms = message("123456782", WELSH_SUBJECT, " ", MOBILE);
        Message englishSms = message("123456783", "Court message", null, MOBILE);
        Message welshEmail = message("123456784", WELSH_SUBJECT, EMAIL, null);
        when(messageRepository.findAll(MessageQueries.messageReadStatus()))
            .thenReturn(List.of(englishEmail, welshSms, englishSms, welshEmail));
        givenTemplates("english-email", "english-sms", "welsh-email", "welsh-sms");

        try (MockedConstruction<NotificationClient> clients = mockConstruction(NotificationClient.class,
            (client, context) -> {
                if (context.getCount() == 1 || context.getCount() == 4) {
                    SendEmailResponse response = mock(SendEmailResponse.class);
                    when(response.getNotificationId()).thenReturn(RECEIPT);
                    when(client.sendEmail(any(), eq(EMAIL), anyMap(), any())).thenReturn(response);
                } else {
                    SendSmsResponse response = mock(SendSmsResponse.class);
                    when(response.getNotificationId()).thenReturn(RECEIPT);
                    when(client.sendSms(any(), eq(MOBILE), anyMap(), any())).thenReturn(response);
                }
            })) {
            Result result = service.process();

            assertThat(result.getStatus()).isEqualTo(Result.Status.SUCCESS);
            assertThat(result.getMetaData()).containsEntry("TOTAL_MESSAGES_TO_SEND", "4")
                .containsEntry("EMAIL_SUCCESS", "2").containsEntry("SMS_SUCCESS", "2");
            List<NotificationClient> sent = clients.constructed();
            assertThat(sent).hasSize(4);
            verify(sent.get(0)).sendEmail("english-email", EMAIL, placeholders(englishEmail), "123456781");
            verify(sent.get(1)).sendSms("welsh-sms", MOBILE, placeholders(welshSms), "123456782");
            verify(sent.get(2)).sendSms("english-sms", MOBILE, placeholders(englishSms), "123456783");
            verify(sent.get(3)).sendEmail("welsh-email", EMAIL, placeholders(welshEmail), "123456784");
        }

        assertThat(List.of(englishEmail, welshSms, englishSms, welshEmail)).allSatisfy(message -> {
            assertThat(message.getMessageRead()).isEqualTo("SN");
            verify(messageRepository).save(message);
        });
        verify(templateRepository, times(4)).findAll(any(Predicate.class));
    }

    @ParameterizedTest
    @CsvSource({"InvalidPhoneError, INVALID_PHONE_COUNT, SUCCESS",
        "InvalidEmailAddressError, INVALID_EMAIL_COUNT, SUCCESS",
        "Notify unavailable, ERROR_COUNT, PARTIAL_SUCCESS"})
    void recordsFailedNotifications(String error, String metric, Result.Status status) {
        Message message = message("123456789", WELSH_SUBJECT, EMAIL, MOBILE);
        when(messageRepository.findAll(MessageQueries.messageReadStatus())).thenReturn(List.of(message));
        givenTemplates("english-email", "english-sms", "welsh-email", "welsh-sms");

        try (MockedConstruction<NotificationClient> clients = mockConstruction(NotificationClient.class,
            (client, context) -> when(client.sendEmail("welsh-email", EMAIL, placeholders(message), "123456789"))
                .thenThrow(new NotificationClientException(error)))) {
            Result result = service.process();

            assertThat(clients.constructed()).hasSize(1);
            assertThat(result.getStatus()).isEqualTo(status);
            assertThat(result.getMetaData()).containsEntry(metric, "1").containsEntry("EMAIL_SUCCESS", "0");
        }
        assertThat(message.getMessageRead()).isEqualTo("NS");
        verify(messageRepository).save(message);
    }

    @ParameterizedTest
    @CsvSource({"true, MISSING_API_KEY_COUNT", "false, MISSING_EMAIL_AND_PHONE"})
    void skipsMessagesThatCannotBeSent(boolean missingKey, String metric) {
        if (missingKey) {
            notifyRegions.setRegionkeys(List.of());
        }
        Message message = message("123456789", "Court message", " ", null);
        when(messageRepository.findAll(MessageQueries.messageReadStatus())).thenReturn(List.of(message));
        givenTemplates("english-email", "english-sms", "welsh-email", "welsh-sms");

        try (MockedConstruction<NotificationClient> clients = mockConstruction(NotificationClient.class)) {
            Result result = service.process();

            assertThat(result.getMetaData()).containsEntry(metric, "1");
            assertThat(clients.constructed()).isEmpty();
        }
        assertThat(message.getMessageRead()).isEqualTo("NS");
        verify(messageRepository).save(message);
    }

    @Test
    void recordsAnInvalidTemplateAsAProcessingError() {
        Message message = message("123456789", "Court message", EMAIL, null);
        when(messageRepository.findAll(MessageQueries.messageReadStatus())).thenReturn(List.of(message));
        givenTemplates("", "english-sms", "welsh-email", "welsh-sms");

        try (MockedConstruction<NotificationClient> clients = mockConstruction(NotificationClient.class)) {
            Result result = service.process();

            assertThat(clients.constructed()).hasSize(1);
            assertThat(result.getStatus()).isEqualTo(Result.Status.PARTIAL_SUCCESS);
            assertThat(result.getMetaData()).containsEntry("ERROR_COUNT", "1").containsEntry("EMAIL_SUCCESS", "0");
        }
        assertThat(message.getMessageRead()).isEqualTo("NS");
        verify(messageRepository).save(message);
    }

    private Message message(String jurorNumber, String subject, String email, String phone) {
        return Message.builder().jurorNumber(jurorNumber).messageId(MESSAGE_ID).locationCode(court)
            .messageText(TEXT).subject(subject).email(email).phone(phone).build();
    }

    private void givenTemplates(String englishEmail, String englishSms, String welshEmail, String welshSms) {
        when(templateRepository.findAll(RegionNotifyTemplateQueriesMod.regionNotifyTemplateByIdAndEmail(
            REGION_ID, MESSAGE_ID))).thenReturn(List.of(template(englishEmail)));
        when(templateRepository.findAll(RegionNotifyTemplateQueriesMod.regionNotifyTemplateByIdAndSms(
            REGION_ID, MESSAGE_ID))).thenReturn(List.of(template(englishSms)));
        when(templateRepository.findAll(RegionNotifyTemplateQueriesMod.regionNotifyTemplateByIdAndEmailWelsh(
            REGION_ID, MESSAGE_ID))).thenReturn(List.of(template(welshEmail)));
        when(templateRepository.findAll(RegionNotifyTemplateQueriesMod.regionNotifyTemplateByIdAndSmsWelsh(
            REGION_ID, MESSAGE_ID))).thenReturn(List.of(template(welshSms)));
    }

    private static RegionNotifyTemplateMod template(String id) {
        RegionNotifyTemplateMod template = new RegionNotifyTemplateMod();
        template.setNotifyTemplateId(id);
        return template;
    }

    private static Map<String, String> placeholders(Message message) {
        return Map.of("MESSAGETEXT", TEXT, "JURORNUMBER", message.getJurorNumber());
    }
}
