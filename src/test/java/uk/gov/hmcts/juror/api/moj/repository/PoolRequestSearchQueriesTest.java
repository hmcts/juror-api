package uk.gov.hmcts.juror.api.moj.repository;

import com.querydsl.core.QueryMetadata;
import com.querydsl.core.Tuple;
import com.querydsl.core.types.Order;
import com.querydsl.core.types.OrderSpecifier;
import com.querydsl.jpa.impl.JPAQuery;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.juror.domain.QCourtLocation;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolSearchRequestDto.PoolStage;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolSearchRequestDto.PoolStatus;
import uk.gov.hmcts.juror.api.moj.domain.QPoolRequest;
import uk.gov.hmcts.juror.api.moj.domain.QPoolType;
import uk.gov.hmcts.juror.api.moj.domain.SortDirection;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PoolRequestSearchQueriesTest {
    private static final QPoolRequest POOL = QPoolRequest.poolRequest;
    private static final QCourtLocation COURT = QCourtLocation.courtLocation;
    private static final LocalDate ATTENDANCE = LocalDate.of(2026, 3, 2);

    @Mock
    private EntityManager entityManager;
    @Mock
    private EntityManagerFactory entityManagerFactory;
    @InjectMocks
    private PoolRequestSearchQueries searches;

    @Test
    void groupsPoolResultsByThePoolAndItsDisplayFields() {
        when(entityManager.getEntityManagerFactory()).thenReturn(entityManagerFactory);
        when(entityManagerFactory.getProperties()).thenReturn(Map.of());

        JPAQuery<Tuple> query = searches.selectFromPoolRequest();

        assertThat(query.toString()).contains("left join JurorPool", "jurorPool.isActive is null",
            "ACTIVE_POOL_MEMBERS", "group by poolRequest.poolNumber", "poolRequest.nilPool");
        assertThat(query.getMetadata().getGroupBy()).contains(POOL.poolNumber, COURT.name,
            QPoolType.poolType1.description, POOL.returnDate, POOL.owner);
    }

    @Test
    void combinesTheExactSearchCriteriaWithTheCourtScope() {
        JPAQuery<Tuple> query = new JPAQuery<>();
        searches.addPoolNumberPredicate(query, "415260301");
        searches.addCourtLocationPredicate(query, "415");
        searches.addCourtUserPredicate(query, List.of("415", "416"));
        searches.addServiceStartDatePredicate(query, ATTENDANCE);
        searches.addPoolTypePredicate(query, List.of("CRO"));
        searches.addNilPoolPredicate(query, true);

        assertThat(query.getMetadata().getWhere()).isEqualTo(POOL.poolNumber.eq("415260301")
            .and(COURT.locCode.eq("415")).and(COURT.locCode.in("415", "416")).and(POOL.returnDate.eq(ATTENDANCE))
            .and(POOL.poolType.poolType.eq("CRO")).and(POOL.nilPool.isTrue()));
    }

    @Test
    void usesAPrefixForPartialPoolNumbersAndLeavesNilPoolsUnfilteredWhenTheFlagIsFalse() {
        JPAQuery<Tuple> query = new JPAQuery<>();
        searches.addPartialPoolNumberPredicate(query, "41526");
        searches.addNilPoolPredicate(query, false);

        assertThat(query.getMetadata().getWhere()).isEqualTo(POOL.poolNumber.startsWith("41526"));
    }

    @ParameterizedTest
    @CsvSource({
        "REQUESTED, poolRequest.newRequest !=, false",
        "ACTIVE, poolRequest.numberRequested >, true",
        "COMPLETED, poolRequest.returnDate <, true",
        "REQUESTED+ACTIVE,, true",
        "REQUESTED+COMPLETED, poolRequest.newRequest !=, true",
        "ACTIVE+COMPLETED, poolRequest.newRequest =, false"
    })
    void appliesTheStatusRulesBeforeOrAfterAggregationAsRequired(String statuses, String condition, boolean grouped) {
        JPAQuery<Tuple> query = new JPAQuery<>();
        List<PoolStatus> selected = Arrays.stream(statuses.split("\\+")).map(PoolStatus::valueOf).toList();

        searches.addPoolStatusPredicate(query, selected);

        QueryMetadata metadata = query.getMetadata();
        if (condition == null) {
            assertThat(metadata.getWhere()).isNull();
        } else {
            assertThat(metadata.getWhere().toString()).contains(condition);
        }
        if (grouped) {
            assertThat(metadata.getHaving().toString()).contains("sum", "jurorPool.status.status");
        } else {
            assertThat(metadata.getHaving()).isNull();
        }
    }

    @ParameterizedTest
    @EnumSource(PoolStage.class)
    void appliesAnOwnerFilterOnlyWhenExactlyOneStageIsRequested(PoolStage stage) {
        JPAQuery<Tuple> query = new JPAQuery<>();
        searches.addPoolStagePredicate(query, List.of(PoolStage.values()));
        assertThat(query.getMetadata().getWhere()).isNull();

        searches.addPoolStagePredicate(query, List.of(stage));

        assertThat(query.getMetadata().getWhere()).isEqualTo(
            stage == PoolStage.BUREAU ? POOL.owner.eq("400") : POOL.owner.ne("400"));
    }

    @ParameterizedTest
    @EnumSource(SortDirection.class)
    void ordersByBasicColumnsAndTheDerivedStageAndStatus(SortDirection direction) {
        JPAQuery<Tuple> query = new JPAQuery<>();
        searches.orderByStringColumn(query, POOL.poolNumber, direction);
        searches.orderByDateColumn(query, POOL.returnDate, direction);
        searches.orderByPoolStage(query, direction);
        searches.orderByPoolStatus(query, direction);

        List<OrderSpecifier<?>> order = query.getMetadata().getOrderBy();
        assertThat(order).extracting(OrderSpecifier::getOrder)
            .containsOnly(direction == SortDirection.ASC ? Order.ASC : Order.DESC);
        assertThat(order.get(0).getTarget()).isEqualTo(POOL.poolNumber);
        assertThat(order.get(1).getTarget()).isEqualTo(POOL.returnDate);
        assertThat(order.get(2).getTarget().toString()).contains("case", "poolRequest.owner");
        assertThat(order.get(3).getTarget().toString()).contains("case", "poolRequest.newRequest",
            "poolRequest.nilPool", "jurorPool_status.status");
    }
}
