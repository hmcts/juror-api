package uk.gov.hmcts.juror.api.moj.repository;

import com.querydsl.core.types.Projections;
import com.querydsl.core.types.QTuple;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Query;
import org.hibernate.envers.AuditReader;
import org.hibernate.envers.AuditReaderFactory;
import org.hibernate.envers.query.AuditEntity;
import org.hibernate.envers.query.AuditQuery;
import org.hibernate.envers.query.AuditQueryCreator;
import org.hibernate.envers.query.criteria.AuditCriterion;
import org.hibernate.envers.query.criteria.AuditProperty;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.moj.controller.request.expense.UnpaidExpenseSummaryRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.request.jurormanagement.RetrieveAttendanceDetailsDto;
import uk.gov.hmcts.juror.api.moj.controller.response.expense.UnpaidExpenseSummaryResponseDto;
import uk.gov.hmcts.juror.api.moj.domain.Appearance;
import uk.gov.hmcts.juror.api.moj.domain.IJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.PaginatedList;
import uk.gov.hmcts.juror.api.moj.domain.PoliceCheck;
import uk.gov.hmcts.juror.api.moj.domain.QAppearance;
import uk.gov.hmcts.juror.api.moj.domain.QJuror;
import uk.gov.hmcts.juror.api.moj.enumeration.AppearanceStage;
import uk.gov.hmcts.juror.api.moj.enumeration.jurormanagement.JurorStatusGroup;
import uk.gov.hmcts.juror.api.moj.enumeration.jurormanagement.RetrieveAttendanceDetailsTag;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
// These tests exercise QueryDSL projections, JPA queries and Envers revisions through the same repository.
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.TooManyMethods", "PMD.CouplingBetweenObjects"})
class IAppearanceRepositoryImplTest {

    private static final String COURT = "415";
    private static final String JUROR = "123456789";
    private static final String POOL = "415260301";
    private static final LocalDate ATTENDANCE = LocalDate.of(2026, 3, 2);
    private static final LocalTime CHECKED_IN = LocalTime.of(9, 15);

    @Mock
    private EntityManager entityManager;
    @Mock
    private EntityManagerFactory entityManagerFactory;
    @Mock
    private Query query;
    @InjectMocks
    private IAppearanceRepositoryImpl repository;

    @BeforeEach
    void setUp() {
        lenient().when(entityManager.getEntityManagerFactory()).thenReturn(entityManagerFactory);
        lenient().when(entityManagerFactory.getProperties()).thenReturn(Map.of());
        lenient().when(entityManager.createQuery(anyString())).thenReturn(query);
    }

    @ParameterizedTest
    @EnumSource(value = JurorStatusGroup.class, names = {"ALL", "IN_WAITING", "PANELLED", "ON_TRIAL"})
    void mapsAppearanceDataAndRestrictsTheQueryToTheRequestedJuror(JurorStatusGroup group) {
        when(query.getResultList()).thenReturn(Collections.singletonList(new Object[] {
            JUROR, "Sample", "Juror", IJurorStatus.RESPONDED, CHECKED_IN, null,
            false, AppearanceStage.CHECKED_IN, PoliceCheck.ELIGIBLE, false
        }));

        assertThat(repository.getAppearanceRecords(COURT, ATTENDANCE, JUROR, group))
            .singleElement().satisfies(result -> {
                assertThat(result.getJurorNumber()).isEqualTo(JUROR);
                assertThat(result.getFirstName()).isEqualTo("Sample");
                assertThat(result.getLastName()).isEqualTo("Juror");
                assertThat(result.getCheckInTime()).isEqualTo(CHECKED_IN);
                assertThat(result.getCheckOutTime()).isNull();
                assertThat(result.getAppStage()).isEqualTo(AppearanceStage.CHECKED_IN);
                assertThat(result.getPoliceCheck()).isEqualTo(PoliceCheck.ELIGIBLE);
            });

        String jpql = generatedQuery();
        assertThat(jpql).contains("appearance.courtLocation.locCode =", "appearance.attendanceDate =",
            "appearance.jurorNumber =", "jurorPool.isActive =", "order by appearance.jurorNumber asc");
        switch (group) {
            case IN_WAITING -> assertThat(jpql).contains("appearance.attendanceAuditNumber is null",
                "panel.empanelledDate is null", "panel.returnDate is not null");
            case PANELLED -> assertThat(jpql).contains("panel.dateSelected is not null", "panel.dateSelected >");
            case ON_TRIAL -> assertThat(jpql).contains("panel.empanelledDate is not null", "panel.returnDate is null");
            default -> assertThat(jpql).doesNotContain("panel.dateSelected", "panel.empanelledDate");
        }
        verify(query).setParameter(anyInt(), eq(JUROR));
        verify(query, atLeastOnce()).setParameter(anyInt(), eq(ATTENDANCE));
    }

    @ParameterizedTest
    @CsvSource({
        "JUROR_NUMBER, appearance.jurorNumber =",
        "NOT_CHECKED_OUT, appearance.appearanceStage =",
        "CONFIRM_ATTENDANCE, appearance.appearanceConfirmed =",
        "PANELLED, panel.dateSelected is not null"
    })
    void appliesThePredicateForTheRequestedAttendanceAction(RetrieveAttendanceDetailsTag tag, String filter) {
        RetrieveAttendanceDetailsDto request = RetrieveAttendanceDetailsDto.builder()
            .commonData(new RetrieveAttendanceDetailsDto.CommonData(tag, ATTENDANCE, COURT))
            .juror(List.of(JUROR)).build();

        assertThat(repository.retrieveAttendanceDetails(request)).isEmpty();

        assertThat(generatedQuery()).contains(filter, "appearance.attendanceDate =", "jurorPool.isActive =");
    }

    @Test
    void onlyRetrievesNonAttendersWithoutAnAppearanceAtTheSameCourtAndDate() {
        RetrieveAttendanceDetailsDto.CommonData common = new RetrieveAttendanceDetailsDto.CommonData(
            RetrieveAttendanceDetailsTag.NOT_CHECKED_IN, ATTENDANCE, COURT);

        assertThat(repository.retrieveNonAttendanceDetails(common)).isEmpty();

        assertThat(generatedQuery()).contains("jurorPool.nextDate =", "juror.jurorNumber not in",
            "appearance.courtLocation.locCode =", "appearance.attendanceDate =");
    }

    @Test
    void groupsAvailableJurorsByPoolAndExcludesJurorsWhoHaveCheckedOut() {
        assertThat(repository.getAvailableJurors(COURT)).isEmpty();

        assertThat(generatedQuery()).contains("appearance.timeIn is not null", "appearance.timeOut is null",
            "panel.completed =", "group by poolRequest.poolNumber");
        verify(query).setParameter(anyInt(), eq(AppearanceStage.CHECKED_IN));
    }

    @Test
    void limitsCheckedInJurorsToTheRequestedPools() {
        assertThat(repository.getJurorsInPools(COURT, List.of(POOL), ATTENDANCE)).isEmpty();

        assertThat(generatedQuery()).contains("appearance.attendanceDate =", "jurorPool.pool.poolNumber =",
            "jurorPool.status.status =", "jurorPool.isActive =");
        verify(query).setParameter(anyInt(), eq(POOL));
        verify(query).setParameter(anyInt(), eq(AppearanceStage.CHECKED_IN));
    }

    @Test
    void returnsTheExpectedJurorsByTheirNextAttendanceDate() {
        when(query.getResultList()).thenReturn(List.of(JUROR));

        assertThat(repository.getExpectedJurorNumbers(COURT, ATTENDANCE)).containsExactly(JUROR);

        assertThat(generatedQuery()).contains("jurorPool.nextDate =", "jurorPool.status.status =");
        verify(query).setParameter(anyInt(), eq(IJurorStatus.RESPONDED));
    }

    @ParameterizedTest
    @CsvSource({"true, false, CHECKED_IN", "false, true, CHECKED_OUT", "true, true,"})
    void countsOnlyTheRequestedCheckInAndCheckOutStages(boolean checkedIn, boolean checkedOut, AppearanceStage stage) {
        when(query.getSingleResult()).thenReturn(8L);

        assertThat(repository.getCountJurorsCheckedInOut(COURT, ATTENDANCE, checkedIn, checkedOut)).isEqualTo(8);

        if (stage == null) {
            assertThat(generatedQuery()).contains("appearance.appearanceStage in");
            verify(query).setParameter(anyInt(), eq(List.of(AppearanceStage.CHECKED_IN, AppearanceStage.CHECKED_OUT)));
        } else {
            assertThat(generatedQuery()).contains("appearance.appearanceStage =");
            verify(query).setParameter(anyInt(), eq(stage));
        }
    }

    @Test
    void returnsZeroCheckedInOutWithoutExecutingAQueryWhenNoStagesAreSelected() {
        assertThat(repository.getCountJurorsCheckedInOut(COURT, ATTENDANCE, false, false)).isZero();

        verifyNoInteractions(query);
    }

    @ParameterizedTest
    @CsvSource({"true, true", "true, false", "false, true", "false, false"})
    void countsConfirmedRecordsAccordingToTheAttendanceAndTrialFlags(boolean includeNonAttendance,
                                                                    boolean includeOnTrial) {
        when(query.getSingleResult()).thenReturn(12L);

        assertThat(repository.getConfirmedAttendanceCountAtCourt(COURT, ATTENDANCE, includeNonAttendance,
            includeOnTrial))
            .isEqualTo(12);

        String jpql = generatedQuery();
        assertThat(jpql).contains("appearance.noShow is null", "appearance.appearanceStage in");
        if (includeNonAttendance) {
            assertThat(jpql).contains("or appearance.nonAttendanceDay =")
                .doesNotContain("appearance.nonAttendanceDay is null");
        } else {
            assertThat(jpql).contains("appearance.nonAttendanceDay is null or appearance.nonAttendanceDay =");
        }
        if (includeOnTrial) {
            assertThat(jpql).doesNotContain("appearance.trialNumber", "appearance.satOnJury");
        } else {
            assertThat(jpql).contains("appearance.trialNumber is null", "appearance.satOnJury is null");
        }
    }

    @Test
    void countsOnlyNonDraftExpensesForTheRequestedPaymentMethod() {
        when(query.getResultList()).thenReturn(List.of(JUROR));

        assertThat(repository.countPendingApproval(COURT, true)).isEqualTo(1);

        assertThat(generatedQuery()).contains("appearance.isDraftExpense =", "appearance.payCash =",
            "appearance.hideOnUnpaidExpenseAndReports =", "group by appearance.jurorNumber");
        verify(query).setParameter(anyInt(), eq(true));
    }

    @Test
    void mapsGroupedOutstandingExpensesToTheRequestedPage() {
        UnpaidExpenseSummaryRequestDto filter = UnpaidExpenseSummaryRequestDto.builder()
            .pageNumber(2).pageLimit(1).from(ATTENDANCE.minusDays(2)).to(ATTENDANCE).build();
        BigDecimal amount = new BigDecimal("12.50");
        QAppearance appearance = QAppearance.appearance;
        QJuror juror = QJuror.juror;
        QTuple projection = Projections.tuple(appearance.jurorNumber, appearance.poolNumber,
            juror.firstName, juror.lastName,
            UnpaidExpenseSummaryRequestDto.LAST_ATTENDANCE_DATE_EXPRESSION,
            UnpaidExpenseSummaryRequestDto.TOTAL_OUTSTANDING_EXPRESSION);
        when(query.getResultList()).thenReturn(List.of(
            projection.newInstance("123456780", POOL, "Other", "Juror", ATTENDANCE, amount),
            projection.newInstance(JUROR, POOL, "Sample", "Juror", ATTENDANCE, amount)));

        PaginatedList<UnpaidExpenseSummaryResponseDto> result = repository.findUnpaidExpenses(COURT, filter);

        assertThat(result.getCurrentPage()).isEqualTo(2);
        assertThat(result.getData()).singleElement().satisfies(row -> {
            assertThat(row.getPoolNumber()).isEqualTo(POOL);
            assertThat(row.getLastAttendanceDate()).isEqualTo(ATTENDANCE);
            assertThat(row.getTotalUnapproved()).isEqualByComparingTo(amount);
        });
        assertThat(generatedQuery()).contains("appearance.attendanceDate >=", "appearance.attendanceDate between",
            "sum(appearance.totalDue) - sum(appearance.totalPaid)", "group by appearance.jurorNumber");
    }

    @Test
    void returnsZeroIfTheAbsentCountHasNoResult() {
        assertThat(repository.getAbsentCountAtCourt(COURT, ATTENDANCE.minusDays(2), ATTENDANCE)).isZero();

        assertThat(generatedQuery()).contains("appearance.noShow =", "appearance.attendanceDate >=",
            "appearance.attendanceDate <=");
    }

    @Test
    void excludesOtherCourtsAndNonAttendanceFromTheCountsOfUnconfirmedJurors() {
        when(query.getSingleResult()).thenReturn(3L);

        assertThat(repository.getUnconfirmedAttendanceCountAtCourt(COURT)).isEqualTo(3);
        assertThat(repository.getUnconfirmedAttendanceCountForJurorsAtCourt(List.of(JUROR), COURT)).isEqualTo(3);

        ArgumentCaptor<String> statements = ArgumentCaptor.forClass(String.class);
        verify(entityManager, times(2)).createQuery(statements.capture());
        assertThat(statements.getAllValues()).allSatisfy(statement -> assertThat(statement)
            .contains("appearance.courtLocation.locCode =", "appearance.noShow is null",
                "appearance.nonAttendanceDay is null"));
        assertThat(statements.getAllValues().getLast()).contains("appearance.jurorNumber =");
        verify(query).setParameter(anyInt(), eq(JUROR));
    }

    @ParameterizedTest
    @CsvSource({"3, 128", "4, 256"})
    void readsTheAppearanceFromTheSpecifiedFinancialAuditRevision(long appearanceVersion, long financialAuditId) {
        AuditReader reader = mock(AuditReader.class);
        AuditQueryCreator creator = mock(AuditQueryCreator.class);
        AuditQuery revision = mock(AuditQuery.class, RETURNS_SELF);
        Appearance appearance = Appearance.builder().jurorNumber(JUROR).attendanceDate(ATTENDANCE).build();
        when(reader.createQuery()).thenReturn(creator);
        when(creator.forRevisionsOfEntity(Appearance.class, true, false)).thenReturn(revision);
        when(revision.getSingleResult()).thenReturn(appearance);

        try (MockedStatic<AuditReaderFactory> factory = mockStatic(AuditReaderFactory.class);
             MockedStatic<AuditEntity> auditEntity = mockStatic(AuditEntity.class)) {
            factory.when(() -> AuditReaderFactory.get(entityManager)).thenReturn(reader);
            List<AuditCriterion> expectedCriteria = List.of(
                givenAuditCriterion(auditEntity, "jurorNumber", JUROR),
                givenAuditCriterion(auditEntity, "locCode", COURT),
                givenAuditCriterion(auditEntity, "attendanceDate", ATTENDANCE),
                givenAuditCriterion(auditEntity, "version", appearanceVersion),
                givenAuditCriterion(auditEntity, "financialAudit", financialAuditId));

            assertThat(repository.findByJurorNumberAndLocCodeAndAttendanceDateAndVersionAndFinancialAudit(
                JUROR, COURT, ATTENDANCE, appearanceVersion, financialAuditId)).containsSame(appearance);

            ArgumentCaptor<AuditCriterion> criteria = ArgumentCaptor.forClass(AuditCriterion.class);
            verify(revision, times(expectedCriteria.size())).add(criteria.capture());
            assertThat(criteria.getAllValues()).containsExactlyInAnyOrderElementsOf(expectedCriteria);
        }
    }

    private static AuditCriterion givenAuditCriterion(MockedStatic<AuditEntity> auditEntity, String propertyName,
                                                     Object value) {
        AuditProperty<Object> property = mock();
        AuditCriterion criterion = mock(AuditCriterion.class);
        auditEntity.when(() -> AuditEntity.property(propertyName)).thenReturn(property);
        when(property.eq(value)).thenReturn(criterion);
        return criterion;
    }

    @Test
    void countsTrialAttendanceUsingTheJuryAuditAndExcludingAbsences() {
        assertThat(repository.getTrialsWithAttendanceCount(COURT, ATTENDANCE)).isEmpty();

        assertThat(generatedQuery()).contains("appearance.attendanceType not in",
            "appearance.attendanceAuditNumber like", "group by panel.trial.trialNumber");
        verify(query).setParameter(anyInt(), eq("J%"));
    }

    @Test
    void scopesUnconfirmedJurorsToActiveMembershipsOwnedByTheCurrentCourt() {
        try (MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class)) {
            security.when(SecurityUtil::getActiveOwner).thenReturn(COURT);

            assertThat(repository.getUnconfirmedJurors(COURT, ATTENDANCE)).isEmpty();
        }
        assertThat(generatedQuery()).contains("appearance.appearanceConfirmed =", "jurorPool.isActive =",
            "jurorPool.owner =", "appearance.appearanceStage in");
    }

    @Test
    void returnsOnlyPositiveUnpaidExpenses() {
        assertThat(repository.getUnpaidAttendancesAtCourt(COURT)).isEmpty();

        assertThat(generatedQuery()).contains("appearance.totalDue >", "appearance.appearanceStage in",
            "appearance.courtLocation.locCode =");
    }

    @Test
    void returnsDistinctJurorsWhoAttendedAndCompletedServiceOnTheSameDay() {
        when(query.getResultList()).thenReturn(List.of(JUROR));

        assertThat(repository.getCompletedJurorsAtCourt(COURT, ATTENDANCE)).containsExactly(JUROR);

        assertThat(generatedQuery()).contains("select distinct appearance.jurorNumber",
            "appearance.attendanceDate =", "juror.completionDate =", "jurorPool.isActive =");
        verify(query).setParameter(anyInt(), eq(IJurorStatus.COMPLETED));
    }

    @Test
    void aggregatesWeekendAndHolidayAttendanceByCourt() {
        LocalDate saturday = LocalDate.of(2026, 3, 7);
        LocalDate sunday = saturday.plusDays(1);
        LocalDate holiday = sunday.plusDays(1);
        BigDecimal paid = new BigDecimal("30.50");
        when(query.getResultList()).thenReturn(Collections.singletonList(
            new Object[] {"Example Court", COURT, 2, 3, 1, paid}));

        assertThat(repository.getAllWeekendAttendances(List.of(saturday), List.of(sunday), List.of(holiday),
            List.of(saturday, sunday, holiday))).singleElement().satisfies(row ->
                assertThat(row.toArray()).containsExactly("Example Court", COURT, 2, 3, 1, paid));

        assertThat(generatedQuery()).contains("sum(case", "sum(appearance.totalPaid)",
            "group by courtLocation.name, courtLocation.locCode");
        verify(query).setParameter(anyInt(), eq(List.of(saturday, sunday, holiday)));
    }

    private String generatedQuery() {
        ArgumentCaptor<String> statement = ArgumentCaptor.forClass(String.class);
        verify(entityManager).createQuery(statement.capture());
        return statement.getValue();
    }
}
