package uk.gov.hmcts.juror.api.moj.service.report;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.FinancialAuditReportResponse;
import uk.gov.hmcts.juror.api.moj.controller.request.FilterableJurorDetailsRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.request.expense.ExpenseDetailsWithOriginalDto;
import uk.gov.hmcts.juror.api.moj.controller.response.FilterableJurorDetailsResponseDto;
import uk.gov.hmcts.juror.api.moj.domain.Appearance;
import uk.gov.hmcts.juror.api.moj.domain.FinancialAuditDetails;
import uk.gov.hmcts.juror.api.moj.domain.User;
import uk.gov.hmcts.juror.api.moj.enumeration.AttendanceType;
import uk.gov.hmcts.juror.api.moj.service.FinancialAuditService;
import uk.gov.hmcts.juror.api.moj.service.JurorRecordService;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FinancialAuditReportServiceImplTest {
    private static final String COURT = "415";
    private static final String JUROR = "123456789";
    private static final LocalDate ATTENDED = LocalDate.of(2026, 3, 2);

    @Mock
    private FinancialAuditService audit;
    @Mock
    private JurorRecordService jurorRecords;

    @ParameterizedTest
    @EnumSource(value = FinancialAuditDetails.Type.class,
        names = {"FOR_APPROVAL", "FOR_APPROVAL_EDIT", "REAPPROVED_BACS"})
    void combinesTheCorrectExpenseRevisionsAndReportMetadata(FinancialAuditDetails.Type type) {
        FinancialAuditDetails saved = record(type, 25L, 4L, "reviewer");
        FinancialAuditDetails submitted = record(FinancialAuditDetails.Type.FOR_APPROVAL, 24L, 3L, "submitter");
        Appearance earlier = expense(ATTENDED, "15");
        Appearance later = expense(ATTENDED.plusDays(1), "20");
        final Appearance original = expense(ATTENDED, "5");
        final boolean edit = type == FinancialAuditDetails.Type.FOR_APPROVAL_EDIT;
        final boolean reapproved = type == FinancialAuditDetails.Type.REAPPROVED_BACS;

        when(audit.getFinancialAuditDetails(25L, COURT)).thenReturn(saved);
        when(audit.getLastFinancialAuditDetailsFromTypes(saved, Set.of(
            FinancialAuditDetails.Type.FOR_APPROVAL, FinancialAuditDetails.Type.FOR_APPROVAL_EDIT,
            FinancialAuditDetails.Type.APPROVED_EDIT))).thenReturn(submitted);
        when(audit.getAppearances(saved)).thenReturn(List.of(later, earlier));
        if (edit) {
            when(audit.getPreviousAppearance(saved, earlier)).thenReturn(original);
            when(audit.getPreviousAppearance(saved, later)).thenReturn(original);
        } else if (reapproved) {
            when(audit.getPreviousApprovedValue(saved, earlier)).thenReturn(original);
            when(audit.getPreviousApprovedValue(saved, later)).thenReturn(original);
        }
        FilterableJurorDetailsResponseDto current = mock(FilterableJurorDetailsResponseDto.class);
        FilterableJurorDetailsResponseDto previous = mock(FilterableJurorDetailsResponseDto.class);
        when(jurorRecords.getJurorDetails(any(FilterableJurorDetailsRequestDto.class))).thenAnswer(invocation -> {
            FilterableJurorDetailsRequestDto lookup = invocation.getArgument(0);
            assertThat(lookup.getJurorNumber()).isEqualTo(JUROR);
            return lookup.getJurorVersion() == 4L ? current : previous;
        });

        try (MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class)) {
            security.when(SecurityUtil::getLocCode).thenReturn(COURT);

            FinancialAuditReportResponse report = new FinancialAuditReportServiceImpl(audit, jurorRecords)
                .viewFinancialAuditReport("F25");

            assertThat(report.getFinancialAuditNumber()).isEqualTo("F25");
            assertThat(report.getAuditType()).isEqualTo(type);
            assertThat(report.getJurorDetails()).isSameAs(current);
            assertThat(report.getOriginalJurorDetails()).isSameAs(edit ? previous : null);
            assertThat(report.getSubmittedAt()).isEqualTo(submitted.getCreatedOn());
            assertThat(report.getApprovedAt()).isEqualTo(reapproved ? saved.getCreatedOn() : null);
            List<ExpenseDetailsWithOriginalDto> items = report.getExpenses().getExpenseDetails();
            assertThat(items).extracting(ExpenseDetailsWithOriginalDto::getAttendanceDate)
                .containsExactly(ATTENDED, ATTENDED.plusDays(1));
            if (edit || reapproved) {
                assertThat(items.getFirst().getOriginal().getTotalDue()).isEqualByComparingTo("5");
            } else {
                assertThat(items.getFirst().getOriginal()).isNull();
            }
            security.verify(() -> SecurityUtil.validateCourtLocationPermitted(COURT));
        }
    }

    private static FinancialAuditDetails record(FinancialAuditDetails.Type type, long id, long revision, String user) {
        return FinancialAuditDetails.builder().id(id).type(type).locCode(COURT).jurorNumber(JUROR)
            .jurorRevision(revision)
            .createdOn(LocalDateTime.of(2026, 3, 3, 10, (int) revision))
            .createdBy(User.builder().username(user).build()).build();
    }

    private static Appearance expense(LocalDate date, String total) {
        return Appearance.builder().jurorNumber(JUROR).attendanceDate(date).attendanceType(AttendanceType.FULL_DAY)
            .publicTransportDue(new BigDecimal(total)).build();
    }
}
