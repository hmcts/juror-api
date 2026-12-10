package uk.gov.hmcts.juror.api.moj.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;
import uk.gov.hmcts.juror.api.TestUtils;
import uk.gov.hmcts.juror.api.config.bureau.BureauJwtPayload;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolEditRequestDto;
import uk.gov.hmcts.juror.api.moj.domain.HistoryCode;
import uk.gov.hmcts.juror.api.moj.domain.PoolComment;
import uk.gov.hmcts.juror.api.moj.domain.PoolHistory;
import uk.gov.hmcts.juror.api.moj.domain.PoolRequest;
import uk.gov.hmcts.juror.api.moj.exception.PoolEditException;
import uk.gov.hmcts.juror.api.moj.repository.PoolCommentRepository;
import uk.gov.hmcts.juror.api.moj.repository.PoolHistoryRepository;
import uk.gov.hmcts.juror.api.moj.repository.PoolRequestRepository;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.TooManyMethods")
class EditPoolServiceImplTest {

    private static final String POOL_NUMBER = "415260301";
    private static final String COURT_CODE = "415";
    private static final String BUREAU_OWNER = "400";
    private static final String OPERATOR = "test-operator";
    private static final String CHANGE_REASON = "Updated trial estimate";

    @Mock
    private PoolRequestRepository pools;
    @Mock
    private PoolHistoryRepository history;
    @Mock
    private PoolCommentRepository comments;
    @InjectMocks
    private EditPoolServiceImpl service;

    private PoolRequest pool;

    @BeforeEach
    void setUp() {
        pool = new PoolRequest();
        pool.setPoolNumber(POOL_NUMBER);
        pool.setNumberRequested(10);
        pool.setTotalNoRequired(20);
        CourtLocation court = new CourtLocation();
        court.setLocCode(COURT_CODE);
        pool.setCourtLocation(court);
    }

    @Test
    void updatesBureauRequestAndRecordsTheHistoryAndReason() {
        givenExistingPool();
        when(pools.findById(POOL_NUMBER)).thenReturn(Optional.of(pool));

        service.editPool(payload(BUREAU_OWNER), new PoolEditRequestDto(POOL_NUMBER, 12, null, CHANGE_REASON));

        assertThat(pool.getNumberRequested()).isEqualTo(12);
        assertThat(pool.getTotalNoRequired()).isEqualTo(20);
        verify(pools).saveAndFlush(pool);
        assertAudit("Jurors Requested changed from 10 to 12", 12);
    }

    @Test
    void recordsOnlyTheCommentWhenTheRequestedCountDoesNotChange() {
        givenExistingPool();
        when(pools.findById(POOL_NUMBER)).thenReturn(Optional.of(pool));

        service.editPool(payload(BUREAU_OWNER), new PoolEditRequestDto(POOL_NUMBER, 10, null, CHANGE_REASON));

        verify(pools, never()).saveAndFlush(pool);
        verifyNoInteractions(history);
        assertComment(10);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(ints = {-1, 21})
    void rejectsInvalidBureauCounts(Integer requested) {
        givenExistingPool();
        when(pools.findById(POOL_NUMBER)).thenReturn(Optional.of(pool));

        assertThatExceptionOfType(PoolEditException.InvalidNoUpdate.class).isThrownBy(() ->
            service.editPool(payload(BUREAU_OWNER),
                new PoolEditRequestDto(POOL_NUMBER, requested, null, CHANGE_REASON)));
        verifyNoInteractions(comments, history);
        verify(pools, never()).saveAndFlush(pool);
    }

    @Test
    void updatesCourtCapacityAndRecordsTheHistoryAndReason() {
        givenExistingPool();
        TestUtils.setUpMockAuthentication(COURT_CODE, OPERATOR, "1", List.of(COURT_CODE));

        try {
            service.editPool(payload(COURT_CODE), new PoolEditRequestDto(POOL_NUMBER, null, 25, CHANGE_REASON));
        } finally {
            SecurityContextHolder.clearContext();
        }

        assertThat(pool.getTotalNoRequired()).isEqualTo(25);
        assertThat(pool.getNumberRequested()).isEqualTo(10);
        assertThat(pool.getLastUpdate()).isNotNull();
        verify(pools).saveAndFlush(pool);
        assertAudit("Pool capacity changed from 20 to 25", 25);
    }

    @Test
    void rejectsCourtCapacitySmallerThanTheRequestedCount() {
        givenExistingPool();
        TestUtils.setUpMockAuthentication(COURT_CODE, OPERATOR, "1", List.of(COURT_CODE));

        try {
            assertThatExceptionOfType(PoolEditException.InvalidNoUpdate.class).isThrownBy(() ->
                service.editPool(payload(COURT_CODE), new PoolEditRequestDto(POOL_NUMBER, null, 9, CHANGE_REASON)));
        } finally {
            SecurityContextHolder.clearContext();
        }

        verifyNoInteractions(comments, history);
        verify(pools, never()).saveAndFlush(pool);
    }

    @Test
    void rejectsCapacityChangesForACourtOutsideTheUsersAssignedCourts() {
        givenExistingPool();
        TestUtils.setUpMockAuthentication("416", OPERATOR, "1", List.of("416"));

        try {
            assertThatExceptionOfType(PoolEditException.CannotEditPoolRequest.class).isThrownBy(() ->
                service.editPool(payload("416"), new PoolEditRequestDto(POOL_NUMBER, null, 25, CHANGE_REASON)));
        } finally {
            SecurityContextHolder.clearContext();
        }

        verifyNoInteractions(comments, history);
        verify(pools, never()).saveAndFlush(pool);
    }

    private void givenExistingPool() {
        when(pools.findByPoolNumber(POOL_NUMBER)).thenReturn(Optional.of(pool));
    }

    private void assertAudit(String changeText, int number) {
        ArgumentCaptor<PoolHistory> change = ArgumentCaptor.forClass(PoolHistory.class);
        verify(history).save(change.capture());
        assertThat(change.getValue().getHistoryCode()).isEqualTo(HistoryCode.PREQ);
        assertThat(change.getValue().getOtherInformation()).isEqualTo(changeText + "\nReason for change: "
            + CHANGE_REASON);
        assertThat(change.getValue().getPoolNumber()).isEqualTo(POOL_NUMBER);
        assertComment(number);
    }

    private void assertComment(int number) {
        ArgumentCaptor<PoolComment> comment = ArgumentCaptor.forClass(PoolComment.class);
        verify(comments).save(comment.capture());
        assertThat(comment.getValue().getUserId()).isEqualTo(OPERATOR);
        assertThat(comment.getValue().getPool()).isSameAs(pool);
        assertThat(comment.getValue().getNumberRequested()).isEqualTo(number);
        assertThat(comment.getValue().getComment()).isEqualTo(CHANGE_REASON);
    }

    private static BureauJwtPayload payload(String owner) {
        return BureauJwtPayload.builder().owner(owner).login(OPERATOR).build();
    }
}
