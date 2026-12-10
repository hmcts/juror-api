package uk.gov.hmcts.juror.api.moj.repository.jurorresponse;

import com.querydsl.core.QueryResults;
import com.querydsl.core.Tuple;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.juror.domain.ProcessingStatus;
import uk.gov.hmcts.juror.api.moj.controller.request.summonsmanagement.JurorResponseRetrieveRequestDto;
import uk.gov.hmcts.juror.api.moj.domain.IJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.PoolTransferWeekday;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.AbstractJurorResponse;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.CombinedJurorResponse;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.DigitalResponse;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.JurorResponseCommon;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.PaperResponse;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.QCombinedJurorResponse;
import uk.gov.hmcts.juror.api.moj.repository.PoolTransferDayRepository;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.TooManyMethods", "PMD.UnusedLocalVariable",
    "PMD.CouplingBetweenObjects"})
class SummonsResponseQueriesTest {
    private static final String COURT = "415";
    private static final String OFFICER = "test-officer";
    private static final QCombinedJurorResponse RESPONSE = QCombinedJurorResponse.combinedJurorResponse;

    @Mock
    private EntityManager entityManager;
    @Mock
    private EntityManagerFactory entityManagerFactory;
    @Mock
    private Query query;
    @Mock
    private PoolTransferDayRepository transferDays;

    private IJurorCommonResponseRepositoryModImpl common;
    private JurorDigitalResponseRepositoryModImpl digital;
    private JurorResponseCommonRepositoryModImpl lookup;

    @BeforeEach
    void setUp() {
        common = new IJurorCommonResponseRepositoryModImpl(transferDays);
        common.entityManager = entityManager;
        digital = new JurorDigitalResponseRepositoryModImpl();
        digital.entityManager = entityManager;
        lookup = new JurorResponseCommonRepositoryModImpl();
        lookup.entityManager = entityManager;
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void selectsActiveRepliesWithTheCorrectBureauTransferState(boolean court) {
        givenJpaQuery();
        try (MockedStatic<SecurityUtil> security = courtUser()) {
            if (court) {
                assertThat(common.getJurorResponseDetailsByCourtAndStatus(COURT, List.of(ProcessingStatus.TODO)))
                    .isEmpty();
            } else {
                assertThat(common.getJurorResponseDetailsByUsernameAndStatus(OFFICER, List.of(ProcessingStatus.TODO),
                    RESPONSE.completedAt.isNotNull())).isEmpty();
            }
        }

        String statement = generatedQuery();
        assertThat(statement).contains("jurorPool.isActive =", "jurorPool.owner =",
            "order by combinedJurorResponse.dateReceived asc");
        if (court) {
            assertThat(statement).contains("juror.bureauTransferDate is not null");
            verify(query).setParameter(anyInt(), eq(COURT));
        } else {
            assertThat(statement).contains("juror.bureauTransferDate is null", "staff.username =",
                "completedAt is not null");
            verify(query).setParameter(anyInt(), eq(OFFICER));
            verify(query).setParameter(anyInt(), eq("400"));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void groupsReplyCountsByProcessingStatusForTheCurrentOwner(boolean court) {
        givenJpaQuery();
        when(query.getResultList()).thenReturn(List.of(
            new Object[] {ProcessingStatus.TODO, 5L}, new Object[] {ProcessingStatus.AWAITING_CONTACT, 3L}));

        try (MockedStatic<SecurityUtil> security = courtUser()) {
            Map<ProcessingStatus, Long> counts = court
                ? common.getJurorCourtResponseCounts(RESPONSE.processingStatus.ne(ProcessingStatus.CLOSED))
                : common.getJurorResponseCounts();
            assertThat(counts).isEqualTo(Map.of(ProcessingStatus.TODO, 5L,
                ProcessingStatus.AWAITING_CONTACT, 3L));
        }

        assertThat(generatedQuery()).contains("group by combinedJurorResponse.processingStatus", "jurorPool.owner =");
        verify(query).setParameter(anyInt(), eq(court ? COURT : "400"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void countsOpenSummonsedRepliesForTheRequestedOffice(boolean court) {
        givenJpaQuery();
        when(query.getResultList()).thenReturn(List.of(CombinedJurorResponse.builder().build()));

        try (MockedStatic<SecurityUtil> security = courtUser()) {
            assertThat(court ? common.getOpenResponsesAtCourt(COURT) : common.getOpenResponsesAtBureau(COURT))
                .isEqualTo(1);
        }

        String statement = generatedQuery();
        assertThat(statement).contains("combinedJurorResponse.processingStatus <>", "jurorPool.status.status =");
        assertThat(statement).contains(court ? "courtLocation.locCode =" : "juror.bureauTransferDate is null");
        verify(query).setParameter(anyInt(), eq(IJurorStatus.SUMMONED));
        verify(query).setParameter(anyInt(), eq(ProcessingStatus.CLOSED));
    }

    @Test
    void limitsTheBureauUpcomingWorkToTheRelevantWindowAndStatus() {
        givenJpaQuery();
        assertThat(common.getSummonsRepliesFourWeeks(COURT)).isZero();
        assertThat(common.getDeferredJurorsStartDateNextWeek(COURT)).isZero();
        assertThat(common.getPoolsNotYetSummonedCount(COURT)).isZero();

        ArgumentCaptor<String> statement = ArgumentCaptor.forClass(String.class);
        verify(entityManager, times(3)).createQuery(statement.capture());
        assertThat(statement.getAllValues().get(0))
            .contains("jurorPool.nextDate <", "juror.bureauTransferDate is null");
        assertThat(statement.getAllValues().get(1)).contains("currentlyDeferred.deferredTo between");
        assertThat(statement.getAllValues().get(2)).contains("jurorPool.pool.poolNumber is null");
    }

    @ParameterizedTest
    @CsvSource({"17:59, wed, 2026-03-12", "18:00, thu, 2026-03-12"})
    void appliesTheThursdayTransferCutoff(LocalTime now, String runDay, LocalDate latestReturn) {
        LocalDate thursday = LocalDate.of(2026, 3, 5);
        PoolTransferWeekday rule = new PoolTransferWeekday();
        rule.setAdjustment("wed".equals(runDay) ? 1 : 0);
        when(transferDays.findByTransferDayAndRunDayIgnoreCase("thu", runDay)).thenReturn(Optional.of(rule));
        givenJpaQuery();
        when(query.getResultList()).thenReturn(List.of("415260301", "415260302"));

        try (MockedStatic<LocalDate> days = mockStatic(LocalDate.class, CALLS_REAL_METHODS);
             MockedStatic<LocalTime> times = mockStatic(LocalTime.class, CALLS_REAL_METHODS)) {
            days.when(LocalDate::now).thenReturn(thursday);
            times.when(LocalTime::now).thenReturn(now);

            assertThat(common.getPoolsTransferringNextWeekCount(COURT)).isEqualTo(2);
        }

        assertThat(generatedQuery()).contains("select distinct poolRequest.poolNumber", "poolRequest.returnDate <=",
            "juror.bureauTransferDate is null");
        verify(query).setParameter(anyInt(), eq(latestReturn));
    }

    @Test
    void doesNotLookUpTransfersOnAFriday() {
        LocalDate friday = LocalDate.of(2026, 3, 6);
        try (MockedStatic<LocalDate> dates = mockStatic(LocalDate.class, CALLS_REAL_METHODS)) {
            dates.when(LocalDate::now).thenReturn(friday);
            assertThat(common.getPoolsTransferringNextWeekCount(COURT)).isZero();
        }
        verifyNoInteractions(entityManager, transferDays);
    }

    @Test
    void returnsSummonsTotalsWithAssignedAndUnassignedCounts() {
        givenJpaQuery();
        when(query.getSingleResult()).thenReturn(new Object[]{12L, 5, 7, 10, 4, 8});

        Tuple totals = common.getAllSummonsCountsTuple(COURT);

        assertThat(totals.toArray()).containsExactly(12L, 5, 7, 10, 4, 8);
        assertThat(generatedQuery()).contains("sum(case", "staff is not null", "staff is null",
            "jurorPool.nextDate <", "juror.bureauTransferDate is null");
    }

    @Test
    void limitsTheAssignmentStatisticsToOpenUnassignedDigitalReplies() {
        givenJpaQuery();
        when(query.getSingleResult()).thenReturn(new Object[]{6L, 2L, 1L, 8L});

        Tuple statistics = digital.getAssignRepliesStatistics();

        assertThat(statistics.toArray()).containsExactly(6L, 2L, 1L, 8L);
        assertThat(generatedQuery()).contains("digitalResponse.staff is null", "digitalResponse.replyType.type =",
            "digitalResponse.juror.bureauTransferDate is null", "as awaitingInfo", "as allReplies");
    }

    @Test
    void groupsAssignmentStatisticsByActiveBureauUser() {
        givenJpaQuery();
        when(query.getResultList()).thenReturn(Collections.singletonList(new Object[]{
            OFFICER, "Sample Officer", 3L, 4L, 5L, 12L
        }));

        assertThat(digital.getAssignRepliesStatisticForUsers()).singleElement().satisfies(row ->
            assertThat(row.toArray()).containsExactly(OFFICER, "Sample Officer", 3L, 4L, 5L, 12L));
        assertThat(generatedQuery()).contains("group by user.username, user.name", "user.active =", "user.userType =");
    }

    @Test
    void groupsDigitalRepliesByDayWithinTheRequestedMonth() {
        givenJpaQuery();
        LocalDate month = LocalDate.of(2026, 3, 1);
        when(query.getResultList()).thenReturn(Collections.singletonList(new Object[]{month, 11L}));

        assertThat(digital.getDigitalSummonsRepliesForMonth(month)).singleElement()
            .satisfies(row -> assertThat(row.toArray()).containsExactly(month, 11L));

        assertThat(generatedQuery()).contains("digitalResponse.dateReceived >=", "digitalResponse.dateReceived <",
            "group by cast(digitalResponse.dateReceived as date)");
        verify(query).setParameter(anyInt(), eq(month.atStartOfDay()));
        verify(query).setParameter(anyInt(), eq(month.plusMonths(1).atStartOfDay()));
    }


    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void prefersDigitalRepliesAndFallsBackToPaper(boolean digitalFound) {
        givenJpaQuery();
        String juror = "123456789";
        AbstractJurorResponse response;
        if (digitalFound) {
            response = DigitalResponse.builder().jurorNumber(juror).build();
            when(query.getSingleResult()).thenReturn(response);
        } else {
            response = PaperResponse.builder().jurorNumber(juror).build();
            when(query.getSingleResult()).thenReturn(null, response);
        }

        assertThat(lookup.findByJurorNumber(juror)).isSameAs(response);

        ArgumentCaptor<String> statement = ArgumentCaptor.forClass(String.class);
        verify(entityManager, times(digitalFound ? 1 : 2)).createQuery(statement.capture());
        assertThat(statement.getAllValues().getFirst()).contains("digitalResponse.jurorNumber =",
            "digitalResponse.replyType.type =");
        if (!digitalFound) {
            assertThat(statement.getAllValues().getLast()).contains("paperResponse.jurorNumber =",
                "paperResponse.replyType.type =");
        }
    }

    @Test
    void looksUpAllRepliesForTheRequestedJurors() {
        givenJpaQuery();
        List<String> jurors = List.of("123456789", "123456780");
        JurorResponseCommon response = JurorResponseCommon.builder().jurorNumber(jurors.getFirst()).build();
        when(query.getResultList()).thenReturn(List.of(response));

        assertThat(lookup.findByJurorNumberIn(jurors)).containsExactly(response);

        assertThat(generatedQuery()).contains("jurorResponseCommon.jurorNumber in");
        verify(query).setParameter(anyInt(), eq(jurors));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void appliesTeamLeaderFiltersAndOrdersClosedResponsesNewestFirst(boolean teamLeader) {
        givenJpaQuery();
        JurorResponseRetrieveRequestDto request = new JurorResponseRetrieveRequestDto();
        request.setJurorNumber("123456789");
        request.setLastName("Example");
        request.setPoolNumber("415260301");
        request.setOfficerAssigned(OFFICER);
        request.setIsUrgent(teamLeader);
        request.setProcessingStatus(teamLeader ? List.of(ProcessingStatus.CLOSED) : List.of(ProcessingStatus.TODO));
        when(query.getSingleResult()).thenReturn(6L);
        when(query.getResultList()).thenReturn(Collections.singletonList(new Object[]{
            "123456789", "Sample", "Example", "ZZ1 1ZZ", ProcessingStatus.TODO,
            LocalDate.of(2026, 3, 2).atStartOfDay(), OFFICER, "415260301", "Example Court", "Digital"
        }));

        QueryResults<Tuple> result = lookup.retrieveJurorResponseDetails(request, teamLeader, 5);

        assertThat(result.getTotal()).isEqualTo(6);
        assertThat(result.getResults()).singleElement()
            .satisfies(row -> assertThat(row.get(0, String.class)).isEqualTo("123456789"));
        verify(query).setMaxResults(5);
        ArgumentCaptor<String> statement = ArgumentCaptor.forClass(String.class);
        verify(entityManager, times(2)).createQuery(statement.capture());
        String jpql = statement.getAllValues().getLast();
        assertThat(jpql).contains("juror.bureauTransferDate is null", "jurorResponseCommon.jurorNumber =",
            "lower(jurorResponseCommon.lastName) =", "jurorPool.pool.poolNumber =");
        if (teamLeader) {
            assertThat(jpql).contains("jurorResponseCommon.urgent =", "jurorResponseCommon.staff.username =",
                "order by jurorResponseCommon.dateReceived desc");
        } else {
            assertThat(jpql).doesNotContain("jurorResponseCommon.urgent =", "jurorResponseCommon.staff.username =")
                .contains("order by jurorResponseCommon.dateReceived asc");
        }
    }

    private void givenJpaQuery() {
        when(entityManager.getEntityManagerFactory()).thenReturn(entityManagerFactory);
        when(entityManagerFactory.getProperties()).thenReturn(Map.of());
        when(entityManager.createQuery(anyString())).thenReturn(query);
    }

    private String generatedQuery() {
        ArgumentCaptor<String> statement = ArgumentCaptor.forClass(String.class);
        verify(entityManager).createQuery(statement.capture());
        return statement.getValue();
    }

    private static MockedStatic<SecurityUtil> courtUser() {
        MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class);
        security.when(SecurityUtil::getActiveOwner).thenReturn(COURT);
        return security;
    }
}
