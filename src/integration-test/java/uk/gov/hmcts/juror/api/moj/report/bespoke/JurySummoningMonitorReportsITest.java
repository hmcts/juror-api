package uk.gov.hmcts.juror.api.moj.report.bespoke;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.juror.api.AbstractControllerIntegrationTest;
import uk.gov.hmcts.juror.api.moj.controller.reports.request.JurySummoningMonitorReportRequest;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.AbstractReportResponse;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.JurySummoningMonitorReportResponse;
import uk.gov.hmcts.juror.api.moj.domain.UserType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.BDDAssertions.within;

@ExtendWith(SpringExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("Controller: " + JurySummoningMonitorReportsITest.URL)
@Sql({
    "/db/truncate.sql",
    "/db/mod/truncate.sql",
    "/db/mod/reports/JurySummoningMonitor_typical.sql",
})
class JurySummoningMonitorReportsITest extends AbstractControllerIntegrationTest<JurySummoningMonitorReportRequest,
    JurySummoningMonitorReportResponse> {
    static final String URL = "/api/v1/moj/reports/jury-summoning-monitor";
    static final String LOCAL_DATE = "LocalDate";
    static final String STRING = "String";

    @Autowired
    JurySummoningMonitorReportsITest(TestRestTemplate template) {
        super(HttpMethod.POST, template, HttpStatus.OK);
    }

    @Override
    protected String getValidUrl() {
        return URL;
    }

    @Override
    protected String getValidJwt() {
        return createJwt(
            "test_bureau_standard",
            "400",
            UserType.BUREAU,
            Set.of(),
            "400"
        );
    }

    @Override
    protected JurySummoningMonitorReportRequest getValidPayload() {
        return null;
    }

    @ParameterizedTest
    @ValueSource(strings = {"POOL", "COURT"})
    @Sql(scripts = {
        "/db/truncate.sql",
        "/db/mod/truncate.sql",
        "/db/mod/reports/JurySummoningMonitor_typical.sql"
    }, statements = {
        "UPDATE juror_mod.juror SET excusal_code = 'SE' "
            + "WHERE juror_number IN ('641500001', '641500002')",
        "UPDATE juror_mod.juror_pool SET status = 5 WHERE juror_number = '641500001'",
        "UPDATE juror_mod.juror_pool SET status = 7 WHERE juror_number = '641500002'"
    })
    void reportsSocialEngagementForExcusedJurors(String searchBy) {
        JurySummoningMonitorReportRequest payload = JurySummoningMonitorReportRequest.builder()
            .searchBy(searchBy)
            .poolNumber("POOL".equals(searchBy) ? "415240801" : null)
            .courtLocCodes(List.of("415"))
            .fromDate("COURT".equals(searchBy) ? LocalDate.of(2024, 8, 5) : null)
            .toDate("COURT".equals(searchBy) ? LocalDate.of(2024, 8, 5) : null)
            .build();

        testBuilder()
            .payload(payload)
            .triggerValid()
            .responseConsumer(response -> {
                Assertions.assertThat(response.getSocialEngagement()).isEqualTo(1);
                Assertions.assertThat(response.getTotalExcused()).isEqualTo(4);
                Assertions.assertThat(response.getExcused()).isEqualTo(4);
            });
    }

    @Test
    void viewByPoolTypical() {

        JurySummoningMonitorReportRequest payload =  JurySummoningMonitorReportRequest.builder()
            .searchBy("POOL")
            .poolNumber("415240801")
            .build();

        testBuilder()
            .payload(payload)
            .triggerValid()
            .responseConsumer(this::verifyAndRemoveTimeCreated)
            .assertEquals(JurySummoningMonitorReportResponse.builder()
                .headings(Map.of("court", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Court")
                        .dataType(STRING)
                        .value("CHESTER (415)")
                        .build(),
                    "pool_number", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Pool number")
                        .dataType(STRING)
                        .value("415240801")
                        .build(),
                    "pool_type", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Pool type")
                        .dataType(STRING)
                        .value("CROWN COURT")
                        .build(),
                    "service_start_date", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Service start date")
                        .dataType(LOCAL_DATE)
                        .value("2024-08-05")
                        .build(),
                    "report_created", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Report created")
                        .dataType(LOCAL_DATE)
                        .value(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE))
                        .build()))
                .totalJurorsNeeded(15)
                .bureauDeferralsIncluded(1)
                .bureauToSupply(14)
                .initiallySummoned(16)
                .ratio(1.14)
                .additionalSummonsIssued(10)
                .reminderLettersIssued(2)
                .totalConfirmedJurors(4)
                .deferralsRefused(1)
                .excusalsRefused(1)
                .totalUnavailable(22)
                .nonResponded(11)
                .undeliverable(1)
                .awaitingInformation(1)
                .disqualifiedPoliceCheck(1)
                .disqualifiedOther(3)
                .deferred(1)
                .postponed(1)
                .excused(3)
                .bereavement(0)
                .carer(0)
                .childcare(0)
                .cjsEmployment(0)
                .criminalRecord(0)
                .deceased(1)
                .deferredByCourt(0)
                .excusedByBureau(1)
                .financialHardship(0)
                .forces(0)
                .holiday(0)
                .ill(0)
                .languageDifficulties(0)
                .medical(0)
                .mentalHealth(1)
                .movedFromArea(0)
                .other(0)
                .personalEngagement(0)
                .recentlyServed(0)
                .religiousReasons(0)
                .student(0)
                .travellingDifficulties(0)
                .workRelated(0)
                .build());
    }


    @Test
    void viewByPoolTransferredPool() {

        JurySummoningMonitorReportRequest payload =  JurySummoningMonitorReportRequest.builder()
            .searchBy("POOL")
            .poolNumber("416240801")
            .build();

        testBuilder()
            .payload(payload)
            .triggerValid()
            .responseConsumer(this::verifyAndRemoveTimeCreated)
            .assertEquals(JurySummoningMonitorReportResponse.builder()
                .headings(Map.of("court", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Court")
                        .dataType(STRING)
                        .value("GUILDFORD SITTING AT CHICHESTER (416)")
                        .build(),
                    "pool_number", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Pool number")
                        .dataType(STRING)
                        .value("416240801")
                        .build(),
                    "pool_type", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Pool type")
                        .dataType(STRING)
                        .value("CROWN COURT")
                        .build(),
                    "service_start_date", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Service start date")
                        .dataType(LOCAL_DATE)
                        .value("2024-08-06")
                        .build(),
                    "report_created", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Report created")
                        .dataType(LOCAL_DATE)
                        .value(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE))
                        .build()))
                .totalJurorsNeeded(10)
                .bureauDeferralsIncluded(0)
                .bureauToSupply(10)
                .initiallySummoned(10)
                .ratio(1.0)
                .additionalSummonsIssued(0)
                .reminderLettersIssued(1)
                .totalConfirmedJurors(3)
                .deferralsRefused(1)
                .excusalsRefused(1)
                .totalUnavailable(7)
                .nonResponded(4)
                .undeliverable(0)
                .awaitingInformation(0)
                .disqualifiedPoliceCheck(0)
                .disqualifiedOther(1)
                .deferred(1)
                .postponed(0)
                .excused(1)
                .bereavement(0)
                .carer(0)
                .childcare(0)
                .cjsEmployment(0)
                .criminalRecord(0)
                .deceased(0)
                .deferredByCourt(0)
                .excusedByBureau(0)
                .financialHardship(1)
                .forces(0)
                .holiday(0)
                .ill(0)
                .languageDifficulties(0)
                .medical(0)
                .mentalHealth(0)
                .movedFromArea(0)
                .other(0)
                .personalEngagement(0)
                .recentlyServed(0)
                .religiousReasons(0)
                .student(0)
                .travellingDifficulties(0)
                .workRelated(0)
                .build());
    }


    @Test
    void viewByCourt() {

        JurySummoningMonitorReportRequest payload =  JurySummoningMonitorReportRequest.builder()
            .searchBy("COURT")
            .allCourts(false)
            .courtLocCodes(List.of("774"))
            .fromDate(LocalDate.parse("2024-08-01"))
            .toDate(LocalDate.parse("2024-08-20"))
            .build();

        testBuilder()
            .payload(payload)
            .triggerValid()
            .responseConsumer(this::verifyAndRemoveTimeCreated)
            .assertEquals(JurySummoningMonitorReportResponse.builder()
                .headings(Map.of("courts", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Courts")
                        .dataType(STRING)
                        .value("WELSHPOOL (774)")
                        .build(),
                    "date_from", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Date from")
                        .dataType(LOCAL_DATE)
                        .value("2024-08-01")
                        .build(),
                    "date_to", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Date to")
                        .dataType(LOCAL_DATE)
                        .value("2024-08-20")
                        .build(),
                    "report_created", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Report created")
                        .dataType(LOCAL_DATE)
                        .value(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE))
                        .build()))
                .totalJurorsNeeded(11)
                .bureauDeferralsIncluded(0)
                .bureauToSupply(11)
                .initiallySummoned(3)
                .ratio(0.27)
                .additionalSummonsIssued(0)
                .reminderLettersIssued(0)
                .totalConfirmedJurors(1)
                .deferralsRefused(0)
                .excusalsRefused(0)
                .totalUnavailable(2)
                .nonResponded(2)
                .undeliverable(0)
                .awaitingInformation(0)
                .disqualifiedPoliceCheck(0)
                .disqualifiedOther(0)
                .deferred(0)
                .postponed(0)
                .excused(0)
                .bereavement(0)
                .carer(0)
                .childcare(0)
                .cjsEmployment(0)
                .criminalRecord(0)
                .deceased(0)
                .deferredByCourt(0)
                .excusedByBureau(0)
                .financialHardship(0)
                .forces(0)
                .holiday(0)
                .ill(0)
                .languageDifficulties(0)
                .medical(0)
                .mentalHealth(0)
                .movedFromArea(0)
                .other(0)
                .personalEngagement(0)
                .recentlyServed(0)
                .religiousReasons(0)
                .student(0)
                .travellingDifficulties(0)
                .workRelated(0)
                .build());
    }

    @Test
    void viewByCourts() {

        JurySummoningMonitorReportRequest payload =  JurySummoningMonitorReportRequest.builder()
            .searchBy("COURT")
            .allCourts(false)
            .courtLocCodes(List.of("415","774"))
            .fromDate(LocalDate.parse("2024-08-01"))
            .toDate(LocalDate.parse("2024-08-20"))
            .build();

        testBuilder()
            .payload(payload)
            .triggerValid()
            .responseConsumer(this::verifyAndRemoveTimeCreated)
            .assertEquals(JurySummoningMonitorReportResponse.builder()
                .headings(Map.of("courts", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Courts")
                        .dataType(STRING)
                        .value("CHESTER (415), WELSHPOOL (774)")
                        .build(),
                    "date_from", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Date from")
                        .dataType(LOCAL_DATE)
                        .value("2024-08-01")
                        .build(),
                    "date_to", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Date to")
                        .dataType(LOCAL_DATE)
                        .value("2024-08-20")
                        .build(),
                    "report_created", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Report created")
                        .dataType(LOCAL_DATE)
                        .value(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE))
                        .build()))
                .totalJurorsNeeded(28)
                .bureauDeferralsIncluded(1)
                .bureauToSupply(27)
                .initiallySummoned(19)
                .ratio(0.7)
                .additionalSummonsIssued(10)
                .reminderLettersIssued(2)
                .totalConfirmedJurors(5)
                .deferralsRefused(1)
                .excusalsRefused(1)
                .totalUnavailable(24)
                .nonResponded(13)
                .undeliverable(1)
                .awaitingInformation(1)
                .disqualifiedPoliceCheck(1)
                .disqualifiedOther(3)
                .deferred(1)
                .postponed(1)
                .excused(3)
                .bereavement(0)
                .carer(0)
                .childcare(0)
                .cjsEmployment(0)
                .criminalRecord(0)
                .deceased(1)
                .deferredByCourt(0)
                .excusedByBureau(1)
                .financialHardship(0)
                .forces(0)
                .holiday(0)
                .ill(0)
                .languageDifficulties(0)
                .medical(0)
                .mentalHealth(1)
                .movedFromArea(0)
                .other(0)
                .personalEngagement(0)
                .recentlyServed(0)
                .religiousReasons(0)
                .student(0)
                .travellingDifficulties(0)
                .workRelated(0)
                .build());
    }

    @Test
    void viewByAllCourts() {

        JurySummoningMonitorReportRequest payload =  JurySummoningMonitorReportRequest.builder()
            .searchBy("COURT")
            .allCourts(true)
            .fromDate(LocalDate.parse("2024-08-01"))
            .toDate(LocalDate.parse("2024-08-07"))
            .build();

        testBuilder()
            .payload(payload)
            .triggerValid()
            .responseConsumer(this::verifyAndRemoveTimeCreated)
            .assertEquals(JurySummoningMonitorReportResponse.builder()
                .headings(Map.of("courts", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Courts")
                        .dataType(STRING)
                        .value("All courts")
                        .build(),
                    "date_from", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Date from")
                        .dataType(LOCAL_DATE)
                        .value("2024-08-01")
                        .build(),
                    "date_to", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Date to")
                        .dataType(LOCAL_DATE)
                        .value("2024-08-07")
                        .build(),
                    "report_created", AbstractReportResponse.DataTypeValue.builder()
                        .displayName("Report created")
                        .dataType(LOCAL_DATE)
                        .value(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE))
                        .build()))
                .totalJurorsNeeded(27)
                .bureauDeferralsIncluded(1)
                .bureauToSupply(26)
                .initiallySummoned(26)
                .ratio(1.0)
                .additionalSummonsIssued(10)
                .reminderLettersIssued(3)
                .totalConfirmedJurors(7)
                .deferralsRefused(2)
                .excusalsRefused(2)
                .totalUnavailable(29)
                .nonResponded(15)
                .undeliverable(1)
                .awaitingInformation(1)
                .disqualifiedPoliceCheck(1)
                .disqualifiedOther(4)
                .deferred(2)
                .postponed(1)
                .excused(4)
                .bereavement(0)
                .carer(0)
                .childcare(0)
                .cjsEmployment(0)
                .criminalRecord(0)
                .deceased(1)
                .deferredByCourt(0)
                .excusedByBureau(1)
                .financialHardship(1)
                .forces(0)
                .holiday(0)
                .ill(0)
                .languageDifficulties(0)
                .medical(0)
                .mentalHealth(1)
                .movedFromArea(0)
                .other(0)
                .personalEngagement(0)
                .recentlyServed(0)
                .religiousReasons(0)
                .student(0)
                .travellingDifficulties(0)
                .workRelated(0)
                .build());
    }

    @Test
    void unhappyCourtUser() {

        JurySummoningMonitorReportRequest payload =  JurySummoningMonitorReportRequest.builder()
            .searchBy("POOL")
            .poolNumber("415230701")
            .build();

        testBuilder()
            .payload(payload)
            .jwt(getCourtJwt())
            .triggerInvalid()
            .assertForbiddenResponse();
    }

    private String getCourtJwt() {
        return createJwt(
            "test_court_standard",
            "415",
            UserType.COURT,
            Set.of(),
            "415","462"
        );
    }

    void verifyAndRemoveTimeCreated(JurySummoningMonitorReportResponse response) {
        Assertions.assertThat(response).isNotNull();
        Assertions.assertThat(response.getHeadings()).isNotNull();
        Assertions.assertThat(response.getHeadings().containsKey("report_created")).isTrue();

        AbstractReportResponse.DataTypeValue timeCreated =
            response.getHeadings().get("time_created");
        Assertions.assertThat(timeCreated).isNotNull();
        Assertions.assertThat(timeCreated.getDisplayName()).isEqualTo("Time created");
        Assertions.assertThat(timeCreated.getDataType()).isEqualTo("LocalDateTime");
        Assertions.assertThat(timeCreated.getValue()).isNotNull();
        LocalDateTime localDateTime = LocalDateTime.parse((String) timeCreated.getValue(),
            DateTimeFormatter.ISO_DATE_TIME);
        Assertions.assertThat(localDateTime).isCloseTo(LocalDateTime.now(),
            within(10, ChronoUnit.SECONDS));
        response.getHeadings().remove("time_created");
    }

}
