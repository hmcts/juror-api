package uk.gov.hmcts.juror.api.moj.report.bespoke;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.TestUtils;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.moj.audit.dto.JurorAudit;
import uk.gov.hmcts.juror.api.moj.controller.reports.request.StandardReportRequest;
import uk.gov.hmcts.juror.api.moj.controller.reports.response.AbstractReportResponse;
import uk.gov.hmcts.juror.api.moj.domain.Juror;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.PoolRequest;
import uk.gov.hmcts.juror.api.moj.domain.PoolType;
import uk.gov.hmcts.juror.api.moj.domain.RevisionInfo;
import uk.gov.hmcts.juror.api.moj.domain.Role;
import uk.gov.hmcts.juror.api.moj.domain.User;
import uk.gov.hmcts.juror.api.moj.report.bespoke.AbstractJurorAmendmentReport.Changed;
import uk.gov.hmcts.juror.api.moj.report.bespoke.AbstractJurorAmendmentReport.JurorAmendmentReportRow;
import uk.gov.hmcts.juror.api.moj.service.JurorPoolService;
import uk.gov.hmcts.juror.api.moj.service.JurorServiceMod;
import uk.gov.hmcts.juror.api.moj.service.UserService;
import uk.gov.hmcts.juror.api.moj.service.audit.JurorAuditService;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JurorAmendmentReportsTest {

    private static final String COURT = "415";
    private static final String JUROR = "123456789";
    private static final String POOL = "415260301";
    private static final String OFFICER = "test-officer";
    private static final long FIRST_REVISION_TIME = 1_735_689_600_000L;
    private static final LocalDate FROM = LocalDate.of(2025, 1, 1);
    private static final LocalDate TO = LocalDate.of(2025, 1, 3);

    @Mock
    private JurorAuditService auditService;
    @Mock
    private JurorServiceMod jurorService;
    @Mock
    private UserService users;
    @Mock
    private JurorPoolService pools;

    @BeforeEach
    void signIn() {
        TestUtils.mockCourtUser(COURT, COURT, Set.of(Role.SENIOR_JUROR_OFFICER));
    }

    @AfterEach
    void signOut() {
        TestUtils.afterAll();
    }

    @Test
    void dateReportIncludesChangesFromTheRevisionBeforeTheWindow() {
        JurorAudit oldestInRange = audit(JUROR, "Middle", FROM, FIRST_REVISION_TIME + 1000);
        JurorAudit latest = audit(JUROR, "Latest", TO, FIRST_REVISION_TIME + 2000);
        JurorAudit beforeRange = audit(JUROR, "Initial", FROM, FIRST_REVISION_TIME);
        JurorAudit other = audit("123456780", "Another", FROM, FIRST_REVISION_TIME + 1000);
        when(auditService.getAllAuditsChangedBetweenAndHasCourt(FROM, TO, List.of(COURT, COURT)))
            .thenReturn(List.of(oldestInRange, other, latest));
        when(auditService.getPreviousJurorAudit(any(JurorAudit.class)))
            .thenAnswer(invocation -> invocation.getArgument(0) == oldestInRange ? beforeRange : null);
        when(users.findUserByUsernameOpt(OFFICER))
            .thenReturn(Optional.of(User.builder().name("Example Officer").build()));
        JurorAmendmentByDateReport report = new JurorAmendmentByDateReport(auditService, jurorService, users);
        StandardReportRequest request = StandardReportRequest.builder().fromDate(FROM).toDate(TO).build();

        JurorAmendmentReportResponse response = report.getStandardReportResponse(request);

        assertThat(response.getHeadings().get("date_from").getValue()).isEqualTo(FROM.toString());
        assertThat(response.getHeadings().get("date_to").getValue()).isEqualTo(TO.toString());
        assertThat(response.getTableData().getData())
            .extracting(JurorAmendmentReportRow::getChanged, JurorAmendmentReportRow::getFrom,
                JurorAmendmentReportRow::getTo)
            .containsExactlyInAnyOrder(tuple(Changed.DATE_OF_BIRTH, FROM.toString(), TO.toString()),
                tuple(Changed.LAST_NAME, "Middle", "Latest"), tuple(Changed.LAST_NAME, "Initial", "Middle"));
        assertThat(response.getTableData().getData()).allSatisfy(row ->
            assertThat(row.getChangedBy()).isEqualTo("Example Officer"));
        assertThat(response.getTableData().getData()).extracting(JurorAmendmentReportRow::getChangedOn)
            .isSortedAccordingTo(Comparator.reverseOrder());
    }

    @Test
    void jurorReportShowsPreviousValuesAndIdentifiesTheJurorInTheHeading() {
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR);
        juror.setFirstName("Sample");
        juror.setLastName("Juror");
        JurorPool association = new JurorPool();
        association.setOwner(COURT);
        juror.setAssociatedPools(Set.of(association));
        when(jurorService.getJurorFromJurorNumber(JUROR)).thenReturn(juror);
        givenLastNameChange("Previous", "Current");
        JurorAmendmentByJurorReport report = new JurorAmendmentByJurorReport(auditService, jurorService, users);

        JurorAmendmentReportResponse response = report.getStandardReportResponse(
            StandardReportRequest.builder().jurorNumber(JUROR).build());

        assertThat(response.getHeadings().get("juror_number").getValue()).isEqualTo(JUROR);
        assertThat(response.getTableData().getHeadings()).extracting(AbstractReportResponse.TableData.Heading::getId)
            .doesNotContain("juror_number", "to");
        assertThat(response.getTableData().getData()).singleElement().satisfies(row -> {
            assertThat(row.getJurorNumber()).isNull();
            assertThat(row.getFrom()).isEqualTo("Previous");
            assertThat(row.getTo()).isNull();
            assertThat(row.getChangedBy()).isEqualTo(OFFICER);
        });
    }

    @Test
    void poolReportShowsChangesForPoolMembers() {
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR);
        JurorPool member = new JurorPool();
        member.setJuror(juror);
        CourtLocation court = new CourtLocation();
        court.setName("Example Court");
        court.setLocCode(COURT);
        PoolType poolType = new PoolType("CRO", "Crown");
        PoolRequest pool = new PoolRequest();
        pool.setPoolNumber(POOL);
        pool.setOwner(COURT);
        pool.setReturnDate(FROM);
        pool.setCourtLocation(court);
        pool.setPoolType(poolType);
        pool.setJurorPools(List.of(member));
        when(pools.getPoolRequest(POOL)).thenReturn(pool);
        givenLastNameChange("Previous", "Current");
        JurorAmendmentByPoolReport report = new JurorAmendmentByPoolReport(pools, auditService, jurorService, users);

        JurorAmendmentReportResponse response = report.getStandardReportResponse(
            StandardReportRequest.builder().poolNumber(POOL).build());

        assertThat(response.getHeadings().get("pool_number").getValue()).isEqualTo(POOL);
        assertThat(response.getHeadings().get("pool_type").getValue()).isEqualTo("Crown");
        assertThat(response.getTableData().getData()).singleElement().satisfies(row -> {
            assertThat(row.getJurorNumber()).isEqualTo(JUROR);
            assertThat(row.getFrom()).isEqualTo("Previous");
            assertThat(row.getTo()).isEqualTo("Current");
        });
    }

    private void givenLastNameChange(String before, String after) {
        when(auditService.getAllAuditsFor(List.of(JUROR))).thenReturn(List.of(
            audit(JUROR, before, FROM, FIRST_REVISION_TIME),
            audit(JUROR, after, FROM, FIRST_REVISION_TIME + 1000)));
    }

    private static JurorAudit audit(String jurorNumber, String lastName, LocalDate dateOfBirth, long timestamp) {
        return JurorAudit.builder().jurorNumber(jurorNumber).lastName(lastName).dateOfBirth(dateOfBirth)
            .revisionInfo(RevisionInfo.builder().timestamp(timestamp).changedBy(OFFICER).build()).build();
    }
}
