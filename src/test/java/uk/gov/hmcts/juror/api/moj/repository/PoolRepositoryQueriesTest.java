package uk.gov.hmcts.juror.api.moj.repository;

import com.querydsl.core.Tuple;
import com.querydsl.core.types.Projections;
import com.querydsl.core.types.dsl.CaseBuilder;
import com.querydsl.core.types.dsl.NumberExpression;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.moj.controller.request.ActivePoolFilterQuery;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolRequestedFilterQuery;
import uk.gov.hmcts.juror.api.moj.controller.response.PoolRequestActiveDataDto;
import uk.gov.hmcts.juror.api.moj.domain.IJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.PaginatedList;
import uk.gov.hmcts.juror.api.moj.domain.PoolRequest;
import uk.gov.hmcts.juror.api.moj.domain.PoolType;
import uk.gov.hmcts.juror.api.moj.domain.QJurorPool;
import uk.gov.hmcts.juror.api.moj.domain.QPoolRequest;
import uk.gov.hmcts.juror.api.moj.exception.MojException;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.TooManyMethods"})
class PoolRepositoryQueriesTest {

    private static final String COURT = "415";
    private static final String POOL_NUMBER = "415260301";
    private static final LocalDate START = LocalDate.of(2026, 3, 2);
    private static final QPoolRequest POOL = QPoolRequest.poolRequest;

    @Mock
    private EntityManager entityManager;
    @Mock
    private EntityManagerFactory entityManagerFactory;
    @Mock
    private Query resultQuery;

    private PoolRequestRepositoryImpl poolRepository;
    private ActivePoolsRepositoryImpl activeRepository;

    @BeforeEach
    void setUp() {
        poolRepository = new PoolRequestRepositoryImpl();
        poolRepository.entityManager = entityManager;
        activeRepository = new ActivePoolsRepositoryImpl();
        activeRepository.entityManager = entityManager;
    }

    @Test
    void mapsTheBureauPoolsAndAppliesTheCurrentCourtsScope() {
        givenQuery();
        when(resultQuery.getResultList()).thenReturn(List.of(bureauRow(pool(POOL_NUMBER, START, 12))));

        try (MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class)) {
            security.when(SecurityUtil::isCourt).thenReturn(true);
            security.when(SecurityUtil::getCourts).thenReturn(List.of(COURT, "416"));

            PaginatedList<PoolRequestActiveDataDto> results = activeRepository.getActivePoolRequests(filter("bureau"));

            assertThat(results.getData()).singleElement().satisfies(row -> {
                assertThat(row.getPoolNumber()).isEqualTo(POOL_NUMBER);
                assertThat(row.getRequestedFromBureau()).isEqualTo(8);
                assertThat(row.getConfirmedFromBureau()).isEqualTo(3);
                assertThat(row.getAttendanceDate()).isEqualTo(START);
            });
        }

        assertThat(statement()).contains("poolRequest.owner =", "poolRequest.courtLocation.locCode in", "group by");
        verify(resultQuery).setParameter(anyInt(), eq(List.of(COURT, "416")));
    }

    @Test
    void ordersUnderRespondedPoolsByAttendanceAndOmitsPoolsWithoutCapacity() {
        LocalDate today = LocalDate.now();
        givenQuery();
        when(resultQuery.getResultList()).thenReturn(List.of(
            bureauRow(pool("415260303", today.plusDays(20), 8)),
            bureauRow(pool("415260302", today.plusDays(35), 8)),
            bureauRow(pool("415260304", today.plusDays(1), 0)),
            bureauRow(pool(POOL_NUMBER, today.plusDays(2), 12))));

        try (MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class)) {
            security.when(SecurityUtil::isCourt).thenReturn(false);

            PaginatedList<PoolRequestActiveDataDto> results =
                activeRepository.getActivePoolUnderResponded(filter("bureau"));

            assertThat(results.getData()).extracting(PoolRequestActiveDataDto::getPoolNumber)
                .containsExactly(POOL_NUMBER, "415260303");
        }

        assertThat(statement()).contains("having poolRequest.numberRequested >", "poolRequest.returnDate <=");
    }

    @Test
    void mapsCourtPoolCapacityAndActualResponseCounts() {
        givenQuery();
        QJurorPool member = QJurorPool.jurorPool;
        NumberExpression<Integer> active = new CaseBuilder()
            .when(member.isActive.isTrue()).then(1).otherwise(0).sum().as("activeJurorCount");
        NumberExpression<Integer> responded = new CaseBuilder()
            .when(member.status.status.eq(IJurorStatus.RESPONDED))
            .then(1).otherwise(0).sum().as("respondedJurorCount");
        Tuple row = Projections.tuple(POOL.poolNumber, POOL.totalNoRequired, active, POOL.courtLocation.name,
            POOL.poolType.description, POOL.returnDate, responded)
            .newInstance(POOL_NUMBER, 25, 20, "Example Court", "Crown Court", START, 16);
        when(resultQuery.getResultList()).thenReturn(List.of(row));

        try (MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class)) {
            security.when(SecurityUtil::isBureau).thenReturn(true);

            PaginatedList<PoolRequestActiveDataDto> results = activeRepository.getActivePoolRequests(
                ActivePoolFilterQuery.builder().tab("court").pageNumber(1).pageLimit(10).build());

            assertThat(results.getData()).singleElement().satisfies(pool -> {
                assertThat(pool.getPoolCapacity()).isEqualTo(25);
                assertThat(pool.getJurorsInPool()).isEqualTo(20);
                assertThat(pool.getRespondedJurors()).isEqualTo(16);
                assertThat(pool.getCourtName()).isEqualTo("Example Court");
            });
        }
        assertThat(statement()).contains("activeJurorCount", "respondedJurorCount", "poolRequest.returnDate >");
    }

    @Test
    void rejectsUnknownPoolTabsBeforeQuerying() {
        assertThatThrownBy(() -> activeRepository.getActivePoolRequests(filter("other")))
            .isInstanceOf(MojException.BadRequest.class);
        assertThatThrownBy(() -> activeRepository.getActivePoolUnderResponded(filter("other")))
            .isInstanceOf(MojException.BadRequest.class);
        verifyNoInteractions(entityManager);
    }

    @Test
    void selectsTheLatestMatchingPoolNumberByDescendingSequence() {
        givenQuery();
        PoolRequest pool = pool(POOL_NUMBER, START, 12);
        when(resultQuery.getSingleResult()).thenReturn(pool);

        assertThat(poolRepository.findLatestPoolRequestByPoolNumberPrefix("4152603")).isSameAs(pool);

        assertThat(statement()).contains("poolRequest.poolNumber like", "order by poolRequest.poolNumber desc");
        verify(resultQuery).setMaxResults(1);
        verify(resultQuery).setParameter(anyInt(), eq("4152603%"));
    }

    @Test
    void returnsDistinctPoolNumbersAndAttendanceDatesForThePrefix() {
        givenQuery();
        when(resultQuery.getResultList()).thenReturn(Collections.singletonList(
            new Object[]{POOL_NUMBER, START}));

        assertThat(poolRepository.findAllPoolNumbersByPoolNumberPrefix("4152603")).singleElement()
            .satisfies(row -> assertThat(row.toArray()).containsExactly(POOL_NUMBER, START));

        assertThat(statement()).contains("select distinct poolRequest.poolNumber", "poolRequest.returnDate");
    }

    @Test
    void checksForAnActivePoolAndDeletesDependentCommentsBeforeThePool() {
        givenQuery();
        when(resultQuery.getResultStream()).thenReturn(Stream.of(pool(POOL_NUMBER, START, 12)));

        assertThat(poolRepository.isActive(POOL_NUMBER)).isTrue();
        assertThat(statement()).contains("poolRequest.newRequest =");

        Query commentDelete = mock(Query.class);
        Query poolDelete = mock(Query.class);
        when(entityManager.createQuery(startsWith("delete from PoolComment "))).thenReturn(commentDelete);
        when(entityManager.createQuery(startsWith("delete from PoolRequest "))).thenReturn(poolDelete);

        poolRepository.deletePoolRequestByPoolNumber(POOL_NUMBER);

        InOrder deletions = inOrder(commentDelete, poolDelete);
        deletions.verify(commentDelete).setParameter(anyInt(), eq(POOL_NUMBER));
        deletions.verify(commentDelete).executeUpdate();
        deletions.verify(poolDelete).setParameter(anyInt(), eq(POOL_NUMBER));
        deletions.verify(poolDelete).executeUpdate();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void appliesOwnerRestrictionDuringReassignment(boolean reassign) {
        givenQuery();

        assertThat(poolRepository.findActivePoolsForDateRange(COURT, COURT, START, START.plusDays(7), reassign))
            .isEmpty();

        String jpql = statement();
        assertThat(jpql).contains("poolRequest.returnDate >=", "poolRequest.returnDate <=",
            "poolRequest.nilPool =", "ACTIVE_POOL_MEMBERS");
        if (reassign) {
            assertThat(jpql).contains("poolRequest.owner =");
        } else {
            assertThat(jpql).doesNotContain("poolRequest.owner =");
        }
    }

    @Test
    void usesCreationDateForCourtCreatedPoolsWithoutARequestedCount() {
        givenQuery();
        LocalDateTime created = START.minusWeeks(2).atStartOfDay();

        assertThat(poolRepository.findActivePoolsForDateRangeWithCourtCreatedRestriction(
            COURT, COURT, START, created)).isEmpty();

        assertThat(statement()).contains("poolRequest.numberRequested is null", "poolRequest.dateCreated >=",
            "poolRequest.returnDate >=", "poolRequest.owner =");
        verify(resultQuery).setParameter(anyInt(), eq(created));
    }

    @Test
    void returnsTheRequestedPoolsWithTheCourtAndTypeDetails() {
        givenQuery();
        when(resultQuery.getSingleResult()).thenReturn(1L);
        when(resultQuery.getResultList()).thenReturn(List.of(pool(POOL_NUMBER, START, 12)));
        PoolRequestedFilterQuery filter = PoolRequestedFilterQuery.builder()
            .locCode(COURT).pageNumber(1).pageLimit(10).build();

        try (MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class)) {
            security.when(SecurityUtil::isBureau).thenReturn(true);

            assertThat(poolRepository.getPoolRequestList(filter).getData()).singleElement().satisfies(row -> {
                assertThat(row.getPoolNumber()).isEqualTo(POOL_NUMBER);
                assertThat(row.getAttendanceDate()).isEqualTo(START);
                assertThat(row.getPoolType()).isEqualTo("CRO");
                assertThat(row.getNumberRequested()).isEqualTo(8);
            });
        }
    }

    private void givenQuery() {
        when(entityManager.getEntityManagerFactory()).thenReturn(entityManagerFactory);
        when(entityManagerFactory.getProperties()).thenReturn(Map.of());
        when(entityManager.createQuery(anyString())).thenReturn(resultQuery);
    }

    private String statement() {
        ArgumentCaptor<String> statement = ArgumentCaptor.forClass(String.class);
        verify(entityManager).createQuery(statement.capture());
        return statement.getValue();
    }

    private static PoolRequest pool(String number, LocalDate date, int capacity) {
        CourtLocation court = new CourtLocation();
        court.setName("Example Court");
        court.setLocCode(COURT);
        PoolRequest pool = new PoolRequest();
        pool.setPoolNumber(number);
        pool.setNumberRequested(8);
        pool.setTotalNoRequired(capacity);
        pool.setReturnDate(date);
        pool.setCourtLocation(court);
        pool.setPoolType(new PoolType("CRO", "Crown Court"));
        return pool;
    }

    private static Tuple bureauRow(PoolRequest pool) {
        return Projections.tuple(POOL, ActivePoolsRepositoryImpl.CONFIRMED_FROM_BUREAU).newInstance(pool, 3);
    }

    private static ActivePoolFilterQuery filter(String tab) {
        return ActivePoolFilterQuery.builder().tab(tab).locCode(COURT).pageNumber(1).pageLimit(10).build();
    }
}
