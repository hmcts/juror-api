package uk.gov.hmcts.juror.api.jurorer.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.juror.notify.EmailNotification;
import uk.gov.hmcts.juror.api.juror.notify.NotifyAdapter;
import uk.gov.hmcts.juror.api.juror.notify.NotifyApiException;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaNotificationRequestDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaNotificationResponseDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaNotificationResponseDto.FailedNotification;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaNotificationResponseDto.FailureReason;
import uk.gov.hmcts.juror.api.jurorer.domain.Deadline;
import uk.gov.hmcts.juror.api.jurorer.domain.LaUser;
import uk.gov.hmcts.juror.api.jurorer.domain.LocalAuthority;
import uk.gov.hmcts.juror.api.jurorer.domain.ReminderHistory;
import uk.gov.hmcts.juror.api.jurorer.enumeration.LaEmailNotificationType;
import uk.gov.hmcts.juror.api.jurorer.repository.DeadlineRepository;
import uk.gov.hmcts.juror.api.jurorer.repository.LaUserRepository;
import uk.gov.hmcts.juror.api.jurorer.repository.LocalAuthorityRepository;
import uk.gov.hmcts.juror.api.jurorer.repository.ReminderHistoryRepository;
import uk.gov.hmcts.juror.api.moj.service.AppSettingService;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.UnusedLocalVariable"})
class LaNotificationServiceImplTest {

    private static final String TEMPLATE = "electoral-reminder-template";
    private static final String RECIPIENT = "register@example.test";
    private static final String SENDER = "bureau@example.test";

    @Mock
    private NotifyAdapter notify;
    @Mock
    private LocalAuthorityRepository authorities;
    @Mock
    private LaUserRepository users;
    @Mock
    private AppSettingService settings;
    @Mock
    private DeadlineRepository deadlines;
    @Mock
    private ReminderHistoryRepository history;
    @InjectMocks
    private LaNotificationServiceImpl service;

    @ParameterizedTest
    @CsvSource({"09:00, Morning", "12:00, Afternoon"})
    void notifiesActiveUsersAndRecordsWhoReceivedTheReminder(LocalTime now, String greeting) {
        when(settings.getNotifyErReminderTemplateId()).thenReturn(TEMPLATE);
        givenAuthority("001", List.of(user(RECIPIENT, true), user("inactive@example.test", false)));
        givenCurrentDeadline();

        try (MockedStatic<SecurityUtil> security = staffLogin();
             MockedStatic<LocalTime> time = mockStatic(LocalTime.class, CALLS_REAL_METHODS)) {
            time.when(LocalTime::now).thenReturn(now);

            LaNotificationResponseDto response = service.sendNotificationsToLocalAuthorities(request("001"));

            assertThat(response.getTotalLaCodesRequested()).isEqualTo(1);
            assertThat(response.getSuccessfulNotificationsSent()).isEqualTo(1);
            assertThat(response.getFailedNotifications()).isEmpty();
        }

        ArgumentCaptor<EmailNotification> email = ArgumentCaptor.forClass(EmailNotification.class);
        verify(notify).sendCommsEmail(email.capture());
        assertThat(email.getValue().getTemplateId()).isEqualTo(TEMPLATE);
        assertThat(email.getValue().getRecipientEmail()).isEqualTo(RECIPIENT);
        assertThat(email.getValue().getReferenceNumber()).isEqualTo("LA_REMINDER_EMAIL_" + RECIPIENT);
        assertThat(email.getValue().getPayload()).containsEntry("DEADLINEDATE", "30/04/2026")
            .containsEntry("GREETING", greeting);

        ArgumentCaptor<ReminderHistory> reminder = ArgumentCaptor.forClass(ReminderHistory.class);
        verify(history).save(reminder.capture());
        assertThat(reminder.getValue().getLaCode()).isEqualTo("001");
        assertThat(reminder.getValue().getSentBy()).isEqualTo(SENDER);
        assertThat(reminder.getValue().getSentTo()).isEqualTo(RECIPIENT);
    }

    @Test
    void reportsDifferentFailureReasonsAndContinuesAfterAFailedAuthority() {
        when(settings.getNotifyErReminderTemplateId()).thenReturn(TEMPLATE);
        givenCurrentDeadline();
        when(authorities.findById("002")).thenReturn(Optional.empty());
        when(authorities.findById("003")).thenThrow(new IllegalStateException("failed lookup"));
        givenAuthority("004", List.of());
        givenAuthority("005", List.of(user("inactive@example.test", false)));
        givenAuthority("006", List.of(user(" ", true), user("failed@example.test", true), user(RECIPIENT, true)));
        when(notify.sendCommsEmail(any(EmailNotification.class))).thenAnswer(invocation -> {
            EmailNotification email = invocation.getArgument(0);
            if ("failed@example.test".equals(email.getRecipientEmail())) {
                throw new NotifyApiException("Notify unavailable");
            }
            return null;
        });
        when(history.save(any(ReminderHistory.class))).thenThrow(new IllegalStateException("failed write"));

        try (MockedStatic<SecurityUtil> security = staffLogin()) {
            LaNotificationResponseDto response = service.sendNotificationsToLocalAuthorities(
                request("002", "003", "004", "005", "006"));

            assertThat(response.getSuccessfulNotificationsSent()).isEqualTo(1);
            assertThat(response.getFailedNotifications())
                .extracting(FailedNotification::getLaCode, FailedNotification::getFailureReason)
                .containsExactly(tuple("002", FailureReason.LA_NOT_FOUND),
                    tuple("003", FailureReason.UNEXPECTED_ERROR),
                    tuple("004", FailureReason.NO_USERS_FOR_LA),
                    tuple("005", FailureReason.USER_INACTIVE),
                    tuple("006", FailureReason.EMAIL_ADDRESS_BLANK),
                    tuple("006", FailureReason.NOTIFY_API_ERROR));
        }
    }

    @Test
    void failsBeforeSendingWhenTheTemplateIsMissing() {
        when(settings.getNotifyErReminderTemplateId()).thenReturn(" ");

        assertThatIllegalStateException()
            .isThrownBy(() -> service.sendNotificationsToLocalAuthorities(request("001")))
            .withMessageContaining("Notify template ID for REMINDER_EMAIL");
        verifyNoInteractions(deadlines, authorities, users, notify, history);
    }

    @Test
    void failsBeforeSendingWhenTheDeadlineDateIsMissing() {
        when(settings.getNotifyErReminderTemplateId()).thenReturn(TEMPLATE);
        when(deadlines.getCurrentDeadline()).thenReturn(Optional.of(Deadline.builder().build()));

        assertThatIllegalStateException()
            .isThrownBy(() -> service.sendNotificationsToLocalAuthorities(request("001")))
            .withMessageContaining("Current deadline has no deadline_date");
        verifyNoInteractions(authorities, users, notify, history);
    }

    private void givenCurrentDeadline() {
        Deadline deadline = Deadline.builder().deadlineDate(LocalDate.of(2026, 4, 30)).build();
        when(deadlines.getCurrentDeadline()).thenReturn(Optional.of(deadline));
    }

    private void givenAuthority(String code, List<LaUser> recipients) {
        LocalAuthority authority = LocalAuthority.builder().laCode(code).laName("Sample authority").build();
        when(authorities.findById(code)).thenReturn(Optional.of(authority));
        when(users.findByLocalAuthority(authority)).thenReturn(recipients);
    }

    private static LaUser user(String email, boolean active) {
        return LaUser.builder().username(email).active(active).build();
    }

    private static LaNotificationRequestDto request(String... codes) {
        return new LaNotificationRequestDto(List.of(codes), LaEmailNotificationType.REMINDER_EMAIL);
    }

    private static MockedStatic<SecurityUtil> staffLogin() {
        MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class);
        security.when(SecurityUtil::getActiveLogin).thenReturn(SENDER);
        return security;
    }
}
