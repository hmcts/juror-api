package uk.gov.hmcts.juror.api.moj.service;

import com.querydsl.core.QueryResults;
import com.querydsl.core.Tuple;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.core.types.Projections;
import com.querydsl.jpa.impl.JPAQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Answers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.juror.domain.QCourtLocation;
import uk.gov.hmcts.juror.api.moj.controller.request.CoronerPoolFilterRequestQuery;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolSearchRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolSearchRequestDto.PoolStage;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolSearchRequestDto.PoolStatus;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolSearchRequestDto.SortColumn;
import uk.gov.hmcts.juror.api.moj.controller.response.PoolRequestSearchListDto;
import uk.gov.hmcts.juror.api.moj.domain.FilterCoronerPool;
import uk.gov.hmcts.juror.api.moj.domain.PaginatedList;
import uk.gov.hmcts.juror.api.moj.domain.QCoronerPool;
import uk.gov.hmcts.juror.api.moj.domain.QPoolRequest;
import uk.gov.hmcts.juror.api.moj.domain.QPoolType;
import uk.gov.hmcts.juror.api.moj.domain.SortDirection;
import uk.gov.hmcts.juror.api.moj.domain.SortMethod;
import uk.gov.hmcts.juror.api.moj.repository.CoronerPoolRepository;
import uk.gov.hmcts.juror.api.moj.repository.PoolRequestRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.ExcessiveImports")
class PoolRequestSearchServiceImplTest {

    private static final String POOL_NUMBER = "415260301";
    private static final String COURT_CODE = "415";
    private static final LocalDate SERVICE_DATE = LocalDate.of(2026, 3, 2);

    @Mock
    private PoolRequestRepository pools;
    @Mock
    private CoronerPoolRepository coronerPools;
    @Mock(answer = Answers.RETURNS_SELF)
    private JPAQuery<Tuple> query;
    @InjectMocks
    private PoolRequestSearchServiceImpl service;

    private PoolSearchRequestDto request;

    @BeforeEach
    void setUp() {
        request = new PoolSearchRequestDto();
    }

    @Test
    void rejectsARequestWithoutAnyBasicSearchCriteria() {
        request.setLocCode("");
        request.setPoolStatus(List.of(PoolStatus.ACTIVE));

        assertThatIllegalArgumentException()
            .isThrownBy(() -> service.searchForPoolRequest(request, List.of(COURT_CODE)))
            .withMessageContaining("At least one basic search criteria");
        verifyNoInteractions(pools, coronerPools);
    }

    @Test
    void appliesFullPoolNumberAndAdvancedFiltersAndReturnsThePage() {
        request.setPoolNumber(POOL_NUMBER);
        request.setServiceStartDate(SERVICE_DATE);
        request.setPoolStage(List.of(PoolStage.BUREAU));
        request.setPoolStatus(List.of(PoolStatus.REQUESTED));
        request.setPoolType(List.of("CRO"));
        request.setIsNilPool(false);
        request.setOffset(2);

        Tuple tuple = mock(Tuple.class);
        when(tuple.get(0, String.class)).thenReturn(POOL_NUMBER);
        when(tuple.get(1, String.class)).thenReturn("400");
        when(tuple.get(2, String.class)).thenReturn("EXAMPLE COURT");
        when(tuple.get(3, String.class)).thenReturn("CROWN");
        when(tuple.get(4, LocalDate.class)).thenReturn(SERVICE_DATE);
        when(tuple.get(5, Character.class)).thenReturn('Y');
        when(tuple.get(6, Integer.class)).thenReturn(0);
        when(tuple.get(7, Integer.class)).thenReturn(12);
        when(tuple.get(8, Boolean.class)).thenReturn(false);
        when(pools.selectFromPoolRequest()).thenReturn(query);
        when(query.fetchResults()).thenReturn(new QueryResults<>(List.of(tuple), 25L, 50L, 51));

        PoolRequestSearchListDto results = service.searchForPoolRequest(request, List.of(COURT_CODE));

        assertThat(results.getResultsCount()).isEqualTo(51);
        assertThat(results.getData()).singleElement().satisfies(pool -> {
            assertThat(pool.getPoolNumber()).isEqualTo(POOL_NUMBER);
            assertThat(pool.getCourtName()).isEqualTo("Example Court");
            assertThat(pool.getPoolStatus()).isEqualTo("Requested");
            assertThat(pool.getPoolStage()).isEqualTo("With the Bureau");
            assertThat(pool.getServiceStartDate()).isEqualTo(SERVICE_DATE);
        });

        verify(query).limit(25);
        verify(query).offset(50);
        verify(pools).addPoolNumberPredicate(query, POOL_NUMBER);
        verify(pools).addCourtUserPredicate(query, List.of(COURT_CODE));
        verify(pools).addServiceStartDatePredicate(query, SERVICE_DATE);
        verify(pools).addPoolStagePredicate(query, List.of(PoolStage.BUREAU));
        verify(pools).addPoolStatusPredicate(query, List.of(PoolStatus.REQUESTED));
        verify(pools).addPoolTypePredicate(query, List.of("CRO"));
        verify(pools).addNilPoolPredicate(query, false);
        verify(pools).orderByDateColumn(query, QPoolRequest.poolRequest.returnDate, SortDirection.DESC);
    }

    @Test
    void usesTheCourtCodeAsThePoolPrefixWhenNoPoolNumberIsGiven() {
        request.setLocCode(COURT_CODE);
        request.setPoolStage(List.of(PoolStage.values()));
        request.setPoolStatus(List.of(PoolStatus.values()));
        givenEmptyPoolResults();

        PoolRequestSearchListDto results = service.searchForPoolRequest(request, List.of());

        assertThat(results.getData()).isEmpty();
        assertThat(results.getResultsCount()).isZero();
        verify(pools).addCourtLocationPredicate(query, COURT_CODE);
        verify(pools).addPartialPoolNumberPredicate(query, COURT_CODE);
        verify(pools, never()).addPoolStatusPredicate(query, request.getPoolStatus());
        verify(pools, never()).addPoolStagePredicate(query, request.getPoolStage());
    }

    @ParameterizedTest
    @MethodSource("sortOrders")
    void appliesRequestedSortOrder(SortColumn column, BiConsumer<PoolRequestRepository, JPAQuery<Tuple>> verifier) {
        request.setPoolNumber("415260");
        request.setSortColumn(column);
        request.setSortDirection(SortDirection.ASC);
        givenEmptyPoolResults();

        service.searchForPoolRequest(request, List.of());

        verify(pools).addPartialPoolNumberPredicate(query, "415260");
        verifier.accept(verify(pools), query);
    }

    @Test
    @SuppressWarnings("PMD.UnnecessaryVarargsArrayCreation") // Verify the varargs overload used by PaginationUtil.
    void mapsCoronerPoolRowsWithTheRequestedPageAndSort() {
        QCoronerPool pool = QCoronerPool.coronerPool;
        CoronerPoolFilterRequestQuery filter = CoronerPoolFilterRequestQuery.builder()
            .pageNumber(3).pageLimit(2).sortField(CoronerPoolFilterRequestQuery.SortField.REQUESTED_DATE)
            .sortMethod(SortMethod.DESC).build();
        Tuple tuple = Projections.tuple(pool.poolNumber, pool.courtLocation.locCourtName, pool.requestDate, pool.name)
            .newInstance("926030001", "Example Court", SERVICE_DATE, "Sample requester");
        when(coronerPools.fetchFilteredCoronerPools(filter)).thenReturn(query);
        when(query.fetchResults()).thenReturn(new QueryResults<>(List.of(tuple), 2L, 4L, 5));

        PaginatedList<FilterCoronerPool> results = service.searchForCoronerPools(filter);

        assertThat(results.getCurrentPage()).isEqualTo(3);
        assertThat(results.getTotalItems()).isEqualTo(5);
        assertThat(results.getData()).singleElement().satisfies(row -> {
            assertThat(row.getPoolNumber()).isEqualTo("926030001");
            assertThat(row.getCourtName()).isEqualTo("Example Court");
            assertThat(row.getRequestedDate()).isEqualTo(SERVICE_DATE);
            assertThat(row.getRequestedBy()).isEqualTo("Sample requester");
        });
        verify(query).limit(2);
        verify(query).offset(4);
        verify(query).orderBy(new OrderSpecifier<?>[]{pool.requestDate.desc()});
    }

    private void givenEmptyPoolResults() {
        when(pools.selectFromPoolRequest()).thenReturn(query);
        when(query.fetchResults()).thenReturn(QueryResults.emptyResults());
    }

    private static Stream<Arguments> sortOrders() {
        return Stream.of(
            sort(SortColumn.POOL_NO, (repo, query) ->
                repo.orderByStringColumn(query, QPoolRequest.poolRequest.poolNumber, SortDirection.ASC)),
            sort(SortColumn.COURT_NAME, (repo, query) ->
                repo.orderByStringColumn(query, QCourtLocation.courtLocation.name, SortDirection.ASC)),
            sort(SortColumn.POOL_STAGE, (repo, query) -> repo.orderByPoolStage(query, SortDirection.ASC)),
            sort(SortColumn.POOL_STATUS, (repo, query) -> repo.orderByPoolStatus(query, SortDirection.ASC)),
            sort(SortColumn.POOL_TYPE, (repo, query) ->
                repo.orderByStringColumn(query, QPoolType.poolType1.description, SortDirection.ASC)),
            sort(SortColumn.START_DATE, (repo, query) ->
                repo.orderByDateColumn(query, QPoolRequest.poolRequest.returnDate, SortDirection.ASC)));
    }

    private static Arguments sort(SortColumn column, BiConsumer<PoolRequestRepository, JPAQuery<Tuple>> verifier) {
        return Arguments.of(column, verifier);
    }
}
