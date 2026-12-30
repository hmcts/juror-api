package uk.gov.hmcts.juror.api.moj.repository.trial;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.moj.controller.request.trial.TrialSearch;
import uk.gov.hmcts.juror.api.moj.domain.IJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.trial.Panel;
import uk.gov.hmcts.juror.api.moj.domain.trial.Trial;
import uk.gov.hmcts.juror.api.moj.enumeration.HistoryCodeMod;
import uk.gov.hmcts.juror.api.moj.enumeration.trial.PanelResult;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrialAndPanelQueriesTest {

    private static final String COURT = "415";
    private static final String TRIAL_NUMBER = "T20260001";
    private static final String JUROR = "123456789";
    private static final LocalDate ATTENDANCE = LocalDate.of(2026, 3, 2);

    @Mock
    private EntityManager entityManager;
    @Mock
    private EntityManagerFactory entityManagerFactory;
    @Mock
    private Query query;

    private ITrialRepositoryImpl trials;
    private PanelRepositoryImpl panels;

    @BeforeEach
    void setUp() {
        when(entityManager.getEntityManagerFactory()).thenReturn(entityManagerFactory);
        when(entityManagerFactory.getProperties()).thenReturn(Map.of());
        when(entityManager.createQuery(anyString())).thenReturn(query);
        trials = new ITrialRepositoryImpl();
        trials.entityManager = entityManager;
        panels = new PanelRepositoryImpl();
        panels.entityManager = entityManager;
    }

    @Test
    void returnsOnlyActiveTrialsAtTheRequestedCourt() {
        Trial trial = mock(Trial.class);
        when(query.getResultList()).thenReturn(List.of(trial));

        assertThat(trials.getListOfActiveTrials(COURT)).containsExactly(trial);

        assertThat(statement()).contains("trial.courtLocation.locCode =", "trial.trialEndDate is null");
        verify(query).setParameter(anyInt(), eq(COURT));
    }

    @Test
    void pagesTheSearchWithinTheUsersAssignedCourts() {
        TrialSearch search = TrialSearch.builder().trialNumber(TRIAL_NUMBER).isActive(true)
            .pageNumber(2).pageLimit(3).build();
        Trial trial = mock(Trial.class);
        when(trial.getTrialNumber()).thenReturn(TRIAL_NUMBER);
        when(query.getSingleResult()).thenReturn(4L);
        when(query.getResultList()).thenReturn(List.of(trial));

        try (MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class)) {
            security.when(SecurityUtil::getCourts).thenReturn(List.of(COURT, "416"));

            assertThat(trials.getListOfTrials(search, Trial::getTrialNumber).getData()).containsExactly(TRIAL_NUMBER);
        }
        ArgumentCaptor<String> statement = ArgumentCaptor.forClass(String.class);
        verify(entityManager, times(2)).createQuery(statement.capture());
        assertThat(statement.getValue()).contains("trial.courtLocation.locCode in", "trial.trialEndDate is null",
            "order by trial.trialNumber desc");
        verify(query).setFirstResult(3);
        verify(query).setMaxResults(3);
    }

    @Test
    void countsTrialMembersPresentOnTheSelectedServiceDate() {
        assertThat(trials.getActiveTrialsWithJurorCount(COURT, ATTENDANCE)).isEmpty();

        assertThat(statement()).contains("appearance.attendanceDate =", "appearance.attendanceAuditNumber like",
            "trial.trialStartDate <=", "trial.trialEndDate >=", "panel.empanelledDate is not null",
            "panel.returnDate >", "group by trial.trialNumber");
        verify(query, atLeastOnce()).setParameter(anyInt(), eq(ATTENDANCE));
    }

    @Test
    void mapsReturnedJurorsPreviouslyEmpanelledOnTheTrial() {
        when(query.getResultList()).thenReturn(Collections.singletonList(
            new Object[]{JUROR, "Sample", "Juror", "Responded"}));

        try (MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class)) {
            security.when(SecurityUtil::getActiveOwner).thenReturn(COURT);

            assertThat(trials.getReturnedJurors(TRIAL_NUMBER, COURT)).singleElement().satisfies(juror -> {
                assertThat(juror.getJurorNumber()).isEqualTo(JUROR);
                assertThat(juror.getFirstName()).isEqualTo("Sample");
                assertThat(juror.getLastName()).isEqualTo("Juror");
                assertThat(juror.getJurorStatus()).isEqualTo("Responded");
            });
        }

        assertThat(statement()).contains("jurorHistory.historyCode =", "panel.result =", "jurorPool.owner =");
        verify(query).setParameter(anyInt(), eq(PanelResult.RETURNED));
        verify(query).setParameter(anyInt(), eq(HistoryCodeMod.JURY_EMPANELMENT));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void usesTheEarliestEmpanelmentDateForTheOriginalJurySize(boolean hasHistory) {
        if (hasHistory) {
            when(query.getResultList()).thenReturn(List.of(
                new Object[]{ATTENDANCE, 12L}, new Object[]{ATTENDANCE.plusDays(1), 1L}));
        }

        assertThat(trials.getOriginalEmpanelledJurorCount(TRIAL_NUMBER, COURT)).isEqualTo(hasHistory ? 12 : 0);
        assertThat(statement()).contains("group by panel.empanelledDate", "order by panel.empanelledDate asc");
    }

    @Test
    void retrievesActivePanelAndJuryMembershipForTheTrial() {
        Panel panel = mock(Panel.class);
        when(query.getResultList()).thenReturn(List.of(panel));

        assertThat(panels.retrieveMembersOnTrial(TRIAL_NUMBER, COURT)).containsExactly(panel);

        assertThat(statement()).contains("trial.trialNumber =", "jurorPool.isActive =", "panel.result is null",
            "jurorPool.status.status in");
        verify(query).setParameter(anyInt(), eq(List.of(IJurorStatus.JUROR, IJurorStatus.PANEL)));
    }

    @Test
    void considersEmpanelmentAndReturnDatesWhenCheckingAJuror() {
        when(query.getResultList()).thenReturn(List.of(mock(Panel.class)));

        assertThat(panels.isEmpanelledJuror(JUROR, COURT, ATTENDANCE)).isTrue();

        assertThat(statement()).contains("panel.empanelledDate <=", "panel.returnDate is null",
            "panel.returnDate >", "appearance.attendanceDate =");
        verify(query).setParameter(anyInt(), eq(JUROR));
    }

    @Test
    void countsPendingPanelsThatHaveNotYetBeenEmpanelled() {
        when(query.getSingleResult()).thenReturn(5L);

        assertThat(panels.getCountPanelledJurors(COURT)).isEqualTo(5L);

        assertThat(statement()).contains("panel.completed =", "panel.result is null",
            "panel.empanelledDate is null", "jurorPool.isActive =");
        verify(query).setParameter(anyInt(), eq(IJurorStatus.PANEL));
    }

    private String statement() {
        ArgumentCaptor<String> statement = ArgumentCaptor.forClass(String.class);
        verify(entityManager).createQuery(statement.capture());
        return statement.getValue();
    }
}
