package uk.gov.hmcts.juror.api.bureau.service;

import com.querydsl.core.Tuple;
import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.BooleanExpression;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.bureau.controller.response.BureauJurorDetailDto;
import uk.gov.hmcts.juror.api.bureau.controller.response.BureauResponseOverviewDto;
import uk.gov.hmcts.juror.api.bureau.controller.response.BureauResponseSummaryWrapper;
import uk.gov.hmcts.juror.api.bureau.controller.response.BureauYourWorkCounts;
import uk.gov.hmcts.juror.api.bureau.controller.response.CourtResponseSummaryWrapper;
import uk.gov.hmcts.juror.api.bureau.controller.response.CourtYourWorkCounts;
import uk.gov.hmcts.juror.api.bureau.domain.BureauJurorDetailQueries;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.juror.domain.JurorResponseQueries;
import uk.gov.hmcts.juror.api.juror.domain.ProcessingStatus;
import uk.gov.hmcts.juror.api.moj.domain.Juror;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.ModJurorDetail;
import uk.gov.hmcts.juror.api.moj.domain.PoolRequest;
import uk.gov.hmcts.juror.api.moj.domain.QJurorPool;
import uk.gov.hmcts.juror.api.moj.domain.QModJurorDetail;
import uk.gov.hmcts.juror.api.moj.domain.QPoolRequest;
import uk.gov.hmcts.juror.api.moj.domain.User;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.CombinedJurorResponse;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.QCombinedJurorResponse;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.ReplyType;
import uk.gov.hmcts.juror.api.moj.repository.JurorDetailRepositoryMod;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorCommonResponseRepositoryMod;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorDigitalResponseRepositoryMod;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorCommonResponseRepositoryMod.COMPLETE_STATUS;
import static uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorCommonResponseRepositoryMod.PENDING_STATUS;
import static uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorCommonResponseRepositoryMod.TODO_STATUS;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.CouplingBetweenObjects"})
class BureauServiceImplTest {

    private static final String JUROR_NUMBER = "123456789";
    private static final String POOL_NUMBER = "415260301";
    private static final String COURT_CODE = "415";
    private static final String STAFF = "staff-test";
    private static final LocalDateTime RECEIVED = LocalDateTime.of(2026, 3, 2, 9, 30);
    private static final QCombinedJurorResponse RESPONSE = QCombinedJurorResponse.combinedJurorResponse;

    @Mock
    private JurorDetailRepositoryMod details;
    @Mock
    private JurorCommonResponseRepositoryMod responses;
    @Mock
    private JurorDigitalResponseRepositoryMod digitalResponses;
    @Mock
    private UrgencyService urgency;
    private BureauServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new BureauServiceImpl(details, responses, urgency, new BureauTransformsServiceImpl(urgency),
            digitalResponses);
    }

    @Test
    void returnsTheSummonsResponseWithTheOverdueFlagAndUpdatedContactDetails() {
        ModJurorDetail record = sampleDetail();
        record.setEmail("original@example.test");
        record.setNewEmail("updated@example.test");
        when(details.findOne(QModJurorDetail.modJurorDetail.jurorNumber.eq(JUROR_NUMBER)))
            .thenReturn(Optional.of(record));
        when(urgency.flagSlaOverdueForResponse(record)).thenAnswer(invocation -> {
            record.setSlaOverdue(true);
            return record;
        });

        BureauJurorDetailDto result = service.getDetailsByJurorNumber(JUROR_NUMBER);

        assertThat(result.getJurorNumber()).isEqualTo(JUROR_NUMBER);
        assertThat(result.getEmail()).isEqualTo("original@example.test");
        assertThat(result.getNewEmail()).isEqualTo("updated@example.test");
        assertThat(result.getSlaOverdue()).isTrue();
        assertThat(result.getPhoneLogs()).isEmpty();
    }

    @Test
    void reportsAnUnknownSummonsResponse() {
        assertThatThrownBy(() -> service.getDetailsByJurorNumber(JUROR_NUMBER))
            .isInstanceOf(JurorResponseNotFoundException.class)
            .hasMessage("Failed to find juror response!");
    }

    @ParameterizedTest
    @CsvSource({"' ToDo ', TODO", "pending, PENDING", "completed, COMPLETE", "unknown, ALL", ", ALL"})
    void filtersBureauAndCourtSummariesByStatusAndIncludesAllCategoryTotals(String category, String bucket) {
        Collection<ProcessingStatus> statuses = switch (bucket) {
            case "TODO" -> TODO_STATUS;
            case "PENDING" -> PENDING_STATUS;
            case "COMPLETE" -> COMPLETE_STATUS;
            default -> List.of(ProcessingStatus.values());
        };
        ModJurorDetail record = sampleDetail();
        record.setAssignedStaffMember(User.builder().username(STAFF).name("Sample staff").build());
        List<String> statusNames = statuses.stream().map(Enum::name).toList();
        when(details.findAll(BureauJurorDetailQueries.byStatus(statusNames),
            BureauJurorDetailQueries.dateReceivedAscending()))
            .thenReturn(List.of(record));
        when(urgency.flagSlaOverdueFromList(List.of(record))).thenReturn(List.of(record));
        when(responses.countByProcessingStatusIn(TODO_STATUS)).thenReturn(5L);
        when(responses.countByProcessingStatusIn(PENDING_STATUS)).thenReturn(3L);
        when(responses.countByProcessingStatusIn(COMPLETE_STATUS)).thenReturn(2L);

        BureauResponseSummaryWrapper bureau = service.getDetailsByProcessingStatus(category);
        CourtResponseSummaryWrapper court = service.getCourtDetailsByProcessingStatus(category);

        assertThat(bureau.getResponses()).singleElement().satisfies(result -> {
            assertThat(result.getJurorNumber()).isEqualTo(JUROR_NUMBER);
            assertThat(result.getFirstName()).isEqualTo("Updated");
            assertThat(result.getAssignedStaffMember().getLogin()).isEqualTo(STAFF);
        });
        assertThat(court.getResponses()).singleElement().satisfies(result -> {
            assertThat(result.getCourtName()).isEqualTo("Example Court");
            assertThat(result.getPostcode()).isEqualTo("ZZ1 1ZZ");
        });
        assertThat(bureau.getTodoCount()).isEqualTo(5);
        assertThat(bureau.getRepliesPendingCount()).isEqualTo(3);
        assertThat(bureau.getCompletedCount()).isEqualTo(2);
        assertThat(court.getTodoCount()).isEqualTo(5);
        assertThat(court.getRepliesPendingCount()).isEqualTo(3);
        assertThat(court.getCompletedCount()).isEqualTo(2);
    }

    @Test
    void countsOnlyOpenWorkForBureauStaffAndCourtStaff() {
        givenWorkCounts();

        BureauYourWorkCounts bureau = service.getCounts(STAFF);
        CourtYourWorkCounts court = service.getCountsForCourt(COURT_CODE);

        assertThat(bureau.getTodoCount()).isEqualTo(4);
        assertThat(bureau.getWorkCount()).isEqualTo(9);
        assertThat(court.getTodoCourtCount()).isEqualTo(6);
        assertThat(court.getWorkCourtCount()).isEqualTo(8);
    }

    @Test
    void retrievesAssignedResponsesAndCompletedTodayForBureauAndCourt() {
        givenWorkCounts();
        LocalDate today = LocalDate.now();
        BooleanExpression completedToday = RESPONSE.completedAt.between(
            today.atStartOfDay(), today.atTime(LocalTime.MAX));
        when(responses.getJurorResponseCounts(RESPONSE.staff.username.eq(STAFF), completedToday))
            .thenReturn(Map.of(ProcessingStatus.CLOSED, 7L));
        when(responses.getJurorCourtResponseCounts(completedToday)).thenReturn(Map.of(ProcessingStatus.CLOSED, 5L));

        Tuple result = responseTuple();
        when(responses.getJurorResponseDetailsByUsernameAndStatus(STAFF, TODO_STATUS)).thenReturn(List.of(result));
        when(responses.getJurorResponseDetailsByUsernameAndStatus(STAFF, PENDING_STATUS)).thenReturn(List.of());
        when(responses.getJurorResponseDetailsByUsernameAndStatus(STAFF, COMPLETE_STATUS, completedToday))
            .thenReturn(List.of());
        when(responses.getJurorResponseDetailsByCourtAndStatus(COURT_CODE, TODO_STATUS)).thenReturn(List.of(result));
        when(responses.getJurorResponseDetailsByCourtAndStatus(COURT_CODE, PENDING_STATUS)).thenReturn(List.of());
        when(responses.getJurorResponseDetailsByCourtAndStatus(COURT_CODE, COMPLETE_STATUS, completedToday))
            .thenReturn(List.of());
        when(urgency.slaBreached(ProcessingStatus.TODO, RECEIVED.toLocalDate())).thenReturn(true);

        BureauResponseSummaryWrapper bureau = service.getTodo(STAFF);
        CourtResponseSummaryWrapper court = service.getTodoCourt(COURT_CODE);

        assertThat(bureau.getResponses()).singleElement().satisfies(summary -> {
            assertThat(summary.getJurorNumber()).isEqualTo(JUROR_NUMBER);
            assertThat(summary.getSlaOverdue()).isTrue();
            assertThat(summary.getPoolNumber()).isEqualTo(POOL_NUMBER);
        });
        assertThat(court.getResponses()).singleElement().satisfies(summary -> {
            assertThat(summary.getCourtCode()).isEqualTo(COURT_CODE);
            assertThat(summary.getDateReceived()).isEqualTo(RECEIVED.toLocalDate());
        });
        assertThat(service.getPending(STAFF).getRepliesPendingCount()).isEqualTo(5);
        assertThat(service.getCourtPending(COURT_CODE).getRepliesPendingCount()).isEqualTo(2);
        assertThat(service.getCompletedToday(STAFF).getCompletedCount()).isEqualTo(7);
        assertThat(service.getCourtCompletedToday(COURT_CODE).getCompletedCount()).isEqualTo(5);
    }

    @Test
    void returnsSeparateUrgentPendingAndTodoTotals() {
        List<ProcessingStatus> pending = List.of(ProcessingStatus.AWAITING_CONTACT,
            ProcessingStatus.AWAITING_COURT_REPLY, ProcessingStatus.AWAITING_TRANSLATION);
        List<ProcessingStatus> allOpen = Arrays.asList(ProcessingStatus.AWAITING_CONTACT,
            ProcessingStatus.AWAITING_COURT_REPLY, ProcessingStatus.AWAITING_TRANSLATION, ProcessingStatus.TODO);
        when(digitalResponses.count(JurorResponseQueries.byAssignmentAndProcessingStatusAndUrgency(
            STAFF, allOpen, true))).thenReturn(2L);
        when(digitalResponses.count(JurorResponseQueries.byAssignmentAndProcessingStatusAndUrgency(
            STAFF, pending, false))).thenReturn(3L);
        when(digitalResponses.count(JurorResponseQueries.byAssignmentAndProcessingStatusAndUrgency(
            STAFF, List.of(ProcessingStatus.TODO), false))).thenReturn(7L);

        BureauResponseOverviewDto overview = service.getOverview(STAFF);

        assertThat(overview.getUrgentsCount()).isEqualTo(2);
        assertThat(overview.getPendingCount()).isEqualTo(3);
        assertThat(overview.getTodoCount()).isEqualTo(7);
    }

    private void givenWorkCounts() {
        when(responses.getJurorResponseCounts(RESPONSE.staff.username.eq(STAFF),
            RESPONSE.processingStatus.ne(ProcessingStatus.CLOSED), RESPONSE.juror.bureauTransferDate.isNull()))
            .thenReturn(Map.of(ProcessingStatus.TODO, 4L, ProcessingStatus.AWAITING_CONTACT, 5L));
        when(responses.getJurorCourtResponseCounts(RESPONSE.processingStatus.ne(ProcessingStatus.CLOSED),
            RESPONSE.juror.bureauTransferDate.isNotNull()))
            .thenReturn(Map.of(ProcessingStatus.TODO, 6L, ProcessingStatus.AWAITING_TRANSLATION, 2L));
    }

    private static ModJurorDetail sampleDetail() {
        ModJurorDetail detail = new ModJurorDetail();
        detail.setJurorNumber(JUROR_NUMBER);
        detail.setNewFirstName("Updated");
        detail.setNewJurorPostcode("ZZ1 1ZZ");
        detail.setCourtName("Example Court");
        detail.setCourtCode(COURT_CODE);
        detail.setPoolNumber(POOL_NUMBER);
        return detail;
    }

    private static Tuple responseTuple() {
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR_NUMBER);
        CourtLocation location = new CourtLocation();
        location.setLocCode(COURT_CODE);
        location.setName("Example Court");
        PoolRequest pool = new PoolRequest();
        pool.setPoolNumber(POOL_NUMBER);
        pool.setCourtLocation(location);
        JurorPool jurorPool = new JurorPool();
        jurorPool.setJuror(juror);
        jurorPool.setPool(pool);
        jurorPool.setNextDate(RECEIVED.toLocalDate());
        CombinedJurorResponse response = CombinedJurorResponse.builder()
            .juror(juror).dateReceived(RECEIVED).replyType(ReplyType.builder().type("Digital").build()).build();
        return Projections.tuple(RESPONSE, QJurorPool.jurorPool, QPoolRequest.poolRequest)
            .newInstance(response, jurorPool, pool);
    }
}
