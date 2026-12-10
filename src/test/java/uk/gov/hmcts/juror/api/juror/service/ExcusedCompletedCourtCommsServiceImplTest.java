package uk.gov.hmcts.juror.api.juror.service;

import com.querydsl.core.types.Predicate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionSystemException;
import uk.gov.hmcts.juror.api.config.NotifyConfigurationProperties;
import uk.gov.hmcts.juror.api.config.NotifyRegionsConfigurationProperties;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.moj.client.contracts.SchedulerServiceClient.Result;
import uk.gov.hmcts.juror.api.moj.domain.CourtRegionMod;
import uk.gov.hmcts.juror.api.moj.domain.Juror;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.PoolRequest;
import uk.gov.hmcts.juror.api.moj.domain.RegionNotifyTemplateMod;
import uk.gov.hmcts.juror.api.moj.repository.CourtRegionModRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorPoolRepository;
import uk.gov.hmcts.juror.api.moj.repository.RegionNotifyTemplateRepositoryMod;
import uk.gov.service.notify.NotificationClient;
import uk.gov.service.notify.NotificationClientException;
import uk.gov.service.notify.SendEmailResponse;
import uk.gov.service.notify.SendSmsResponse;

import java.net.InetSocketAddress;
import java.net.Proxy;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.juror.api.moj.repository.JurorPoolQueries.recordsForExcusalComms;
import static uk.gov.hmcts.juror.api.moj.repository.JurorPoolQueries.recordsForServiceCompletedComms;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.ExcessiveImports"})
class ExcusedCompletedCourtCommsServiceImplTest {

    private static final String JUROR_NUMBER = "123456789";
    private static final String LOCATION_CODE = "415";
    private static final String REGION_ID = "3";
    private static final String EMAIL = "juror@example.test";
    private static final String MOBILE = "07700900123";
    private static final String TEMPLATE_ID = "court-template";
    private static final UUID NOTIFICATION_ID = UUID.fromString("0a8ec4c1-9709-4ee1-bec9-3260c21a16dd");

    @Mock
    private JurorPoolRepository jurorPoolRepository;
    @Mock
    private CourtRegionModRepository courtRegionRepository;
    @Mock
    private RegionNotifyTemplateRepositoryMod templateRepository;

    private final CourtRegionMod region = new CourtRegionMod();
    private final NotifyConfigurationProperties notify = new NotifyConfigurationProperties();
    private final NotifyRegionsConfigurationProperties notifyRegions = new NotifyRegionsConfigurationProperties();
    private ExcusedCompletedCourtCommsServiceImpl service;

    @BeforeEach
    void setUp() {
        region.setRegionId(REGION_ID);
        when(courtRegionRepository.findAllByOrderByRegionIdAsc()).thenReturn(List.of(region));
        notifyRegions.setRegionkeys(List.of("synthetic-notify-key"));
        service = new ExcusedCompletedCourtCommsServiceImpl(
            jurorPoolRepository, courtRegionRepository, notify, notifyRegions, templateRepository);
    }

    @ParameterizedTest
    @CsvSource({
        "false, true, false",
        "true, true, true",
        "false, false, true",
        "true, false, false"
    })
    void sendsBothNotificationTypesAndRecordsDelivery(boolean welsh, boolean email, boolean primaryMobile)
        throws NotificationClientException {
        JurorPool excused = pool(welsh, email ? EMAIL : null, primaryMobile);
        JurorPool completed = pool(welsh, email ? EMAIL : null, primaryMobile);
        givenQueuedPools(excused, completed);
        givenTemplate();
        NotifyConfigurationProperties.Proxy proxy = new NotifyConfigurationProperties.Proxy();
        proxy.setEnabled(true);
        proxy.setType(Proxy.Type.HTTP);
        proxy.setHost("localhost");
        proxy.setPort("8080");
        notify.setProxy(proxy);

        try (MockedConstruction<NotificationClient> clients = mockConstruction(NotificationClient.class,
            (client, context) -> {
                assertThat(context.arguments()).isEqualTo(List.of("synthetic-notify-key",
                    new Proxy(Proxy.Type.HTTP, new InetSocketAddress("localhost", 8080))));
                if (email) {
                    SendEmailResponse response = mock(SendEmailResponse.class);
                    when(response.getNotificationId()).thenReturn(NOTIFICATION_ID);
                    when(client.sendEmail(eq(TEMPLATE_ID), eq(EMAIL), anyMap(), eq(JUROR_NUMBER)))
                        .thenReturn(response);
                } else {
                    SendSmsResponse response = mock(SendSmsResponse.class);
                    when(response.getNotificationId()).thenReturn(NOTIFICATION_ID);
                    when(client.sendSms(eq(TEMPLATE_ID), eq(MOBILE), anyMap(), eq(JUROR_NUMBER)))
                        .thenReturn(response);
                }
            })) {
            Result result = service.process();

            assertThat(result.getStatus()).isEqualTo(Result.Status.SUCCESS);
            assertThat(result.getMetaData())
                .containsEntry("EXCUSAL_SUCCESS_COUNT", "1")
                .containsEntry("COMPLETED_SUCCESS_COUNT", "1");
            assertThat(clients.constructed()).hasSize(2);
            NotificationClient completedClient = clients.constructed().getLast();
            if (email) {
                verify(completedClient).sendEmail(TEMPLATE_ID, EMAIL,
                    Map.of("JURORNUMBER", JUROR_NUMBER, "lOCATIONCODE", LOCATION_CODE), JUROR_NUMBER);
            } else {
                verify(completedClient).sendSms(TEMPLATE_ID, MOBILE,
                    Map.of("lOCATIONCODE", LOCATION_CODE), JUROR_NUMBER);
            }
        }

        assertThat(excused.getJuror().getServiceCompCommsStatus()).isEqualTo("SENTNOTIFY");
        assertThat(completed.getJuror().getServiceCompCommsStatus()).isEqualTo("SENTNOTIFY");
        verify(jurorPoolRepository).save(same(excused));
        verify(jurorPoolRepository).save(same(completed));
    }

    @ParameterizedTest
    @CsvSource({
        "InvalidPhoneError, INVALID_PHONE_COUNT, SUCCESS",
        "InvalidEmailAddressError, INVALID_EMAIL_COUNT, SUCCESS",
        "Notify unavailable, ERROR_COUNT, PARTIAL_SUCCESS"
    })
    void reportsDeliveryFailures(String failureText, String metric, Result.Status expectedStatus) {
        JurorPool excused = pool(false, EMAIL, false);
        JurorPool completed = pool(false, EMAIL, false);
        givenQueuedPools(excused, completed);
        givenTemplate();

        try (MockedConstruction<NotificationClient> clients = mockConstruction(NotificationClient.class,
            (client, context) -> when(client.sendEmail(eq(TEMPLATE_ID), eq(EMAIL), anyMap(), eq(JUROR_NUMBER)))
                .thenThrow(new NotificationClientException(failureText)))) {
            Result result = service.process();

            assertThat(clients.constructed()).hasSize(2);
            assertThat(result.getStatus()).isEqualTo(expectedStatus);
            assertThat(result.getMetaData())
                .containsEntry("EXCUSAL_" + metric, "1")
                .containsEntry("COMPLETED_" + metric, "1");
        }

        assertThat(excused.getJuror().getServiceCompCommsStatus()).isEqualTo("NOTSENT");
        assertThat(completed.getJuror().getServiceCompCommsStatus()).isEqualTo("NOTSENT");
    }

    @Test
    void clearsPlaceholderEmailAndCountsMissingContactDetails() {
        JurorPool excused = pool(false, "-", false);
        JurorPool completed = pool(false, "-", false);
        excused.getJuror().setAltPhoneNumber(null);
        completed.getJuror().setAltPhoneNumber(null);
        givenQueuedPools(excused, completed);
        when(jurorPoolRepository.save(any(JurorPool.class))).thenThrow(
            new TransactionSystemException("save failed", new IllegalStateException("database unavailable")));

        try (MockedConstruction<NotificationClient> clients = mockConstruction(NotificationClient.class)) {
            Result result = service.process();

            assertThat(result.getStatus()).isEqualTo(Result.Status.SUCCESS);
            assertThat(result.getMetaData())
                .containsEntry("EXCUSAL_MISSING_EMAIL_PHONE", "1")
                .containsEntry("COMPLETED_MISSING_EMAIL_PHONE", "1");
            clients.constructed().forEach(Mockito::verifyNoInteractions);
        }

        assertThat(excused.getJuror().getEmail()).isNull();
        assertThat(completed.getJuror().getEmail()).isNull();
        verifyNoInteractions(templateRepository);
    }

    @Test
    void marksBothRecordsUnsentWhenTheRegionHasNoNotifyKey() {
        notifyRegions.setRegionkeys(List.of());
        JurorPool excused = pool(false, EMAIL, false);
        JurorPool completed = pool(false, EMAIL, false);
        givenQueuedPools(excused, completed);

        try (MockedConstruction<NotificationClient> clients = mockConstruction(NotificationClient.class)) {
            Result result = service.process();

            assertThat(result.getMetaData())
                .containsEntry("EXCUSAL_SUCCESS_COUNT", "0")
                .containsEntry("COMPLETED_SUCCESS_COUNT", "0");
            assertThat(clients.constructed()).isEmpty();
        }

        assertThat(excused.getJuror().getServiceCompCommsStatus()).isEqualTo("NOTSENT");
        assertThat(completed.getJuror().getServiceCompCommsStatus()).isEqualTo("NOTSENT");
        verifyNoInteractions(templateRepository);
    }

    @Test
    void countsNotificationsWithoutAReceiptAsErrors() {
        givenQueuedPools(pool(false, EMAIL, false), pool(false, EMAIL, false));
        givenTemplate();

        try (MockedConstruction<NotificationClient> clients = mockConstruction(NotificationClient.class,
            (client, context) -> when(client.sendEmail(eq(TEMPLATE_ID), eq(EMAIL), anyMap(), eq(JUROR_NUMBER)))
                .thenReturn(mock(SendEmailResponse.class)))) {
            Result result = service.process();

            assertThat(clients.constructed()).hasSize(2);
            assertThat(result.getStatus()).isEqualTo(Result.Status.PARTIAL_SUCCESS);
            assertThat(result.getMetaData())
                .containsEntry("EXCUSAL_ERROR_COUNT", "1")
                .containsEntry("COMPLETED_ERROR_COUNT", "1");
        }
    }

    private void givenQueuedPools(JurorPool excused, JurorPool completed) {
        when(jurorPoolRepository.findAll(recordsForExcusalComms())).thenReturn(List.of(excused));
        when(jurorPoolRepository.findAll(recordsForServiceCompletedComms())).thenReturn(List.of(completed));
    }

    private void givenTemplate() {
        RegionNotifyTemplateMod template = new RegionNotifyTemplateMod();
        template.setNotifyTemplateId(TEMPLATE_ID);
        when(templateRepository.findAll(any(Predicate.class))).thenReturn(List.of(template));
    }

    private JurorPool pool(boolean welsh, String email, boolean primaryMobile) {
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR_NUMBER);
        juror.setFirstName("Sample");
        juror.setLastName("Juror");
        juror.setWelsh(welsh);
        juror.setEmail(email);
        ReflectionTestUtils.setField(juror, "phoneNumberCombined", primaryMobile ? MOBILE : "02079460999");
        juror.setAltPhoneNumber(primaryMobile ? null : MOBILE);

        CourtLocation court = new CourtLocation();
        court.setLocCode(LOCATION_CODE);
        court.setLocCourtName("Example Crown Court");
        court.setAddress1("Example Street");
        court.setLocPhone("02079460999");
        court.setCourtRegion(region);

        PoolRequest poolRequest = new PoolRequest();
        poolRequest.setCourtLocation(court);

        JurorPool jurorPool = new JurorPool();
        jurorPool.setJuror(juror);
        jurorPool.setPool(poolRequest);
        return jurorPool;
    }
}
