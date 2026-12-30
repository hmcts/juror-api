package uk.gov.hmcts.juror.api.moj.service;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.juror.api.TestUtils;
import uk.gov.hmcts.juror.api.moj.controller.courtdashboard.CourtAdminInfoDto;
import uk.gov.hmcts.juror.api.moj.controller.courtdashboard.CourtAttendanceInfoDto;
import uk.gov.hmcts.juror.api.moj.controller.courtdashboard.CourtNotificationInfoDto;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.DailyUtilisationReportJurorsResponse;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.DailyUtilisationReportResponse;
import uk.gov.hmcts.juror.api.moj.controller.response.PendingJurorsResponseDto;
import uk.gov.hmcts.juror.api.moj.domain.PendingJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.Role;
import uk.gov.hmcts.juror.api.moj.repository.PendingJurorRepository;
import uk.gov.hmcts.juror.api.moj.repository.UtilisationStatsRepository;
import uk.gov.hmcts.juror.api.moj.service.jurormanagement.JurorAppearanceService;
import uk.gov.hmcts.juror.api.moj.service.report.UtilisationReportService;
import uk.gov.hmcts.juror.api.moj.service.summonsmanagement.JurorResponseService;
import uk.gov.hmcts.juror.api.moj.service.trial.PanelService;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@ExtendWith({SpringExtension.class, MockitoExtension.class})
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings("PMD.ExcessiveImports")
class CourtDashboardServiceImplTest {


    @Mock
    private PendingJurorRepository pendingJurorRepository;
    @Mock
    private JurorResponseService jurorResponseService;
    @Mock
    private JurorPoolService jurorPoolService;
    @Mock
    private JurorAppearanceService appearanceService;
    @Mock
    private UtilisationStatsRepository utilisationStatsRepository;
    @Mock
    private UtilisationReportService utilisationReportService;

    @Mock
    private PanelService panelService;

    private static final String LOC_CODE = "415";


    @InjectMocks
    private CourtDashboardServiceImpl courtDashboardService;

    @AfterAll
    static void clearCourtUser() {
        TestUtils.afterAll();
    }

    @Test
    void positiveGetCourtNotificationsSjo() {

        TestUtils.mockCourtUser("415", "415", Set.of(Role.SENIOR_JUROR_OFFICER));

        doReturn(2).when(jurorResponseService).getOpenSummonsRepliesCount(LOC_CODE);

        PendingJurorsResponseDto.PendingJurorsResponseData pendingJurorsResponseData =
            PendingJurorsResponseDto.PendingJurorsResponseData
                .builder()
                .jurorNumber("1234567890")
                .firstName("John")
                .lastName("Doe")
                .notes("Test note")
                .postcode("AB12 3CD")
                .build();

        doReturn(List.of(pendingJurorsResponseData)).when(pendingJurorRepository)
            .findPendingJurorsForCourt(anyString(), any(PendingJurorStatus.class));

        CourtNotificationInfoDto dto = courtDashboardService.getCourtNotifications(LOC_CODE);

        // Verify that the dto is not null and contains the expected values
        assertThat(dto).isNotNull();
        assertThat(dto.getOpenSummonsReplies()).isEqualTo(2);
        assertThat(dto.getPendingJurors()).isEqualTo(1);

        // verify the method calls
        verify(jurorResponseService, times(1)).getOpenSummonsRepliesCount(LOC_CODE);
        verify(pendingJurorRepository, times(1)).findPendingJurorsForCourt(anyString(), any(PendingJurorStatus.class));

    }

    @Test
    void returnCourtNotificationsSjoNoData() {

        TestUtils.mockCourtUser("415", "415", Set.of(Role.SENIOR_JUROR_OFFICER));

        CourtNotificationInfoDto dto = courtDashboardService.getCourtNotifications(LOC_CODE);

        // Verify that the dto is not null
        assertThat(dto).isNotNull();

        // verify the method calls
        verify(jurorResponseService, times(1)).getOpenSummonsRepliesCount(LOC_CODE);
        verify(pendingJurorRepository, times(1)).findPendingJurorsForCourt(anyString(), any(PendingJurorStatus.class));

    }


    @Test
    void positiveGetCourtNotifications() {

        TestUtils.mockCourtUser("415", "415", Collections.emptySet());
        doReturn(2).when(jurorResponseService).getOpenSummonsRepliesCount(LOC_CODE);
        CourtNotificationInfoDto dto = courtDashboardService.getCourtNotifications(LOC_CODE);

        // Verify that the dto is not null and contains the expected values
        assertThat(dto).isNotNull();
        assertThat(dto.getOpenSummonsReplies()).isEqualTo(2);
        assertThat(dto.getPendingJurors()).isZero();

        verify(jurorResponseService, times(1)).getOpenSummonsRepliesCount(LOC_CODE);
        verifyNoInteractions(pendingJurorRepository);
    }

    @Test
    void returnCourtAdminInfoNoData() {
        TestUtils.mockCourtUser("415", "415", Collections.emptySet());
        CourtAdminInfoDto dto = courtDashboardService.getCourtAdminInfo(LOC_CODE);
        assertThat(dto).isNotNull();
        assertThat(dto.getUnpaidAttendances()).isZero();

        verify(appearanceService, times(1)).getUnpaidAttendancesAtCourt(LOC_CODE);
        verify(utilisationStatsRepository, times(1)).findTop12ByLocCodeOrderByMonthStartDesc(LOC_CODE);
    }

    @Test
    void returnCourtAttendanceInfoNoUtilStats() {
        TestUtils.mockCourtUser("415", "415", Collections.emptySet());
        CourtAttendanceInfoDto dto = courtDashboardService.getCourtAttendanceInfo(LOC_CODE);
        assertThat(dto).isNotNull();

        verify(jurorPoolService, times(1)).getCountJurorsDueToAttendCourtNextWeek(LOC_CODE, false);
        verify(jurorPoolService, times(1)).getCountJurorsDueToAttendCourtNextWeek(LOC_CODE, true);
        verify(utilisationReportService, times(1)).viewDailyUtilisationReport(LOC_CODE,  LocalDate.now().minusDays(7),
                                                                              LocalDate.now());
        verify(appearanceService, times(1)).getUnconfirmedAttendanceCountAtCourt(LOC_CODE);
        verifyNoMoreInteractions(appearanceService);

    }


    @ParameterizedTest
    @CsvSource({"0, 2", "3, 0"})
    void deduplicatesExpectedJurorsAndSeparatesTodayFromThePreviousSevenDays(int checkedOut, int expectedWaiting) {
        LocalDate today = LocalDate.now();
        final DailyUtilisationReportResponse utilisation = new DailyUtilisationReportResponse(Map.of());
        DailyUtilisationReportResponse.TableData.Week week = new DailyUtilisationReportResponse.TableData.Week();
        week.setDays(new ArrayList<>());
        week.getDays().add(DailyUtilisationReportResponse.TableData.Week.Day.builder()
            .date(today.minusDays(1)).jurorWorkingDays(12).attendanceDays(8).sittingDays(4).build());
        week.getDays().add(DailyUtilisationReportResponse.TableData.Week.Day.builder()
            .date(today).jurorWorkingDays(100).attendanceDays(90).sittingDays(1).build());
        utilisation.getTableData().getWeeks().add(week);

        DailyUtilisationReportJurorsResponse jurors = new DailyUtilisationReportJurorsResponse(Map.of());
        jurors.getTableData().getJurors().add(DailyUtilisationReportJurorsResponse.TableData.Juror.builder()
            .juror("123456781").build());
        jurors.getTableData().getJurors().add(DailyUtilisationReportJurorsResponse.TableData.Juror.builder()
            .juror("123456783").build());
        doReturn(utilisation).when(utilisationReportService).viewDailyUtilisationReport(LOC_CODE,
            today.minusDays(7), today);
        doReturn(jurors).when(utilisationReportService).viewDailyUtilisationJurors(LOC_CODE, today);
        doReturn(new ArrayList<>(List.of("123456781", "123456782", "123456784", "123456785", "123456786")))
            .when(appearanceService).getExpectedJurorsAtCourt(LOC_CODE, today);
        doReturn(List.of("123456781", "123456787")).when(appearanceService)
            .getCompletedJurorsAtCourt(LOC_CODE, today);
        doReturn(3).when(appearanceService).getAbsentCountAtCourt(LOC_CODE, today.minusDays(7), today.minusDays(1));
        doReturn(1).when(appearanceService).getAbsentCountAtCourt(LOC_CODE, today, today);
        doReturn(1).when(appearanceService).getCountCheckedInJurors(LOC_CODE, today);
        doReturn(checkedOut).when(appearanceService).getCountCheckedOutJurors(LOC_CODE, today);
        doReturn(1).when(appearanceService).getConfirmedAttendanceCountAtCourt(LOC_CODE, today, true, false);
        doReturn(1).when(panelService).getCountPanelledJurors(LOC_CODE);
        doReturn(3).when(jurorPoolService).getCountOfJurorsOnCallAtCourt(LOC_CODE);

        CourtAttendanceInfoDto stats = courtDashboardService.getCourtAttendanceInfo(LOC_CODE);

        assertThat(stats.getJurorsOnCall()).isEqualTo(3);
        assertThat(stats.getAttendanceStatsToday().getExpected()).isEqualTo(7);
        assertThat(stats.getAttendanceStatsToday().getOnTrials()).isEqualTo(2);
        assertThat(stats.getAttendanceStatsToday().getNotCheckedIn()).isEqualTo(expectedWaiting);
        assertThat(stats.getAttendanceStatsLastSevenDays().getExpected()).isEqualTo(12);
        assertThat(stats.getAttendanceStatsLastSevenDays().getAttended()).isEqualTo(8);
        assertThat(stats.getAttendanceStatsLastSevenDays().getOnTrials()).isEqualTo(4);
        assertThat(stats.getAttendanceStatsLastSevenDays().getAbsent()).isEqualTo(3);
    }
}
