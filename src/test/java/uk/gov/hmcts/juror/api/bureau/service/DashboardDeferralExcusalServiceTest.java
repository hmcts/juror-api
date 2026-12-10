package uk.gov.hmcts.juror.api.bureau.service;

import com.querydsl.core.types.dsl.BooleanExpression;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.bureau.controller.request.DashboardDeferralExcusalRequestDto;
import uk.gov.hmcts.juror.api.bureau.controller.response.DashboardDeferralExcusalResponseDto.DeferralExcusalValues;
import uk.gov.hmcts.juror.api.bureau.domain.StatsDeferrals;
import uk.gov.hmcts.juror.api.bureau.domain.StatsDeferralsQueries;
import uk.gov.hmcts.juror.api.bureau.domain.StatsDeferralsRepository;
import uk.gov.hmcts.juror.api.bureau.domain.StatsExcusals;
import uk.gov.hmcts.juror.api.bureau.domain.StatsExcusalsQueries;
import uk.gov.hmcts.juror.api.bureau.domain.StatsExcusalsRepository;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardDeferralExcusalServiceTest {

    private static final String FROM = "202609";
    private static final String TO = "202612";

    @Mock
    private StatsDeferralsRepository deferrals;
    @Mock
    private StatsExcusalsRepository excusals;

    private DashboardDeferralExcusalServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new DashboardDeferralExcusalServiceImpl(
            new DashboardDeferralExcusalDataServiceImpl(deferrals, excusals));
    }

    @ParameterizedTest
    @CsvSource({"Y, Y", "Y, N", "N, Y"})
    void usesTheRequestedScopeAndWeekRange(String bureau, String court) {
        BooleanExpression deferralScope;
        BooleanExpression excusalScope;
        if ("Y".equals(bureau) && "Y".equals(court)) {
            deferralScope = StatsDeferralsQueries.deferralRecordsBetween(FROM, TO);
            excusalScope = StatsExcusalsQueries.excusalRecordsBetween(FROM, TO);
        } else if ("Y".equals(bureau)) {
            deferralScope = StatsDeferralsQueries.deferralBureauRecordsBetween(FROM, TO);
            excusalScope = StatsExcusalsQueries.excusalBureauRecordsBetween(FROM, TO);
        } else {
            deferralScope = StatsDeferralsQueries.deferralCourtRecordsBetween(FROM, TO);
            excusalScope = StatsExcusalsQueries.excusalsCourtRecordsBetween(FROM, TO);
        }
        StatsDeferrals deferral = mock(StatsDeferrals.class);
        StatsExcusals excusal = mock(StatsExcusals.class);
        when(deferrals.findAll(deferralScope)).thenReturn(List.of(deferral));
        when(excusals.findAll(excusalScope)).thenReturn(List.of(excusal));

        DeferralExcusalValues stats = service.getDeferralExcusalValues(DashboardDeferralExcusalRequestDto.builder()
            .startYearWeek(FROM).endYearWeek(TO).bureau(bureau).court(court).deferral("Y").excusal("Y").build());

        assertThat(stats.getDeferralStats()).containsExactly(deferral);
        assertThat(stats.getExcusalStats()).containsExactly(excusal);
    }

    @Test
    void skipsBothRepositoriesWhenNoOfficeIsSelected() {
        DeferralExcusalValues stats = service.getDeferralExcusalValues(DashboardDeferralExcusalRequestDto.builder()
            .startYearWeek(FROM).endYearWeek(TO).bureau("N").court("N").deferral("Y").excusal("Y").build());

        assertThat(stats.getDeferralStats()).isNull();
        assertThat(stats.getExcusalStats()).isNull();
        verifyNoInteractions(deferrals, excusals);
    }
}
