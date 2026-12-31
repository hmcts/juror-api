package uk.gov.hmcts.juror.api.bureau.service;

import com.querydsl.core.types.dsl.BooleanExpression;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import uk.gov.hmcts.juror.api.bureau.controller.request.JurorResponseSearchRequest;
import uk.gov.hmcts.juror.api.bureau.controller.response.JurorResponseSearchResults;
import uk.gov.hmcts.juror.api.bureau.domain.BureauJurorDetailQueries;
import uk.gov.hmcts.juror.api.moj.domain.ModJurorDetail;
import uk.gov.hmcts.juror.api.moj.repository.JurorDetailRepositoryMod;
import uk.gov.hmcts.juror.api.moj.service.AppSettingService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JurorResponseSearchServiceTest {

    private static final String JUROR = "123456789";

    @Mock
    private AppSettingService settings;
    @Mock
    private JurorDetailRepositoryMod repository;
    @Mock
    private UrgencyService urgency;

    private JurorResponseSearchServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new JurorResponseSearchServiceImpl(settings, repository, new BureauTransformsServiceImpl(urgency));
    }

    @Test
    void returnsAnEmptyResultWhenOnlyTeamLeaderFiltersAreSuppliedByAnOfficer() {
        JurorResponseSearchRequest request = new JurorResponseSearchRequest();
        request.setUrgentsOnly(true);

        assertThat(service.searchForResponses(request, false).getResponses()).isEmpty();
        assertThat(service.searchForResponses(new JurorResponseSearchRequest(), true).getResponses()).isEmpty();
        verifyNoInteractions(settings, repository, urgency);
    }

    @ParameterizedTest
    @CsvSource({"true, 20, 20", "true, -1, 250", "false, 15, 15", "false,, 1000"})
    void appliesRoleSpecificFiltersAndLimits(boolean manager, Integer configuredLimit, int effectiveLimit) {
        JurorResponseSearchRequest request = new JurorResponseSearchRequest();
        request.setJurorNumber(JUROR);
        request.setLastName("Sample");
        request.setPostCode("ZZ1 1ZZ");
        request.setPoolNumber("415260301");
        request.setUrgentsOnly(true);
        request.setStaffAssigned("test-staff");
        request.setStatus(List.of("TODO"));
        request.setCourtCode("415");

        BooleanExpression filters = BureauJurorDetailQueries.byJurorNumber(JUROR)
            .and(BureauJurorDetailQueries.byLastName("Sample"))
            .and(BureauJurorDetailQueries.byPostcode("ZZ1 1ZZ"))
            .and(BureauJurorDetailQueries.byPoolNumber("415260301"));
        if (manager) {
            when(settings.getTeamLeaderSearchResultLimit()).thenReturn(configuredLimit);
            filters = filters.and(BureauJurorDetailQueries.urgentsOnly())
                .and(BureauJurorDetailQueries.byMemberOfStaffAssigned("test-staff"))
                .and(BureauJurorDetailQueries.byStatus(List.of("TODO")))
                .and(BureauJurorDetailQueries.byCourtCode("415"));
        } else {
            when(settings.getBureauOfficerSearchResultLimit()).thenReturn(configuredLimit);
        }

        ModJurorDetail row = new ModJurorDetail();
        row.setJurorNumber(JUROR);
        row.setNewLastName("Sample");
        row.setSlaOverdue(true);
        PageRequest page = PageRequest.of(0, effectiveLimit, Sort.Direction.ASC, "dateReceived");
        when(repository.findAll(filters.and(BureauJurorDetailQueries.filterByActiveStatus()), page))
            .thenReturn(new PageImpl<>(List.of(row), page, 1200));
        when(urgency.flagSlaOverdueForResponse(row)).thenReturn(row);

        JurorResponseSearchResults result = service.searchForResponses(request, manager);

        assertThat(result.getResponses()).singleElement().satisfies(response -> {
            assertThat(response.getJurorNumber()).isEqualTo(JUROR);
            assertThat(response.getLastName()).isEqualTo("Sample");
            assertThat(response.getSlaOverdue()).isTrue();
        });
        assertThat(result.getMeta().getMax()).isEqualTo(effectiveLimit);
        assertThat(result.getMeta().getTotal()).isEqualTo(1200);
    }
}
