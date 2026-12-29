package uk.gov.hmcts.juror.api.moj.service.report;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.moj.controller.reports.request.JurySummoningMonitorReportRequest;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.AbstractReportResponse;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.JurySummoningMonitorReportResponse;
import uk.gov.hmcts.juror.api.moj.domain.PoolRequest;
import uk.gov.hmcts.juror.api.moj.domain.PoolType;
import uk.gov.hmcts.juror.api.moj.exception.MojException;
import uk.gov.hmcts.juror.api.moj.repository.CourtLocationRepository;
import uk.gov.hmcts.juror.api.moj.repository.CourtQueriesRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorPoolRepository;
import uk.gov.hmcts.juror.api.moj.repository.PoolRequestRepository;
import uk.gov.hmcts.juror.api.moj.utils.PoolRequestUtils;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.codehaus.groovy.runtime.DefaultGroovyMethods.round;

@Service
@Slf4j
@RequiredArgsConstructor(onConstructor_ = {@Autowired})
public class JurySummoningMonitorReportServiceImpl implements JurySummoningMonitorReportService {
    private final JurorPoolRepository jurorPoolRepository;
    private final CourtLocationRepository courtLocationRepository;
    private final PoolRequestRepository poolRequestRepository;
    private final CourtQueriesRepository courtQueriesRepository;

    @Override
    public JurySummoningMonitorReportResponse viewJurySummoningMonitorReport(
        JurySummoningMonitorReportRequest jurySummoningMonitorReportRequest) {

        final boolean isSearchByPool = "POOL".equals(jurySummoningMonitorReportRequest.getSearchBy());

        JurySummoningMonitorReportResponse response = new JurySummoningMonitorReportResponse();

        setupResponseHeaders(isSearchByPool, jurySummoningMonitorReportRequest, response);

        if (isSearchByPool) {
            try {
                String result =
                    jurorPoolRepository
                        .getJurySummoningMonitorReportByPool(jurySummoningMonitorReportRequest.getPoolNumber());
                setupResponseDto(response, result);

            } catch (Exception e) {
                log.error("Error getting jury summoning monitor report by pool", e);
                throw new MojException.InternalServerError("Error getting jury summoning monitor report by pool", e);
            }
        } else {

            String courtLocCodes = jurySummoningMonitorReportRequest.isAllCourts()
                ? String.join(",", courtQueriesRepository.getAllCourtLocCodes(false))
                : String.join(",", jurySummoningMonitorReportRequest.getCourtLocCodes());
            try {
                String result =
                    jurorPoolRepository.getJurySummoningMonitorReportByCourt(courtLocCodes,
                        jurySummoningMonitorReportRequest.getFromDate(),
                        jurySummoningMonitorReportRequest.getToDate());
                setupResponseDto(response, result);

            } catch (Exception e) {
                log.error("Error getting jury summoning monitor report by court", e);
                throw new MojException.InternalServerError("Error getting jury summoning monitor report by court", e);
            }
        }
        return response;
    }

    private void setupResponseDto(JurySummoningMonitorReportResponse response, String result) {
        if (result != null && !result.isEmpty()) {
            List<String> values = Arrays.stream(result.split(",")).map(
                item -> "null".equals(item) ? "0" : item).collect(Collectors.toList());
            setupResponse(response, values);
        }
    }

    private void setupResponse(JurySummoningMonitorReportResponse response, List<String> result) {
        response.setTotalJurorsNeeded(Integer.parseInt(result.getFirst()));
        response.setBureauDeferralsIncluded(Integer.parseInt(result.get(1)));

        response.setBureauToSupply(response.getTotalJurorsNeeded() - response.getBureauDeferralsIncluded());

        // result.get(2) is not used (disqualified on selection)
        response.setInitiallySummoned(Integer.parseInt(result.get(3)));
        response.setAdditionalSummonsIssued(Integer.parseInt(result.get(4)));
        response.setReminderLettersIssued(Integer.parseInt(result.get(5)));
        response.setTotalConfirmedJurors(Integer.parseInt(result.get(6)));
        response.setExcusalsRefused(Integer.parseInt(result.get(7)));
        response.setDeferralsRefused(Integer.parseInt(result.get(8)));
        response.setDisqualifiedPoliceCheck(Integer.parseInt(result.get(9)));

        // includes disqualified on selection
        response.setDisqualifiedOther(Integer.parseInt(result.get(10)));

        // count of currently deferred jurors (active)
        response.setDeferred(Integer.parseInt(result.get(11)));
        // count of currently postponed jurors (active)
        response.setPostponed(Integer.parseInt(result.get(12)));

        response.setNonResponded(Integer.parseInt(result.get(13)));
        response.setUndeliverable(Integer.parseInt(result.get(14)));
        response.setTotalUnavailable(Integer.parseInt(result.get(15)));

        // set all the excusal reasons
        response.setMovedFromArea(Integer.parseInt(result.get(16)));
        response.setStudent(Integer.parseInt(result.get(17)));
        response.setChildcare(Integer.parseInt(result.get(18)));
        response.setDeceased(Integer.parseInt(result.get(19)));
        response.setForces(Integer.parseInt(result.get(20)));
        response.setFinancialHardship(Integer.parseInt(result.get(21)));
        response.setIll(Integer.parseInt(result.get(22)));
        response.setExcusedByBureau(Integer.parseInt(result.get(23)));
        response.setCriminalRecord(Integer.parseInt(result.get(24)));
        response.setLanguageDifficulties(Integer.parseInt(result.get(25)));
        response.setMedical(Integer.parseInt(result.get(26)));
        response.setMentalHealth(Integer.parseInt(result.get(27)));
        response.setOther(Integer.parseInt(result.get(28)));
        response.setPostponementOfService(Integer.parseInt(result.get(29)));
        response.setReligiousReasons(Integer.parseInt(result.get(30)));
        response.setRecentlyServed(Integer.parseInt(result.get(31)));
        response.setTravellingDifficulties(Integer.parseInt(result.get(32)));
        response.setWorkRelated(Integer.parseInt(result.get(33)));
        response.setCarer(Integer.parseInt(result.get(34)));
        response.setHoliday(Integer.parseInt(result.get(35)));
        response.setBereavement(Integer.parseInt(result.get(36)));
        response.setCjsEmployment(Integer.parseInt(result.get(37)));
        response.setDeferredByCourt(Integer.parseInt(result.get(38)));
        response.setPersonalEngagement(Integer.parseInt(result.get(39)));
        // result.get(40) is not used - not listed above
        response.setSocialEngagement(Integer.parseInt(result.get(44)));
        // end of excusal reasons

        response.setExcused(response.getTotalExcused());

        response.setAwaitingInformation(Integer.parseInt(result.get(41)));

        // result.get(42) is not used - all deferrals regardless of current juror status
        // result.get(43) is not used - all postponements regardless of current juror status

        if (response.getTotalJurorsNeeded() - response.getBureauDeferralsIncluded() > 0) {
            response.setRatio(
                round((double) response.getInitiallySummoned()
                    / (response.getTotalJurorsNeeded() - response.getBureauDeferralsIncluded()), 2));
        } else {
            response.setRatio(0.0);
        }
    }

    private void setupResponseHeaders(boolean isSearchByPool,
                                      JurySummoningMonitorReportRequest jurySummoningMonitorReportRequest,
                                      JurySummoningMonitorReportResponse response) {
        if (isSearchByPool) {

            String poolNumber = jurySummoningMonitorReportRequest.getPoolNumber();

            log.info("User {} viewing jury summoning monitor report by pool for pool number: {}",
                SecurityUtil.getActiveLogin(),
                poolNumber);

            PoolRequest poolRequest = PoolRequestUtils.getActivePoolRecord(poolRequestRepository, poolNumber);

            response.setHeadings(
                getSearchByPoolHeaders(poolRequest.getCourtLocation(), poolNumber, poolRequest.getPoolType(),
                    poolRequest.getReturnDate()));

        } else {
            log.info("User {} viewing jury summoning monitor report by court",
                SecurityUtil.getActiveLogin());

            if (!jurySummoningMonitorReportRequest.isAllCourts()
                && (jurySummoningMonitorReportRequest.getCourtLocCodes() == null
                || jurySummoningMonitorReportRequest.getCourtLocCodes().isEmpty())) {
                throw new MojException.BadRequest("No court locations provided", null);
            }

            response.setHeadings(getSearchByCourts(jurySummoningMonitorReportRequest.getCourtLocCodes(),
                jurySummoningMonitorReportRequest.isAllCourts(),
                jurySummoningMonitorReportRequest.getFromDate(),
                jurySummoningMonitorReportRequest.getToDate()));
        }
    }

    private Map<String, AbstractReportResponse.DataTypeValue>
        getSearchByPoolHeaders(CourtLocation court, String poolNumber, PoolType poolType,
                           LocalDate serviceStartDate) {

        String courtName = court.getName() + " (" + court.getLocCode() + ")";
        return Map.of(
            "court", AbstractReportResponse.DataTypeValue.builder()
                .displayName(ReportHeading.COURT.getDisplayName())
                .dataType(ReportHeading.COURT.getDataType())
                .value(courtName)
                .build(),
            "pool_number", AbstractReportResponse.DataTypeValue.builder()
                .displayName(ReportHeading.POOL_NUMBER.getDisplayName())
                .dataType(ReportHeading.POOL_NUMBER.getDataType())
                .value(poolNumber)
                .build(),
            "pool_type", AbstractReportResponse.DataTypeValue.builder()
                .displayName(ReportHeading.POOL_TYPE.getDisplayName())
                .dataType(ReportHeading.POOL_TYPE.getDataType())
                .value(poolType.getDescription())
                .build(),
            "service_start_date", AbstractReportResponse.DataTypeValue.builder()
                .displayName(ReportHeading.SERVICE_START_DATE.getDisplayName())
                .dataType(ReportHeading.SERVICE_START_DATE.getDataType())
                .value(serviceStartDate.format(DateTimeFormatter.ISO_LOCAL_DATE))
                .build(),
            "report_created", AbstractReportResponse.DataTypeValue.builder()
                .displayName(ReportHeading.REPORT_CREATED.getDisplayName())
                .dataType(ReportHeading.REPORT_CREATED.getDataType())
                .value(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE))
                .build(),
            "time_created", AbstractReportResponse.DataTypeValue.builder()
                .displayName(ReportHeading.TIME_CREATED.getDisplayName())
                .dataType(ReportHeading.TIME_CREATED.getDataType())
                .value(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                .build()
        );
    }

    private Map<String, AbstractReportResponse.DataTypeValue>
        getSearchByCourts(List<String> courtsList, boolean allCourts, LocalDate reportFrom, LocalDate reportTo) {

        String courts = "All courts";
        if (!allCourts) {

            StringBuilder courtsBuilder = new StringBuilder();

            courtLocationRepository.findByLocCodeInOrderByName(courtsList).stream().forEach(c ->
                courtsBuilder.append(c.getName()).append(" (").append(c.getLocCode()).append("), ")
            );

            // remove the trailing comma if we have any courts
            if (courtsBuilder.length() > 2) {
                courtsBuilder.deleteCharAt(courtsBuilder.length() - 2);
            }
            courts = courtsBuilder.toString().trim();
        }

        return Map.of(
            "courts", AbstractReportResponse.DataTypeValue.builder()
                .displayName(ReportHeading.COURTS.getDisplayName())
                .dataType(ReportHeading.COURTS.getDataType())
                .value(courts)
                .build(),
            "date_from", AbstractReportResponse.DataTypeValue.builder()
                .displayName(ReportHeading.DATE_FROM.getDisplayName())
                .dataType(ReportHeading.DATE_FROM.getDataType())
                .value(reportFrom.format(DateTimeFormatter.ISO_LOCAL_DATE))
                .build(),
            "date_to", AbstractReportResponse.DataTypeValue.builder()
                .displayName(ReportHeading.DATE_TO.getDisplayName())
                .dataType(ReportHeading.DATE_TO.getDataType())
                .value(reportTo.format(DateTimeFormatter.ISO_LOCAL_DATE))
                .build(),
            "report_created", AbstractReportResponse.DataTypeValue.builder()
                .displayName(ReportHeading.REPORT_CREATED.getDisplayName())
                .dataType(ReportHeading.REPORT_CREATED.getDataType())
                .value(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE))
                .build(),
            "time_created", AbstractReportResponse.DataTypeValue.builder()
                .displayName(ReportHeading.TIME_CREATED.getDisplayName())
                .dataType(ReportHeading.TIME_CREATED.getDataType())
                .value(LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                .build()
        );
    }


    public enum ReportHeading {
        POOL_NUMBER("Pool number", String.class.getSimpleName()),
        DATE_FROM("Date from", LocalDate.class.getSimpleName()),
        DATE_TO("Date to", LocalDate.class.getSimpleName()),
        SERVICE_START_DATE("Service start date", LocalDate.class.getSimpleName()),
        REPORT_CREATED("Report created", LocalDate.class.getSimpleName()),
        TIME_CREATED("Time created", LocalDateTime.class.getSimpleName()),
        POOL_TYPE("Pool type", String.class.getSimpleName()),
        COURT("Court", String.class.getSimpleName()),
        COURTS("Courts", String.class.getSimpleName());

        private final String displayName;

        private final String dataType;

        ReportHeading(String displayName, String dataType) {
            this.displayName = displayName;
            this.dataType = dataType;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getDataType() {
            return dataType;
        }
    }
}
