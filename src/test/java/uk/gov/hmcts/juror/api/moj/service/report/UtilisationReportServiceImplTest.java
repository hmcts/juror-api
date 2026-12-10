package uk.gov.hmcts.juror.api.moj.service.report;

import lombok.SneakyThrows;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import uk.gov.hmcts.juror.api.TestUtils;
import uk.gov.hmcts.juror.api.config.bureau.BureauJwtAuthentication;
import uk.gov.hmcts.juror.api.config.bureau.BureauJwtPayload;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.moj.controller.managementdashboard.OverdueUtilisationReportResponseDto;
import uk.gov.hmcts.juror.api.moj.controller.reports.request.CourtUtilisationStatsReportRequest;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.AbstractReportResponse;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.CourtUtilisationStatsReportResponse;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.DailyUtilisationReportJurorsResponse;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.DailyUtilisationReportResponse;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.MonthlyUtilisationReportResponse;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.OverdueUtilisationReportResponse;
import uk.gov.hmcts.juror.api.moj.domain.UtilisationStats;
import uk.gov.hmcts.juror.api.moj.exception.MojException;
import uk.gov.hmcts.juror.api.moj.repository.CourtLocationRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorRepository;
import uk.gov.hmcts.juror.api.moj.repository.UtilisationStatsRepository;
import uk.gov.hmcts.juror.api.moj.service.ManagementDashboardService;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.BDDAssertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.juror.api.moj.service.report.UtilisationReportService.TableHeading.ATTENDANCE_DAYS;
import static uk.gov.hmcts.juror.api.moj.service.report.UtilisationReportService.TableHeading.DATE;
import static uk.gov.hmcts.juror.api.moj.service.report.UtilisationReportService.TableHeading.JUROR;
import static uk.gov.hmcts.juror.api.moj.service.report.UtilisationReportService.TableHeading.JUROR_WORKING_DAYS;
import static uk.gov.hmcts.juror.api.moj.service.report.UtilisationReportService.TableHeading.MONTH;
import static uk.gov.hmcts.juror.api.moj.service.report.UtilisationReportService.TableHeading.NON_ATTENDANCE_DAYS;
import static uk.gov.hmcts.juror.api.moj.service.report.UtilisationReportService.TableHeading.SITTING_DAYS;
import static uk.gov.hmcts.juror.api.moj.service.report.UtilisationReportService.TableHeading.UTILISATION;

@SuppressWarnings({"PMD.ExcessiveImports", "PMD.CouplingBetweenObjects"})
class UtilisationReportServiceImplTest {
    private final CourtLocationRepository courtLocationRepository;
    private final JurorRepository jurorRepository;
    private final UtilisationStatsRepository utilisationStatsRepository;
    private final UtilisationReportService utilisationReportService;
    private final ManagementDashboardService managementDashboardService;
    private MockedStatic<SecurityUtil> securityUtilMockedStatic;

    UtilisationReportServiceImplTest() {
        this.courtLocationRepository = mock(CourtLocationRepository.class);
        this.jurorRepository = mock(JurorRepository.class);
        this.utilisationStatsRepository = mock(UtilisationStatsRepository.class);
        this.managementDashboardService = mock(ManagementDashboardService.class);
        this.utilisationReportService = new UtilisationReportServiceImpl(courtLocationRepository, jurorRepository,
            managementDashboardService, utilisationStatsRepository);
    }

    @BeforeEach
    void beforeEach() {
        TestUtils.setUpMockAuthentication("415", "TEST_USER", "1", List.of("415"));
    }

    @AfterEach
    void afterEach() {
        if (securityUtilMockedStatic != null) {
            securityUtilMockedStatic.close();
        }
    }

    @Nested
    @DisplayName("Daily Utilisation report tests")
    class DailyUtilisationTests {

        @Test
        @SneakyThrows
        void viewDailyUtilisationReportNoResultsAndValidHeadings() {

            final String locCode = "415";
            final LocalDate reportFromDate = LocalDate.of(2024, 4, 20);
            final LocalDate reportToDate = LocalDate.of(2024, 5, 13);

            setupCourt(locCode, "415", locCode);

            when(jurorRepository.callDailyUtilStats(locCode, reportFromDate, reportToDate))
                .thenReturn(List.of());

            DailyUtilisationReportResponse response = utilisationReportService.viewDailyUtilisationReport(locCode,
                reportFromDate,
                reportToDate);

            assertThat(response.getHeadings()).isNotNull();
            Map<String, AbstractReportResponse.DataTypeValue> headings = response.getHeadings();

            validateReportHeadings(headings);

            AbstractReportResponse.DataTypeValue timeCreated = headings.get("time_created");
            assertThat(timeCreated.getDisplayName()).isEqualTo("Time created");
            assertThat(timeCreated.getDataType()).isEqualTo("LocalDateTime");
            LocalDateTime createdTime = LocalDateTime.parse((String) timeCreated.getValue(),
                DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            assertThat(createdTime).isCloseTo(LocalDateTime.now(), within(10, ChronoUnit.SECONDS))
                .as("Creation time should be correct");

            assertThat(response.getTableData()).isNotNull();
            DailyUtilisationReportResponse.TableData tableData = response.getTableData();
            assertThat(tableData.getHeadings()).isNotNull();
            Assertions.assertThat(tableData.getHeadings()).hasSize(6);

            validateTableHeadings(tableData);

            Assertions.assertThat(tableData.getWeeks()).isEmpty();
            assertThat(tableData.getOverallTotalJurorWorkingDays()).isZero();
            assertThat(tableData.getOverallTotalSittingDays()).isZero();
            assertThat(tableData.getOverallTotalAttendanceDays()).isZero();
            assertThat(tableData.getOverallTotalNonAttendanceDays()).isZero();
            assertThat(tableData.getOverallTotalUtilisation()).isZero();

            verify(courtLocationRepository, times(1)).findById(locCode);
            verify(jurorRepository, times(1)).callDailyUtilStats(locCode, reportFromDate, reportToDate);

        }

        private void validateTableHeadings(DailyUtilisationReportResponse.TableData tableData) {
            DailyUtilisationReportResponse.TableData.Heading tablHeading = tableData.getHeadings().getFirst();
            assertThat(tablHeading.getId()).isEqualTo(DATE);
            assertThat(tablHeading.getName()).isEqualTo("Date");
            assertThat(tablHeading.getDataType()).isEqualTo("LocalDate");

            DailyUtilisationReportResponse.TableData.Heading tablHeading1 = tableData.getHeadings().get(1);
            assertThat(tablHeading1.getId()).isEqualTo(JUROR_WORKING_DAYS);
            assertThat(tablHeading1.getName()).isEqualTo("Juror working days");
            assertThat(tablHeading1.getDataType()).isEqualTo("Integer");

            DailyUtilisationReportResponse.TableData.Heading tablHeading2 = tableData.getHeadings().get(2);
            assertThat(tablHeading2.getId()).isEqualTo(SITTING_DAYS);
            assertThat(tablHeading2.getName()).isEqualTo("Sitting days");
            assertThat(tablHeading2.getDataType()).isEqualTo("Integer");

            DailyUtilisationReportResponse.TableData.Heading tablHeading3 = tableData.getHeadings().get(3);
            assertThat(tablHeading3.getId()).isEqualTo(ATTENDANCE_DAYS);
            assertThat(tablHeading3.getName()).isEqualTo("Attendance days");
            assertThat(tablHeading3.getDataType()).isEqualTo("Integer");

            DailyUtilisationReportResponse.TableData.Heading tablHeading4 = tableData.getHeadings().get(4);
            assertThat(tablHeading4.getId()).isEqualTo(NON_ATTENDANCE_DAYS);
            assertThat(tablHeading4.getName()).isEqualTo("Non-attendance days");
            assertThat(tablHeading4.getDataType()).isEqualTo("Integer");

            DailyUtilisationReportResponse.TableData.Heading tablHeading5 = tableData.getHeadings().get(5);
            assertThat(tablHeading5.getId()).isEqualTo(UTILISATION);
            assertThat(tablHeading5.getName()).isEqualTo("Utilisation");
            assertThat(tablHeading5.getDataType()).isEqualTo("Double");
        }

        private void validateReportHeadings(Map<String, AbstractReportResponse.DataTypeValue> headings) {
            Assertions.assertThat(headings.get("date_from")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Date from")
                .dataType("LocalDate")
                .value("2024-04-20")
                .build());
            assertThat(headings.get("date_to")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Date to")
                .dataType("LocalDate")
                .value("2024-05-13")
                .build());
            assertThat(headings.get("report_created")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Report created")
                .dataType("LocalDate")
                .value(LocalDate.now().toString())
                .build());
            assertThat(headings.get("court_name")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Court name")
                .dataType("String")
                .value("Test Court")
                .build());
        }

        @Test
        void viewDailyUtilisationReportInvalidCourtLocation() {

            final String locCode = "416";
            final LocalDate reportFromDate = LocalDate.of(2024, 4, 20);
            final LocalDate reportToDate = LocalDate.of(2024, 5, 13);

            setupCourt(locCode, "416", "415");

            assertThatExceptionOfType(MojException.Forbidden.class)
                .isThrownBy(() -> utilisationReportService.viewDailyUtilisationReport(locCode, reportFromDate,
                    reportToDate));

            verify(courtLocationRepository, times(1)).findById(locCode);
            verifyNoInteractions(jurorRepository);

        }
    }


    @Nested
    @DisplayName("Daily Utilisation Jurors tests")
    class DailyUtilisationJurorsTests {

        @Test
        @SneakyThrows
        void viewDailyUtilisationJurorsNoResultsAndValidHeadings() {

            final String locCode = "415";
            final LocalDate reportDate = LocalDate.of(2024, 4, 20);

            setupCourt(locCode, "415", locCode);

            when(jurorRepository.callDailyUtilJurorsStats(locCode, reportDate))
                .thenReturn(List.of());

            DailyUtilisationReportJurorsResponse response = utilisationReportService.viewDailyUtilisationJurors(locCode,
                reportDate);

            assertThat(response.getHeadings()).isNotNull();
            Map<String, AbstractReportResponse.DataTypeValue> headings = response.getHeadings();

            validateReportHeadings(headings);

            AbstractReportResponse.DataTypeValue timeCreated = headings.get("time_created");
            assertThat(timeCreated.getDisplayName()).isEqualTo("Time created");
            assertThat(timeCreated.getDataType()).isEqualTo("LocalDateTime");
            LocalDateTime createdTime = LocalDateTime.parse((String) timeCreated.getValue(),
                DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            assertThat(createdTime).as("Creation time should be correct")
                .isCloseTo(LocalDateTime.now(), within(10, ChronoUnit.SECONDS));

            assertThat(response.getTableData()).isNotNull();
            DailyUtilisationReportJurorsResponse.TableData tableData = response.getTableData();
            assertThat(tableData.getHeadings()).isNotNull();
            Assertions.assertThat(tableData.getHeadings()).hasSize(5);

            validateTableHeadings(tableData);

            assertThat(tableData.getTotalJurorWorkingDays()).isZero();
            assertThat(tableData.getTotalSittingDays()).isZero();
            assertThat(tableData.getTotalAttendanceDays()).isZero();
            assertThat(tableData.getTotalNonAttendanceDays()).isZero();

            verify(courtLocationRepository, times(1)).findById(locCode);
            verify(jurorRepository, times(1)).callDailyUtilJurorsStats(locCode, reportDate);

        }

        private void validateTableHeadings(DailyUtilisationReportJurorsResponse.TableData tableData) {
            DailyUtilisationReportJurorsResponse.TableData.Heading tableHeading = tableData.getHeadings().getFirst();
            assertThat(tableHeading.getId()).isEqualTo(JUROR);
            assertThat(tableHeading.getName()).isEqualTo("Juror");
            assertThat(tableHeading.getDataType()).isEqualTo("String");

            DailyUtilisationReportJurorsResponse.TableData.Heading tableHeading1 = tableData.getHeadings().get(1);
            assertThat(tableHeading1.getId()).isEqualTo(JUROR_WORKING_DAYS);
            assertThat(tableHeading1.getName()).isEqualTo("Juror working days");
            assertThat(tableHeading1.getDataType()).isEqualTo("Integer");

            DailyUtilisationReportJurorsResponse.TableData.Heading tableHeading2 = tableData.getHeadings().get(2);
            assertThat(tableHeading2.getId()).isEqualTo(SITTING_DAYS);
            assertThat(tableHeading2.getName()).isEqualTo("Sitting days");
            assertThat(tableHeading2.getDataType()).isEqualTo("Integer");

            DailyUtilisationReportJurorsResponse.TableData.Heading tableHeading3 = tableData.getHeadings().get(3);
            assertThat(tableHeading3.getId()).isEqualTo(ATTENDANCE_DAYS);
            assertThat(tableHeading3.getName()).isEqualTo("Attendance days");
            assertThat(tableHeading3.getDataType()).isEqualTo("Integer");

            DailyUtilisationReportJurorsResponse.TableData.Heading tableHeading4 = tableData.getHeadings().get(4);
            assertThat(tableHeading4.getId()).isEqualTo(NON_ATTENDANCE_DAYS);
            assertThat(tableHeading4.getName()).isEqualTo("Non-attendance days");
            assertThat(tableHeading4.getDataType()).isEqualTo("Integer");

        }

        private void validateReportHeadings(Map<String, AbstractReportResponse.DataTypeValue> headings) {
            Assertions.assertThat(headings.get("date")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Report date")
                .dataType("LocalDate")
                .value("2024-04-20")
                .build());
            assertThat(headings.get("report_created")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Report created")
                .dataType("LocalDate")
                .value(LocalDate.now().toString())
                .build());
            assertThat(headings.get("court_name")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Court name")
                .dataType("String")
                .value("Test Court")
                .build());
        }

        @Test
        void viewDailyUtilisationReportInvalidCourtLocation() {

            final String locCode = "416";
            final LocalDate reportDate = LocalDate.of(2024, 4, 20);

            setupCourt(locCode, "416", "415");

            assertThatExceptionOfType(MojException.Forbidden.class)
                .isThrownBy(() -> utilisationReportService.viewDailyUtilisationJurors(locCode, reportDate));

            verify(courtLocationRepository, times(1)).findById(locCode);
            verifyNoInteractions(jurorRepository);

        }
    }


    @Nested
    @DisplayName("Generate Monthly Utilisation tests")
    class GenerateMonthlyUtilisationTests {

        @Test
        @SneakyThrows
        void generateMonthlyUtilisationNoResultsAndValidHeadings() {

            final String locCode = "415";
            final LocalDate reportDate = LocalDate.of(2024, 4, 1);

            setupCourt(locCode, "415", locCode);

            when(jurorRepository.callDailyUtilJurorsStats(locCode, reportDate))
                .thenReturn(List.of());

            MonthlyUtilisationReportResponse response = utilisationReportService.generateMonthlyUtilisationReport(
                locCode, reportDate);

            assertThat(response.getHeadings()).isNotNull();
            Map<String, AbstractReportResponse.DataTypeValue> headings = response.getHeadings();

            validateReportHeadings(headings);

            AbstractReportResponse.DataTypeValue timeCreated = headings.get("time_created");
            assertThat(timeCreated.getDisplayName()).isEqualTo("Time created");
            assertThat(timeCreated.getDataType()).isEqualTo("LocalDateTime");
            LocalDateTime createdTime = LocalDateTime.parse((String) timeCreated.getValue(),
                DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            assertThat(createdTime).as("Creation time should be correct")
                .isCloseTo(LocalDateTime.now(), within(10, ChronoUnit.SECONDS));

            assertThat(response.getTableData()).isNotNull();
            MonthlyUtilisationReportResponse.TableData tableData = response.getTableData();
            assertThat(tableData.getHeadings()).isNotNull();
            Assertions.assertThat(tableData.getHeadings()).hasSize(6);

            validateTableHeadings(tableData);

            assertThat(tableData.getTotalJurorWorkingDays()).isZero();
            assertThat(tableData.getTotalSittingDays()).isZero();
            assertThat(tableData.getTotalAttendanceDays()).isZero();
            assertThat(tableData.getTotalNonAttendanceDays()).isZero();

            verify(courtLocationRepository, times(1)).findById(locCode);
            verify(jurorRepository, times(1)).callDailyUtilStats(locCode, reportDate,
                LocalDate.of(2024, 4, 30));
            verifyNoInteractions(utilisationStatsRepository);

        }

        private void validateTableHeadings(MonthlyUtilisationReportResponse.TableData tableData) {
            MonthlyUtilisationReportResponse.TableData.Heading tableHeading = tableData.getHeadings().getFirst();
            assertThat(tableHeading.getId()).isEqualTo(MONTH);
            assertThat(tableHeading.getName()).isEqualTo("Month");
            assertThat(tableHeading.getDataType()).isEqualTo("String");

            MonthlyUtilisationReportResponse.TableData.Heading tableHeading1 = tableData.getHeadings().get(1);
            assertThat(tableHeading1.getId()).isEqualTo(JUROR_WORKING_DAYS);
            assertThat(tableHeading1.getName()).isEqualTo("Juror working days");
            assertThat(tableHeading1.getDataType()).isEqualTo("Integer");

            MonthlyUtilisationReportResponse.TableData.Heading tableHeading2 = tableData.getHeadings().get(2);
            assertThat(tableHeading2.getId()).isEqualTo(SITTING_DAYS);
            assertThat(tableHeading2.getName()).isEqualTo("Sitting days");
            assertThat(tableHeading2.getDataType()).isEqualTo("Integer");

            MonthlyUtilisationReportResponse.TableData.Heading tableHeading3 = tableData.getHeadings().get(3);
            assertThat(tableHeading3.getId()).isEqualTo(ATTENDANCE_DAYS);
            assertThat(tableHeading3.getName()).isEqualTo("Attendance days");
            assertThat(tableHeading3.getDataType()).isEqualTo("Integer");

            MonthlyUtilisationReportResponse.TableData.Heading tableHeading4 = tableData.getHeadings().get(4);
            assertThat(tableHeading4.getId()).isEqualTo(NON_ATTENDANCE_DAYS);
            assertThat(tableHeading4.getName()).isEqualTo("Non-attendance days");
            assertThat(tableHeading4.getDataType()).isEqualTo("Integer");

        }

        private void validateReportHeadings(Map<String, AbstractReportResponse.DataTypeValue> headings) {
            Assertions.assertThat(headings.get("date_from")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Date from")
                .dataType("LocalDate")
                .value("2024-04-01")
                .build());
            assertThat(headings.get("date_to")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Date to")
                .dataType("LocalDate")
                .value("2024-04-30")
                .build());
            assertThat(headings.get("report_created")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Report created")
                .dataType("LocalDate")
                .value(LocalDate.now().toString())
                .build());
            assertThat(headings.get("court_name")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Court name")
                .dataType("String")
                .value("Test Court")
                .build());
        }

        @Test
        void generateMonthlyUtilisationReportInvalidCourtLocation() {

            final String locCode = "416";
            final LocalDate reportDate = LocalDate.of(2024, 4, 20);

            setupCourt(locCode, "416", "415");

            assertThatExceptionOfType(MojException.Forbidden.class)
                .isThrownBy(() -> utilisationReportService.generateMonthlyUtilisationReport(locCode, reportDate));

            verify(courtLocationRepository, times(1)).findById(locCode);
            verifyNoInteractions(jurorRepository);
            verifyNoInteractions(utilisationStatsRepository);

        }
    }


    @Nested
    @DisplayName("View Monthly Utilisation tests")
    class ViewMonthlyUtilisationTests {

        @Test
        @SneakyThrows
        void viewMonthlyUtilisationNoResultsAndValidHeadings() {

            final String locCode = "415";
            final LocalDate reportDate = LocalDate.of(2024, 4, 1);

            setupCourt(locCode, "415", locCode);

            when(jurorRepository.callDailyUtilStats(locCode, reportDate, LocalDate.of(2024, 4, 30)))
                .thenReturn(List.of());

            MonthlyUtilisationReportResponse response = utilisationReportService.viewMonthlyUtilisationReport(locCode,
                reportDate, false);

            assertThat(response.getHeadings()).isNotNull();
            Map<String, AbstractReportResponse.DataTypeValue> headings = response.getHeadings();

            validateReportHeadings(headings);

            AbstractReportResponse.DataTypeValue timeCreated = headings.get("time_created");
            assertThat(timeCreated.getDisplayName()).isEqualTo("Time created");
            assertThat(timeCreated.getDataType()).isEqualTo("LocalDateTime");
            LocalDateTime createdTime = LocalDateTime.parse((String) timeCreated.getValue(),
                DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            assertThat(createdTime).as("Creation time should be correct")
                .isCloseTo(LocalDateTime.now(), within(10, ChronoUnit.SECONDS));

            assertThat(response.getTableData()).isNotNull();
            MonthlyUtilisationReportResponse.TableData tableData = response.getTableData();
            assertThat(tableData.getHeadings()).isNotNull();
            Assertions.assertThat(tableData.getHeadings()).hasSize(6);

            validateTableHeadings(tableData);

            assertThat(tableData.getTotalJurorWorkingDays()).isZero();
            assertThat(tableData.getTotalSittingDays()).isZero();
            assertThat(tableData.getTotalAttendanceDays()).isZero();
            assertThat(tableData.getTotalNonAttendanceDays()).isZero();

            verify(courtLocationRepository, times(1)).findById(locCode);
            verify(utilisationStatsRepository, times(1)).findByMonthStartBetweenAndLocCode(reportDate, reportDate,
                locCode);

        }

        private void validateTableHeadings(MonthlyUtilisationReportResponse.TableData tableData) {
            MonthlyUtilisationReportResponse.TableData.Heading tableHeading = tableData.getHeadings().getFirst();
            assertThat(tableHeading.getId()).isEqualTo(MONTH);
            assertThat(tableHeading.getName()).isEqualTo("Month");
            assertThat(tableHeading.getDataType()).isEqualTo("String");

            MonthlyUtilisationReportResponse.TableData.Heading tableHeading1 = tableData.getHeadings().get(1);
            assertThat(tableHeading1.getId()).isEqualTo(JUROR_WORKING_DAYS);
            assertThat(tableHeading1.getName()).isEqualTo("Juror working days");
            assertThat(tableHeading1.getDataType()).isEqualTo("Integer");

            MonthlyUtilisationReportResponse.TableData.Heading tableHeading2 = tableData.getHeadings().get(2);
            assertThat(tableHeading2.getId()).isEqualTo(SITTING_DAYS);
            assertThat(tableHeading2.getName()).isEqualTo("Sitting days");
            assertThat(tableHeading2.getDataType()).isEqualTo("Integer");

            MonthlyUtilisationReportResponse.TableData.Heading tableHeading3 = tableData.getHeadings().get(3);
            assertThat(tableHeading3.getId()).isEqualTo(ATTENDANCE_DAYS);
            assertThat(tableHeading3.getName()).isEqualTo("Attendance days");
            assertThat(tableHeading3.getDataType()).isEqualTo("Integer");

            MonthlyUtilisationReportResponse.TableData.Heading tableHeading4 = tableData.getHeadings().get(4);
            assertThat(tableHeading4.getId()).isEqualTo(NON_ATTENDANCE_DAYS);
            assertThat(tableHeading4.getName()).isEqualTo("Non-attendance days");
            assertThat(tableHeading4.getDataType()).isEqualTo("Integer");

        }

        private void validateReportHeadings(Map<String, AbstractReportResponse.DataTypeValue> headings) {
            assertThat(headings.get("report_created")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Report created")
                .dataType("LocalDate")
                .value(LocalDate.now().toString())
                .build());
            assertThat(headings.get("court_name")).isEqualTo(AbstractReportResponse.DataTypeValue.builder()
                .displayName("Court name")
                .dataType("String")
                .value("Test Court")
                .build());
        }

        @Test
        void viewMonthlyUtilisationReportInvalidCourtLocation() {

            final String locCode = "416";
            final LocalDate reportDate = LocalDate.of(2024, 4, 20);

            setupCourt(locCode, "416", "415");

            assertThatExceptionOfType(MojException.Forbidden.class)
                .isThrownBy(() -> utilisationReportService.viewMonthlyUtilisationReport(locCode, reportDate, false));

            verify(courtLocationRepository, times(1)).findById(locCode);
            verifyNoInteractions(utilisationStatsRepository);

        }
    }


    @Nested
    @DisplayName("Get Monthly Utilisation tests")
    class GetMonthlyUtilisationTests {

        @Test
        @SneakyThrows
        void monthlyUtilisationNoResults() {
            final String locCode = "415";

            setupCourt(locCode, "415", locCode);

            when(utilisationStatsRepository.findTop12ByLocCodeOrderByMonthStartDesc(locCode))
                .thenReturn(List.of());

            String response = utilisationReportService.getMonthlyUtilisationReports(locCode);

            assertThat(response).isNotNull();
            assertThat(response).isEmpty();

            verify(courtLocationRepository, times(1)).findById(locCode);
            verify(utilisationStatsRepository, times(1))
                .findTop12ByLocCodeOrderByMonthStartDesc(locCode);
        }

        @Test
        void monthlyUtilisationReportInvalidCourtLocation() {

            final String locCode = "416";
            setupCourt(locCode, "416", "415");

            assertThatExceptionOfType(MojException.Forbidden.class)
                .isThrownBy(() -> utilisationReportService.getMonthlyUtilisationReports(locCode));

            verify(courtLocationRepository, times(1)).findById(locCode);
            verifyNoInteractions(utilisationStatsRepository);

        }
    }

    @Nested
    @DisplayName("Court Utilisation Stats tests")
    class CourtUtilisationStatsTests {

        @Test
        @SneakyThrows
        void courtUtilisationStatsAllCourtsNoData() {

            CourtUtilisationStatsReportRequest request = new CourtUtilisationStatsReportRequest();
            request.setAllCourts(true);

            when(utilisationStatsRepository.getCourtUtilisationStats()).thenReturn(List.of());

            CourtUtilisationStatsReportResponse response = utilisationReportService
                                                                .courtUtilisationStatsReport(request);

            assertThat(response).isNotNull();

            assertThat(response.getHeadings()).isNotNull();
            Map<String, AbstractReportResponse.DataTypeValue> headings = response.getHeadings();
            assertThat(headings.get("report_created").getDisplayName()).isEqualTo("Report created");
            assertThat(headings.get("report_created").getDataType()).isEqualTo("LocalDate");
            assertThat(headings.get("report_created").getValue()).isEqualTo(LocalDateTime.now()
                                                                    .format(DateTimeFormatter.ISO_LOCAL_DATE));

            AbstractReportResponse.DataTypeValue timeCreated = response.getHeadings().get("time_created");
            Assertions.assertThat(timeCreated.getDisplayName()).isEqualTo("Time created");
            Assertions.assertThat(timeCreated.getDataType()).isEqualTo("LocalDateTime");
            LocalDateTime localDateTime = LocalDateTime.parse(
                (String) timeCreated.getValue(),
                DateTimeFormatter.ISO_DATE_TIME
            );
            Assertions.assertThat(localDateTime).isCloseTo(
                LocalDateTime.now(),
                within(10, ChronoUnit.SECONDS)
            );

            assertThat(headings.get("court_name").getDisplayName()).isEqualTo("Court name");
            assertThat(headings.get("court_name").getDataType()).isEqualTo("String");
            assertThat(headings.get("court_name").getValue()).isEqualTo("All Courts");

            assertThat(response.getTableData()).isNotNull();
            CourtUtilisationStatsReportResponse.TableData tableData = response.getTableData();
            assertThat(tableData.getHeadings()).isNotNull();

            Assertions.assertThat(tableData.getHeadings()).hasSize(4);

            checkTableHeadings(tableData);

        }

        @Test
        @SneakyThrows
        void courtUtilisationStatsBadRequestNoCourtsSpecified() {

            CourtUtilisationStatsReportRequest request = new CourtUtilisationStatsReportRequest();
            request.setAllCourts(false);
            request.setCourtLocCodes(List.of());

            assertThatExceptionOfType(MojException.BadRequest.class)
                .isThrownBy(() -> utilisationReportService.courtUtilisationStatsReport(request));

        }

        @Test
        @SneakyThrows
        void courtUtilisationStatsBadRequestNoCourtsFound() {

            CourtUtilisationStatsReportRequest request = new CourtUtilisationStatsReportRequest();
            request.setAllCourts(false);
            request.setCourtLocCodes(List.of("999"));

            when(courtLocationRepository.findById("999")).thenReturn(Optional.empty());

            assertThatExceptionOfType(MojException.BadRequest.class)
                .isThrownBy(() -> utilisationReportService.courtUtilisationStatsReport(request));

        }


        private void checkTableHeadings(CourtUtilisationStatsReportResponse.TableData tableData) {
            CourtUtilisationStatsReportResponse.TableData.Heading tableHeading = tableData.getHeadings().getFirst();
            assertThat(tableHeading.getId()).isEqualTo(UtilisationReportService.TableHeading.COURT_NAME);
            assertThat(tableHeading.getName()).isEqualTo("Court Name");
            assertThat(tableHeading.getDataType()).isEqualTo("String");

            tableHeading = tableData.getHeadings().get(1);
            assertThat(tableHeading.getId()).isEqualTo(UtilisationReportService.TableHeading.UTILISATION);
            assertThat(tableHeading.getName()).isEqualTo("Utilisation");
            assertThat(tableHeading.getDataType()).isEqualTo("Double");

            tableHeading = tableData.getHeadings().get(2);
            assertThat(tableHeading.getId()).isEqualTo(UtilisationReportService.TableHeading.MONTH);
            assertThat(tableHeading.getName()).isEqualTo("Month");
            assertThat(tableHeading.getDataType()).isEqualTo("String");

            tableHeading = tableData.getHeadings().get(3);
            assertThat(tableHeading.getId()).isEqualTo(UtilisationReportService.TableHeading.DATE_LAST_RUN);
            assertThat(tableHeading.getName()).isEqualTo("Date Last Run");
            assertThat(tableHeading.getDataType()).isEqualTo("LocalDate");
        }
    }


    @Nested
    @DisplayName("Overdue Utilisation Stats tests")
    class OverdueUtilisationStatsTests {

        @Test
        @SneakyThrows
        void overdueUtilisationStatsNoData() {

            setSecurityContext();

            OverdueUtilisationReportResponseDto responseDto = new OverdueUtilisationReportResponseDto();
            responseDto.setRecords(List.of()); // empty list

            when(managementDashboardService.getOverdueUtilisationReport(false)).thenReturn(responseDto);

            OverdueUtilisationReportResponse response = utilisationReportService
                .overdueUtilisationReport();

            assertThat(response).isNotNull();

            assertThat(response.getHeadings()).isNotNull();
            // assert headings is empty
            Map<String, AbstractReportResponse.DataTypeValue> headings = response.getHeadings();
            assertThat(headings.isEmpty()).isTrue();

            assertThat(response.getTableData()).isNotNull();
            OverdueUtilisationReportResponse.TableData tableData = response.getTableData();
            checkTableHeadings(tableData);

            assertThat(response.getTableData().getData().size()).isEqualTo(0);

        }

        private void setSecurityContext() {

            final BureauJwtPayload bureauJwtPayload = TestUtils.getJwtPayloadSuperUser("415", "Chester");

            BureauJwtAuthentication auth = mock(BureauJwtAuthentication.class);
            when(auth.getPrincipal()).thenReturn(bureauJwtPayload);
            SecurityContext securityContext = mock(SecurityContext.class);
            when(securityContext.getAuthentication()).thenReturn(auth);

            SecurityContextHolder.setContext(securityContext);
        }

        private void checkTableHeadings(OverdueUtilisationReportResponse.TableData tableData) {
            OverdueUtilisationReportResponse.TableData.Heading tableHeading = tableData.getHeadings().getFirst();
            assertThat(tableHeading.getId()).isEqualTo(UtilisationReportService.TableHeading.COURT_NAME);
            assertThat(tableHeading.getName()).isEqualTo("Court Name");
            assertThat(tableHeading.getDataType()).isEqualTo("String");

            tableHeading = tableData.getHeadings().get(1);
            assertThat(tableHeading.getId()).isEqualTo(UtilisationReportService.TableHeading.DATE_LAST_RUN);
            assertThat(tableHeading.getName()).isEqualTo("Date Last Run");
            assertThat(tableHeading.getDataType()).isEqualTo("LocalDate");

            tableHeading = tableData.getHeadings().get(2);
            assertThat(tableHeading.getId()).isEqualTo(UtilisationReportService.TableHeading.DAYS_ELAPSED);
            assertThat(tableHeading.getName()).isEqualTo("Days Elapsed");
            assertThat(tableHeading.getDataType()).isEqualTo("Integer");

            tableHeading = tableData.getHeadings().get(3);
            assertThat(tableHeading.getId()).isEqualTo(UtilisationReportService.TableHeading.UTILISATION);
            assertThat(tableHeading.getName()).isEqualTo("Utilisation");
            assertThat(tableHeading.getDataType()).isEqualTo("Double");

        }
    }


    @Test
    void groupsDailyRowsIntoWeeksAndSkipsEmptyWeekendDays() throws SQLException {
        LocalDate start = LocalDate.of(2026, 3, 6);
        LocalDate end = LocalDate.of(2026, 3, 9);
        setupCourt("415", "415", "415");
        when(jurorRepository.callDailyUtilStats("415", start, end)).thenReturn(List.of(
            "2026-03-06,10,3,7,3,0.3",
            "2026-03-07,0,0,0,0,0.0",
            "2026-03-09,20,17,19,1,0.85"));

        DailyUtilisationReportResponse.TableData table =
            utilisationReportService.viewDailyUtilisationReport("415", start, end).getTableData();

        Assertions.assertThat(table.getWeeks()).hasSize(2);
        Assertions.assertThat(table.getWeeks().getFirst().getDays())
            .extracting(DailyUtilisationReportResponse.TableData.Week.Day::getDate).containsExactly(start);
        Assertions.assertThat(table.getWeeks().getLast().getDays())
            .extracting(DailyUtilisationReportResponse.TableData.Week.Day::getDate).containsExactly(end);
        assertThat(table.getOverallTotalJurorWorkingDays()).isEqualTo(30);
        assertThat(table.getOverallTotalSittingDays()).isEqualTo(20);
        assertThat(table.getOverallTotalAttendanceDays()).isEqualTo(26);
        assertThat(table.getOverallTotalNonAttendanceDays()).isEqualTo(4);
        assertThat(table.getOverallTotalUtilisation()).isCloseTo(200.0 / 3, within(0.01));
    }

    @Test
    void totalsTheDailyJurorRowsAndIgnoresRowsWithNoJuror() throws SQLException {
        LocalDate date = LocalDate.of(2026, 3, 9);
        setupCourt("415", "415", "415");
        when(jurorRepository.callDailyUtilJurorsStats("415", date)).thenReturn(List.of(
            date + ",null,1,1,1,0", date + ",123456781,1,1,1,0", date + ",123456782,1,0,0,1"));

        DailyUtilisationReportJurorsResponse.TableData table =
            utilisationReportService.viewDailyUtilisationJurors("415", date).getTableData();

        Assertions.assertThat(table.getJurors())
            .extracting(DailyUtilisationReportJurorsResponse.TableData.Juror::getJuror)
            .containsExactly("123456781", "123456782");
        assertThat(table.getTotalJurorWorkingDays()).isEqualTo(2);
        assertThat(table.getTotalSittingDays()).isEqualTo(1);
        assertThat(table.getTotalAttendanceDays()).isEqualTo(1);
        assertThat(table.getTotalNonAttendanceDays()).isEqualTo(1);
    }

    @Test
    void generatesAMonthlyReportAndStoresItsTotals() throws SQLException {
        LocalDate monthStart = LocalDate.of(2026, 3, 1);
        setupCourt("415", "415", "415");
        when(jurorRepository.callDailyUtilStats("415", monthStart, monthStart.withDayOfMonth(31)))
            .thenReturn(List.of("2026-03-06,25,10,20,5,0.4", "2026-03-09,15,6,12,3,0.4"));

        MonthlyUtilisationReportResponse.TableData monthly =
            utilisationReportService.generateMonthlyUtilisationReport("415", monthStart.plusDays(8)).getTableData();

        Assertions.assertThat(monthly.getMonths()).singleElement().satisfies(month -> {
            assertThat(month.getMonth()).isEqualTo("March 2026");
            assertThat(month.getJurorWorkingDays()).isEqualTo(40);
            assertThat(month.getUtilisation()).isEqualTo(40.0);
        });
        assertThat(monthly.getTotalAttendanceDays()).isEqualTo(32);
        assertThat(monthly.getTotalNonAttendanceDays()).isEqualTo(8);
        ArgumentCaptor<UtilisationStats> saved = ArgumentCaptor.forClass(UtilisationStats.class);
        verify(utilisationStatsRepository).save(saved.capture());
        assertThat(saved.getValue().getLocCode()).isEqualTo("415");
        assertThat(saved.getValue().getMonthStart()).isEqualTo(monthStart);
        assertThat(saved.getValue().getAvailableDays()).isEqualTo(40);
        assertThat(saved.getValue().getSittingDays()).isEqualTo(16);
    }

    @Test
    void calculatesOverallUtilisationFromTotalsAcrossTheRequestedMonths() {
        LocalDate month = LocalDate.of(2026, 3, 1);
        setupCourt("415", "415", "415");
        when(utilisationStatsRepository.findByMonthStartBetweenAndLocCode(month.minusMonths(2), month, "415"))
            .thenReturn(List.of(
                new UtilisationStats(month.minusMonths(2), "415", 0, 0, 0, month.atStartOfDay()),
                new UtilisationStats(month.minusMonths(1), "415", 10, 8, 2, month.atStartOfDay()),
                new UtilisationStats(month, "415", 30, 25, 18, month.atStartOfDay())));

        MonthlyUtilisationReportResponse.TableData table =
            utilisationReportService.viewMonthlyUtilisationReport("415", month.plusDays(8), true).getTableData();

        Assertions.assertThat(table.getMonths())
            .extracting(MonthlyUtilisationReportResponse.TableData.Month::getUtilisation)
            .containsExactly(0.0, 20.0, 60.0);
        assertThat(table.getTotalJurorWorkingDays()).isEqualTo(40);
        assertThat(table.getTotalAttendanceDays()).isEqualTo(33);
        assertThat(table.getTotalNonAttendanceDays()).isEqualTo(7);
        assertThat(table.getTotalUtilisation()).isEqualTo(50.0);
    }

    private void setupCourt(String locCode, String owner, String owner1) {
        CourtLocation courtLocation = new CourtLocation();
        courtLocation.setName("Test Court");
        courtLocation.setLocCode(locCode);
        courtLocation.setOwner(owner);
        when(courtLocationRepository.findById(locCode))
            .thenReturn(Optional.of(courtLocation));

        mockCurrentUser(owner1);
    }


    private void mockCurrentUser(String owner) {
        securityUtilMockedStatic = Mockito.mockStatic(SecurityUtil.class);
        securityUtilMockedStatic.when(SecurityUtil::getActiveOwner)
            .thenReturn(owner);
    }

}
