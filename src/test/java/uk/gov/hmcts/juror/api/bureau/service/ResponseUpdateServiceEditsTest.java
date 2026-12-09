package uk.gov.hmcts.juror.api.bureau.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import uk.gov.hmcts.juror.api.bureau.controller.ResponseUpdateController.DeferralExcusalDto;
import uk.gov.hmcts.juror.api.bureau.controller.ResponseUpdateController.DeferralExcusalUpdateType;
import uk.gov.hmcts.juror.api.bureau.controller.ResponseUpdateController.FirstPersonJurorDetailsDto;
import uk.gov.hmcts.juror.api.bureau.controller.ResponseUpdateController.JurorNoteDto;
import uk.gov.hmcts.juror.api.bureau.controller.ResponseUpdateController.JurorPhoneLogDto;
import uk.gov.hmcts.juror.api.bureau.controller.ResponseUpdateController.ReasonableAdjustmentsDto;
import uk.gov.hmcts.juror.api.bureau.controller.ResponseUpdateController.ThirdPartyJurorDetailsDto;
import uk.gov.hmcts.juror.api.bureau.exception.BureauOptimisticLockingException;
import uk.gov.hmcts.juror.api.juror.domain.ProcessingStatus;
import uk.gov.hmcts.juror.api.moj.domain.ContactCode;
import uk.gov.hmcts.juror.api.moj.domain.ContactLog;
import uk.gov.hmcts.juror.api.moj.domain.IContactCode;
import uk.gov.hmcts.juror.api.moj.domain.IJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.Juror;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.JurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.User;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.DigitalResponse;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.JurorReasonableAdjustment;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.ReasonableAdjustments;
import uk.gov.hmcts.juror.api.moj.exception.MojException;
import uk.gov.hmcts.juror.api.moj.repository.ContactCodeRepository;
import uk.gov.hmcts.juror.api.moj.repository.ContactLogRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorRepository;
import uk.gov.hmcts.juror.api.moj.repository.UserRepository;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorDigitalResponseRepositoryMod;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorReasonableAdjustmentRepository;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorResponseAuditRepositoryMod;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.ReasonableAdjustmentsRepository;
import uk.gov.hmcts.juror.api.moj.service.JurorHistoryService;
import uk.gov.hmcts.juror.api.moj.service.JurorPoolService;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.TooManyMethods", "PMD.CouplingBetweenObjects"})
class ResponseUpdateServiceEditsTest {

    private static final String JUROR_NUMBER = "123456789";
    private static final String OPERATOR = "test-bureau-officer";
    private static final String ORIGINAL_NOTE = "Initial contact";
    private static final String UPDATED_NOTE = "Call returned";
    private static final String NEXT_DATE = "2026-04-15";
    private static final int VERSION = 3;

    @Mock
    private JurorRepository jurors;
    @Mock
    private JurorPoolService pools;
    @Mock
    private ContactCodeRepository contactCodes;
    @Mock
    private ContactLogRepository contacts;
    @Mock
    private JurorDigitalResponseRepositoryMod responses;
    @Mock
    private UserRepository users;
    @Mock
    private EntityManager entityManager;
    @Mock
    private AssignOnUpdateService assignments;
    @Mock
    private JurorHistoryService history;
    @Mock
    private JurorResponseAuditRepositoryMod responseAudit;
    @Mock
    private ReasonableAdjustmentsRepository adjustmentCodes;
    @Mock
    private JurorReasonableAdjustmentRepository adjustments;
    @InjectMocks
    private ResponseUpdateServiceImpl service;

    @Test
    void usesTheNotesVersionToSaveAndAuditAnUpdate() {
        JurorPool pool = poolWithNotes();
        DigitalResponse response = new DigitalResponse();
        when(jurors.findByJurorNumber(JUROR_NUMBER)).thenReturn(pool.getJuror());
        when(pools.getJurorPoolFromUser(JUROR_NUMBER)).thenReturn(pool);
        when(pools.save(pool)).thenReturn(pool);
        when(responses.findByJurorNumber(JUROR_NUMBER)).thenReturn(response);

        JurorNoteDto before = service.notesByJurorNumber(JUROR_NUMBER);
        service.updateNote(new JurorNoteDto(UPDATED_NOTE, before.getVersion()), JUROR_NUMBER, OPERATOR);
        JurorNoteDto after = service.notesByJurorNumber(JUROR_NUMBER);

        assertThat(before.getNotes()).isEqualTo(ORIGINAL_NOTE);
        assertThat(after.getNotes()).isEqualTo(UPDATED_NOTE);
        assertThat(after.getVersion()).isNotEqualTo(before.getVersion());
        verify(assignments).assignToCurrentLogin(response, OPERATOR);
        verify(responses).save(response);
        verify(history).createPoolEditHistory(pool);
    }

    @Test
    void rejectsStaleNotesAndReportsNotesForAMissingJuror() {
        JurorPool pool = poolWithNotes();
        when(pools.getJurorPoolFromUser(JUROR_NUMBER)).thenReturn(pool);

        assertThatThrownBy(() -> service.notesByJurorNumber(JUROR_NUMBER)).isInstanceOf(MojException.NotFound.class);
        assertThatThrownBy(() -> service.updateNote(new JurorNoteDto(UPDATED_NOTE, "stale"), JUROR_NUMBER, OPERATOR))
            .isInstanceOf(ResponseNotesService.NoteComparisonFailureException.class);
        assertThat(pool.getJuror().getNotes()).isEqualTo(ORIGINAL_NOTE);
        verify(pools, never()).save(pool);
        verifyNoInteractions(history, responses, assignments);
    }

    @Test
    void recordsTheGeneralEnquiryAndAssignsAnUnassignedResponse() {
        ContactCode code = new ContactCode();
        DigitalResponse response = new DigitalResponse();
        when(contactCodes.findById(IContactCode.GENERAL.getCode())).thenReturn(Optional.of(code));
        when(responses.findByJurorNumber(JUROR_NUMBER)).thenReturn(response);

        service.updatePhoneLog(new JurorPhoneLogDto(UPDATED_NOTE), JUROR_NUMBER, OPERATOR);

        ArgumentCaptor<ContactLog> log = ArgumentCaptor.forClass(ContactLog.class);
        verify(contacts).save(log.capture());
        assertThat(log.getValue().getJurorNumber()).isEqualTo(JUROR_NUMBER);
        assertThat(log.getValue().getUsername()).isEqualTo(OPERATOR);
        assertThat(log.getValue().getNotes()).isEqualTo(UPDATED_NOTE);
        assertThat(log.getValue().getEnquiryType()).isSameAs(code);
        assertThat(log.getValue().getStartCall()).isNotNull();
        verify(assignments).assignToCurrentLogin(response, OPERATOR);
    }

    @Test
    void savesTheFirstPersonChangesWithOptimisticLocking() {
        DigitalResponse response = givenEditableResponse();
        FirstPersonJurorDetailsDto request = FirstPersonJurorDetailsDto.builder().version(VERSION)
            .firstName("Sample").lastName("Juror").dob(LocalDate.of(1980, 3, 2))
            .address("1 Example Street").postcode("ZZ1 1ZZ").emailAddress("juror@example.test").build();

        service.updateJurorDetailsFirstPerson(request, JUROR_NUMBER, OPERATOR);

        assertThat(response.getFirstName()).isEqualTo("Sample");
        assertThat(response.getDateOfBirth()).isEqualTo(LocalDate.of(1980, 3, 2));
        assertThat(response.getAddressLine1()).isEqualTo("1 Example Street");
        assertThat(response.getEmail()).isEqualTo("juror@example.test");
        verifySaved(response);
        verify(assignments).assignToCurrentLogin(response, OPERATOR);
    }

    @Test
    void savesThirdPartyContactsAndKeepsTheExistingStaffAssignment() {
        DigitalResponse response = givenEditableResponse();
        response.setStaff(User.builder().username("assigned-officer").build());
        ThirdPartyJurorDetailsDto request = ThirdPartyJurorDetailsDto.builder().version(VERSION).firstName("Sample")
            .thirdPartyFirstName("Contact").thirdPartyLastName("Example").relationship("Relative")
            .thirdPartyEmail("contact@example.test").useJurorEmail(false).useJurorPhone(true).build();

        service.updateJurorDetailsThirdParty(request, JUROR_NUMBER, OPERATOR);

        assertThat(response.getThirdPartyFirstName()).isEqualTo("Contact");
        assertThat(response.getThirdPartyEmailAddress()).isEqualTo("contact@example.test");
        assertThat(response.getJurorEmailDetails()).isFalse();
        assertThat(response.getJurorPhoneDetails()).isTrue();
        verifySaved(response);
        verifyNoInteractions(assignments);
    }

    @ParameterizedTest
    @EnumSource(DeferralExcusalUpdateType.class)
    void replacesThePriorExcusalOrDeferralInformation(DeferralExcusalUpdateType type) {
        DigitalResponse response = givenEditableResponse();
        response.setExcusalReason("old excusal");
        response.setDeferralReason("old deferral");
        response.setDeferralDate("old dates");
        DeferralExcusalDto request = DeferralExcusalDto.builder().version(VERSION).excusal(type)
            .reason("Updated reason").deferralDates(NEXT_DATE).build();

        service.updateExcusalDeferral(request, JUROR_NUMBER, OPERATOR);

        assertThat(response.getExcusalReason()).isEqualTo(type == DeferralExcusalUpdateType.EXCUSAL
            ? "Updated reason" : null);
        assertThat(response.getDeferralReason()).isEqualTo(type == DeferralExcusalUpdateType.DEFERRAL
            ? "Updated reason" : null);
        assertThat(response.getDeferralDate()).isEqualTo(type == DeferralExcusalUpdateType.DEFERRAL ? NEXT_DATE : null);
        verifySaved(response);
    }

    @Test
    void addsUpdatesAndRemovesOnlyTheRequestedReasonableAdjustments() {
        final DigitalResponse response = givenEditableResponse();
        ReasonableAdjustments mobility = new ReasonableAdjustments();
        ReasonableAdjustments hearing = new ReasonableAdjustments();
        ReasonableAdjustments diabetes = new ReasonableAdjustments();
        ReasonableAdjustments unused = new ReasonableAdjustments();
        JurorReasonableAdjustment mobilityRecord = JurorReasonableAdjustment.builder()
            .jurorNumber(JUROR_NUMBER).reasonableAdjustment(mobility).reasonableAdjustmentDetail("prior").build();
        JurorReasonableAdjustment diabetesRecord = JurorReasonableAdjustment.builder()
            .jurorNumber(JUROR_NUMBER).reasonableAdjustment(diabetes).reasonableAdjustmentDetail("prior").build();
        when(adjustmentCodes.findByCode(anyString())).thenAnswer(invocation -> {
            String code = invocation.getArgument(0);
            return switch (code) {
                case "L" -> mobility;
                case "H" -> hearing;
                case "I" -> diabetes;
                default -> unused;
            };
        });
        when(adjustments.findByJurorNumberAndReasonableAdjustment(JUROR_NUMBER, mobility)).thenReturn(mobilityRecord);
        when(adjustments.findByJurorNumberAndReasonableAdjustment(JUROR_NUMBER, hearing)).thenReturn(null);
        when(adjustments.findByJurorNumberAndReasonableAdjustment(JUROR_NUMBER, diabetes)).thenReturn(diabetesRecord);
        when(adjustments.findByJurorNumberAndReasonableAdjustment(JUROR_NUMBER, unused)).thenReturn(null);
        ReasonableAdjustmentsDto request = ReasonableAdjustmentsDto.builder().version(VERSION)
            .limitedMobility("Step-free access").hearingImpairment("Hearing loop").specialArrangements("Call ahead")
            .build();

        service.updateReasonableAdjustments(request, JUROR_NUMBER, OPERATOR);

        assertThat(response.getReasonableAdjustmentsArrangements()).isEqualTo("Call ahead");
        assertThat(mobilityRecord.getReasonableAdjustmentDetail()).isEqualTo("Step-free access");
        verify(adjustments).delete(diabetesRecord);
        ArgumentCaptor<JurorReasonableAdjustment> saved = ArgumentCaptor.forClass(JurorReasonableAdjustment.class);
        verify(adjustments, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().getLast().getReasonableAdjustment()).isSameAs(hearing);
        assertThat(saved.getAllValues().getLast().getReasonableAdjustmentDetail()).isEqualTo("Hearing loop");
        verifySaved(response);
    }

    @ParameterizedTest
    @CsvSource({
        "true, AWAITING_CONTACT, CLOSED",
        "false, AWAITING_CONTACT, AWAITING_CONTACT",
        "false, AWAITING_COURT_REPLY, AWAITING_COURT_REPLY",
        "false, AWAITING_TRANSLATION, AWAITING_TRANSLATION"
    })
    void updatesTheResponseStatusFromThePoolStatus(boolean complete, ProcessingStatus requested,
                                                    ProcessingStatus expected) {
        final DigitalResponse response = DigitalResponse.builder().jurorNumber(JUROR_NUMBER).version(VERSION).build();
        JurorPool pool = poolWithNotes();
        JurorStatus status = new JurorStatus();
        status.setStatus(complete ? IJurorStatus.RESPONDED : IJurorStatus.ADDITIONAL_INFO);
        pool.setStatus(status);
        when(pools.getJurorPoolFromUser(JUROR_NUMBER)).thenReturn(pool);
        when(responses.findByJurorNumber(JUROR_NUMBER)).thenReturn(response);

        service.updateResponseStatus(JUROR_NUMBER, requested, VERSION, OPERATOR);

        assertThat(response.getProcessingStatus()).isEqualTo(expected);
        assertThat(Boolean.TRUE.equals(response.isProcessingComplete())).isEqualTo(complete);
        verify(responseAudit).save(any());
        verifySaved(response);
    }

    @Test
    void rejectsAnOutOfDateVersionBeforeChangingTheResponse() {
        DigitalResponse response = givenEditableResponse();
        FirstPersonJurorDetailsDto request = FirstPersonJurorDetailsDto.builder().version(VERSION - 1)
            .firstName("New name").build();

        assertThatThrownBy(() -> service.updateJurorDetailsFirstPerson(request, JUROR_NUMBER, OPERATOR))
            .isInstanceOf(BureauOptimisticLockingException.class);
        assertThat(response.getFirstName()).isNull();
        verify(responses, never()).save(response);
        verifyNoInteractions(entityManager, assignments);
    }

    @Test
    void reportsAConcurrentWriteAsAnOptimisticLockingFailure() {
        DigitalResponse response = givenEditableResponse();
        when(responses.save(response)).thenThrow(new ObjectOptimisticLockingFailureException(DigitalResponse.class,
            JUROR_NUMBER));

        assertThatThrownBy(() -> service.updateJurorDetailsFirstPerson(
            FirstPersonJurorDetailsDto.builder().version(VERSION).build(), JUROR_NUMBER, OPERATOR))
            .isInstanceOf(BureauOptimisticLockingException.class);
    }

    private DigitalResponse givenEditableResponse() {
        DigitalResponse response = DigitalResponse.builder().jurorNumber(JUROR_NUMBER).version(VERSION).build();
        when(responses.findByJurorNumber(JUROR_NUMBER)).thenReturn(response);
        when(users.findByUsername(OPERATOR)).thenReturn(User.builder().username(OPERATOR).build());
        return response;
    }

    private void verifySaved(DigitalResponse response) {
        verify(entityManager).lock(response, LockModeType.OPTIMISTIC_FORCE_INCREMENT);
        verify(responses).save(response);
    }

    private static JurorPool poolWithNotes() {
        JurorPool pool = new JurorPool();
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR_NUMBER);
        juror.setNotes(ORIGINAL_NOTE);
        pool.setJuror(juror);
        return pool;
    }
}
