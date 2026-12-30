package uk.gov.hmcts.juror.api.juror.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.bureau.service.ResponseMergeService;
import uk.gov.hmcts.juror.api.juror.domain.ProcessingStatus;
import uk.gov.hmcts.juror.api.moj.domain.IJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.Juror;
import uk.gov.hmcts.juror.api.moj.domain.JurorHistory;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.JurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.PoolRequest;
import uk.gov.hmcts.juror.api.moj.domain.User;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.DigitalResponse;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.JurorReasonableAdjustment;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.JurorResponseCjsEmployment;
import uk.gov.hmcts.juror.api.moj.enumeration.HistoryCodeMod;
import uk.gov.hmcts.juror.api.moj.repository.JurorHistoryRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorPoolRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorStatusRepository;
import uk.gov.hmcts.juror.api.moj.repository.UserRepository;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorDigitalResponseRepositoryMod;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorResponseAuditRepositoryMod;
import uk.gov.hmcts.juror.api.moj.service.JurorPoolService;
import uk.gov.hmcts.juror.api.validation.ResponseInspector;

import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.juror.api.JurorDigitalApplication.AUTO_USER;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.CouplingBetweenObjects"})
class StraightThroughAcceptanceTest {

    private static final String JUROR = "123456789";
    private static final String POOL = "415260301";
    private static final LocalDate HEARING = LocalDate.of(2026, 3, 2);

    @Mock
    private JurorDigitalResponseRepositoryMod responses;
    @Mock
    private JurorPoolRepository memberships;
    @Mock
    private ResponseMergeService merge;
    @Mock
    private JurorHistoryRepository history;
    @Mock
    private JurorResponseAuditRepositoryMod audit;
    @Mock
    private UserRepository users;
    @Mock
    private ResponseInspector inspector;
    @Mock
    private JurorStatusRepository statuses;
    @Mock
    private JurorPoolService pools;
    @InjectMocks
    private StraightThroughProcessorImpl service;

    private DigitalResponse response;
    private JurorPool jurorPool;

    @BeforeEach
    void setUp() {
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR);
        juror.setTitle("Ms");
        juror.setFirstName("Sample");
        juror.setLastName("Juror");
        juror.setPostcode("ZZ1 1ZZ");
        juror.setAddressLine1("1 Example Street");
        PoolRequest pool = new PoolRequest();
        pool.setPoolNumber(POOL);
        jurorPool = new JurorPool();
        jurorPool.setJuror(juror);
        jurorPool.setPool(pool);
        jurorPool.setNextDate(HEARING);
        JurorStatus summoned = new JurorStatus();
        summoned.setStatus(IJurorStatus.SUMMONED);
        jurorPool.setStatus(summoned);
        response = DigitalResponse.builder().jurorNumber(JUROR).title("MS").firstName("SAMPLE").lastName("juror")
            .postcode("ZZ1 1ZZ").addressLine1("1 Example Street").dateOfBirth(HEARING.minusYears(30))
            .residency(true).mentalHealthAct(false).bail(false).convictions(false).build();

        when(responses.findByJurorNumber(JUROR)).thenReturn(response);
        when(pools.getJurorPoolFromUser(JUROR)).thenReturn(jurorPool);
        lenient().when(inspector.getYoungestJurorAgeAllowed()).thenReturn(18);
        lenient().when(inspector.getTooOldJurorAge()).thenReturn(76);
        lenient().when(inspector.getJurorAgeAtHearingDate(any(), any())).thenAnswer(invocation ->
            Period.between(invocation.getArgument(0), invocation.getArgument(1)).getYears());
    }

    @Test
    void closesAndMergesAnEligibleResponseAndMarksTheJurorAsResponded() throws Exception {
        JurorStatus responded = new JurorStatus();
        responded.setStatus(IJurorStatus.RESPONDED);
        when(statuses.findById(IJurorStatus.RESPONDED)).thenReturn(Optional.of(responded));
        User automaticUser = User.builder().username(AUTO_USER).build();
        when(users.findByUsername(AUTO_USER)).thenReturn(automaticUser);

        service.processAcceptance(response);

        assertThat(response.getProcessingStatus()).isEqualTo(ProcessingStatus.CLOSED);
        assertThat(response.getStaff()).isSameAs(automaticUser);
        assertThat(jurorPool.getStatus()).isSameAs(responded);
        assertThat(jurorPool.getJuror().isResponded()).isTrue();
        verify(merge).mergeResponse(response, AUTO_USER);
        verify(memberships).save(jurorPool);
        ArgumentCaptor<JurorHistory> entry = ArgumentCaptor.forClass(JurorHistory.class);
        verify(history).save(entry.capture());
        assertThat(entry.getValue().getHistoryCode()).isEqualTo(HistoryCodeMod.RESPONDED_POSITIVELY);
        assertThat(entry.getValue().getJurorNumber()).isEqualTo(JUROR);
        assertThat(entry.getValue().getPoolNumber()).isEqualTo(POOL);
    }

    @ParameterizedTest
    @MethodSource("disqualifyingResponses")
    void leavesTheResponseForManualProcessingWhenIneligible(Consumer<DigitalResponse> change, String reason) {
        change.accept(response);

        assertThatExceptionOfType(StraightThroughProcessingServiceException.class)
            .isThrownBy(() -> service.processAcceptance(response)).withMessageContaining(reason);

        assertThat(response.getProcessingStatus()).isEqualTo(ProcessingStatus.TODO);
        verifyNoInteractions(merge, memberships, audit, history);
    }

    @Test
    void requiresAServiceDateToDetermineAgeEligibility() {
        jurorPool.setNextDate(null);

        assertThatExceptionOfType(StraightThroughProcessingServiceException.class)
            .isThrownBy(() -> service.processAcceptance(response)).withMessageContaining("null hearing date");
        verifyNoInteractions(merge, memberships);
    }

    @Test
    void requiresAnOutstandingSummons() {
        jurorPool.getStatus().setStatus(IJurorStatus.RESPONDED);

        assertThatExceptionOfType(StraightThroughProcessingServiceException.class)
            .isThrownBy(() -> service.processAcceptance(response)).withMessageContaining("must be in summoned state");
        verifyNoInteractions(merge, memberships);
    }

    private static Stream<Arguments> disqualifyingResponses() {
        return Stream.of(
            responseChange(response -> response.setTitle("Dr"), "Title does not coincide"),
            responseChange(response -> response.setLastName("Different"), "Lastname does not coincide"),
            responseChange(response -> response.setAddressLine3("Different"), "Address3 does not coincide"),
            responseChange(response -> response.setAddressLine4("Different"), "Address4 does not coincide"),
            responseChange(response -> response.setAddressLine5("Different"), "Address5 does not coincide"),
            responseChange(response -> response.setDateOfBirth(null), "null DOB"),
            responseChange(response -> response.setDateOfBirth(HEARING.minusYears(18).plusDays(1)), "too young"),
            responseChange(response -> response.setDateOfBirth(HEARING.minusYears(76)), "too old"),
            responseChange(response -> response.setRelationship("Relative"), "submitted by third party"),
            responseChange(response -> response.setResidency(false), "Residency question must be Yes"),
            responseChange(response -> response.setMentalHealthAct(true), "Mental Health Act must be No"),
            responseChange(response -> response.setBail(true), "Bail must be No"),
            responseChange(response -> response.setConvictions(true), "Must have no convictions"),
            responseChange(response -> response.setExcusalReason("Request"), "No excusal or deferral request"),
            responseChange(response -> response.setDeferralReason("Request"), "No excusal or deferral request"),
            responseChange(response ->
                    response.setCjsEmployments(List.of(JurorResponseCjsEmployment.builder().build())),
                "Criminal Justice System must not be provided"),
            responseChange(response ->
                    response.setReasonableAdjustments(List.of(JurorReasonableAdjustment.builder().build())),
                "Request for special assistance must not be provided"));
    }

    private static Arguments responseChange(Consumer<DigitalResponse> change, String reason) {
        return Arguments.of(change, reason);
    }
}
