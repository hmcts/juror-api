package uk.gov.hmcts.juror.api.moj.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.moj.controller.request.JurorPoolSearch;
import uk.gov.hmcts.juror.api.moj.domain.IJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.QJurorPool;
import uk.gov.hmcts.juror.api.moj.enumeration.AppearanceStage;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.TooManyMethods")
class JurorPoolAttendanceQueriesTest {

    private static final String JUROR = "123456789";
    private static final String COURT = "415";
    private static final String POOL = "415260301";
    private static final LocalDate START = LocalDate.of(2026, 3, 2);

    @Mock
    private EntityManager entityManager;
    @Mock
    private EntityManagerFactory entityManagerFactory;
    @Mock
    private Query query;
    @InjectMocks
    private JurorPoolRepositoryImpl repository;

    @BeforeEach
    void setUp() {
        when(entityManager.getEntityManagerFactory()).thenReturn(entityManagerFactory);
        when(entityManagerFactory.getProperties()).thenReturn(Map.of());
        when(entityManager.createQuery(anyString())).thenReturn(query);
    }

    @Test
    void findsTheLatestSequenceForThePoolNumberPrefix() {
        JurorPool jurorPool = new JurorPool();
        jurorPool.setPoolSequence("0040");
        when(query.getSingleResult()).thenReturn(jurorPool);

        assertThat(repository.findLatestPoolSequence("4152603")).isEqualTo("0040");

        assertThat(statement()).contains("poolRequest.poolNumber like", "order by jurorPool.poolSequence desc");
        verify(query).setParameter(anyInt(), eq("4152603%"));
        verify(query).setMaxResults(1);
    }

    @Test
    void looksUpAnActivePoolMembershipByJurorAndCourt() {
        JurorPool membership = new JurorPool();
        CourtLocation court = new CourtLocation();
        court.setLocCode(COURT);
        when(query.getSingleResult()).thenReturn(membership);

        assertThat(repository.findByJurorNumberAndIsActiveAndCourt(JUROR, true, court)).isSameAs(membership);
        assertThat(statement()).contains("jurorPool.juror.jurorNumber =", "jurorPool.isActive =",
            "poolRequest.courtLocation =");
        verify(query).setParameter(anyInt(), eq(court));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void limitsPoolMembershipQueriesToTheRequestedJurorsAndStatuses(boolean restrictStatus) {
        CourtLocation court = new CourtLocation();
        court.setLocCode(COURT);
        List<String> jurors = List.of(JUROR, "123456780");
        List<Integer> statuses = List.of(IJurorStatus.SUMMONED, IJurorStatus.RESPONDED);

        List<JurorPool> matches = restrictStatus
            ? repository.findByJurorNumberInAndIsActiveAndPoolNumberAndCourtAndStatusIn(
                jurors, true, POOL, court, statuses)
            : repository.findByJurorNumberInAndIsActiveAndPoolNumberAndCourt(jurors, true, POOL, court);

        assertThat(matches).isEmpty();
        String jpql = statement();
        assertThat(jpql).contains("jurorPool.juror.jurorNumber in", "poolRequest.poolNumber =",
            "poolRequest.courtLocation =", "jurorPool.isActive =");
        if (restrictStatus) {
            verify(query).setParameter(anyInt(), eq(statuses));
        } else {
            assertThat(jpql).doesNotContain("jurorPool.status.status");
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void looksUpOnCallJurorsWithinTheCourtAndOptionalPool(boolean forPool) {
        assertThat(repository.findJurorsOnCallAtCourtLocation(COURT, forPool ? List.of(POOL) : List.of())).isEmpty();

        String jpql = statement();
        assertThat(jpql).contains("jurorPool.onCall =", "jurorPool.status.status =",
            "poolRequest.courtLocation.locCode =");
        if (forPool) {
            assertThat(jpql).contains("jurorPool.pool.poolNumber =");
        } else {
            assertThat(jpql).doesNotContain("jurorPool.pool.poolNumber =");
        }
    }

    @Test
    void excludesJurorsCurrentlyCheckedInFromTheOtherJurorsList() {
        JurorPool alreadyCheckedIn = new JurorPool();
        when(query.getResultList()).thenReturn(List.of(alreadyCheckedIn), List.of());

        assertThat(repository.findJurorsNotInAttendanceAtCourtLocation(COURT, List.of(POOL))).isEmpty();

        ArgumentCaptor<String> statements = ArgumentCaptor.forClass(String.class);
        verify(entityManager, times(2)).createQuery(statements.capture());
        assertThat(statements.getAllValues().getFirst()).contains("appearance.appearanceStage =",
            "jurorPool.onCall is null");
        assertThat(statements.getValue()).contains("jurorPool <>", "jurorPool.onCall is null");
        verify(query).setParameter(anyInt(), eq(alreadyCheckedIn));
        verify(query).setParameter(anyInt(), eq(AppearanceStage.CHECKED_IN));
    }

    @Test
    void includesTheJurorAttendanceAndNextDueDateInTheDismissalList() {
        assertThat(repository.getJurorsToDismiss(List.of(POOL), List.of(JUROR), COURT)).isEmpty();

        assertThat(statement()).contains("as attending", "as checked_in", "as next_due_at_court",
            "jurorPool.juror.jurorNumber =", "jurorPool.pool.poolNumber =", "poolRequest.courtLocation.locCode =");
        verify(query).setParameter(anyInt(), eq(JUROR));
    }

    @Test
    void usesTheSuppliedSearchCriteriaAndOwnerAndMapsThePage() {
        final JurorPoolSearch search = JurorPoolSearch.builder().jurorName("Sample").jurorNumber("123")
            .postcode("zz1 1zz").poolNumber("4152603").jurorStatus(IJurorStatus.RESPONDED)
            .pageNumber(1).pageLimit(5).build();
        JurorPool membership = new JurorPool();
        membership.setPoolSequence("0012");
        when(query.getSingleResult()).thenReturn(1L);
        when(query.getResultList()).thenReturn(List.of(membership));

        assertThat(repository.findJurorPoolsBySearch(search, COURT,
            result -> result.where(QJurorPool.jurorPool.isActive.isTrue()), JurorPool::getPoolSequence, 500L)
            .getData()).containsExactly("0012");

        ArgumentCaptor<String> statements = ArgumentCaptor.forClass(String.class);
        verify(entityManager, times(2)).createQuery(statements.capture());
        assertThat(statements.getValue()).contains("jurorPool.owner =", "jurorPool.isActive =",
            "jurorPool.status.status =", "juror.postcode =", "jurorPool.pool.poolNumber like");
        verify(query, times(2)).setParameter(anyInt(), eq("ZZ1 1ZZ"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void countsUpcomingAttendanceWithAnOptionalReasonableAdjustmentFilter(boolean adjustments) {
        when(query.getSingleResult()).thenReturn(7L);
        try (MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class)) {
            security.when(SecurityUtil::getActiveOwner).thenReturn(COURT);

            assertThat(repository.getCountJurorsDueToAttendCourt(COURT, START, START.plusDays(6), adjustments))
                .isEqualTo(7);
        }

        String jpql = statement();
        assertThat(jpql).contains("jurorPool.nextDate between", "jurorPool.owner =", "jurorPool.isActive =");
        if (adjustments) {
            assertThat(jpql).contains("jurorPool.juror.reasonableAdjustmentCode is not null");
        } else {
            assertThat(jpql).doesNotContain("reasonableAdjustmentCode");
        }
    }

    @Test
    void groupsIncompleteServiceCountsByCourtAndLimitsTheResults() {
        when(query.getResultList()).thenReturn(Collections.singletonList(new Object[]{"Example Court", COURT, 15L}));

        assertThat(repository.getIncompleteServiceCountsByCourt()).singleElement().satisfies(row ->
            assertThat(row.toArray()).containsExactly("Example Court", COURT, 15L));

        assertThat(statement()).contains("group by courtLocation.name, courtLocation.locCode",
            "having count(jurorPool) >=", "order by count(jurorPool) desc");
        verify(query).setMaxResults(10);
    }

    private String statement() {
        ArgumentCaptor<String> statement = ArgumentCaptor.forClass(String.class);
        verify(entityManager).createQuery(statement.capture());
        return statement.getValue();
    }
}
