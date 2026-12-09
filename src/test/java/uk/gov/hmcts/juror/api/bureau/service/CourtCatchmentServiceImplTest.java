package uk.gov.hmcts.juror.api.bureau.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.moj.domain.CourtCatchmentArea;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.PoolRequest;
import uk.gov.hmcts.juror.api.moj.repository.CourtCatchmentAreaRepository;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorCommonResponseRepositoryMod;
import uk.gov.hmcts.juror.api.moj.service.JurorPoolService;
import uk.gov.hmcts.juror.api.moj.service.summonsmanagement.JurorResponseService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourtCatchmentServiceImplTest {
    private static final String JUROR = "123456789";

    @Mock
    private CourtCatchmentAreaRepository areas;
    @Mock
    private JurorPoolService pools;
    @Mock
    private JurorResponseService responses;
    @InjectMocks
    private CourtCatchmentServiceImpl service;

    @BeforeEach
    void setUp() {
        CourtLocation court = new CourtLocation();
        court.setLocCode("415");
        PoolRequest pool = new PoolRequest();
        pool.setCourtLocation(court);
        JurorPool membership = new JurorPool();
        membership.setPool(pool);
        when(pools.getJurorPoolFromUser(JUROR)).thenReturn(membership);
    }

    @ParameterizedTest
    @CsvSource({"ZZ1 1ZZ, Unchanged", "ZZ2 1ZZ, Changed"})
    void detectsWhetherTheRespondersPostcodeIsInTheOriginalCourtsCatchment(String postcode, String status) {
        givenPostcode(postcode);
        List<CourtCatchmentArea> catchments = List.of(area("ZZ1", "415"), area("ZZ2", "416"));
        when(areas.findAll()).thenReturn(catchments);

        assertThat(service.courtCatchmentFinder(JUROR).getCourtCatchmentStatus()).isEqualTo(status);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void requiresAPostcodeInTheResponse(String postcode) {
        givenPostcode(postcode);

        assertThatThrownBy(() -> service.courtCatchmentFinder(JUROR))
            .isInstanceOf(CourtCatchmentServiceImpl.InvalidJurorCredentialsException.class)
            .hasMessage("Post code missing from Juror response");
        verifyNoInteractions(areas);
    }

    @Test
    void reportsAPostcodeWithoutACatchment() {
        givenPostcode("ZZ2 1ZZ");
        CourtCatchmentArea catchment = area("ZZ1", "415");
        when(areas.findAll()).thenReturn(List.of(catchment));

        assertThatThrownBy(() -> service.courtCatchmentFinder(JUROR))
            .isInstanceOf(CourtCatchmentServiceImpl.LocationCodeNotFoundException.class);
    }

    private void givenPostcode(String postcode) {
        JurorCommonResponseRepositoryMod.AbstractResponse response =
            mock(JurorCommonResponseRepositoryMod.AbstractResponse.class);
        when(response.getPostcode()).thenReturn(postcode);
        when(responses.getCommonJurorResponse(JUROR)).thenReturn(response);
    }

    private static CourtCatchmentArea area(String prefix, String court) {
        CourtCatchmentArea area = mock(CourtCatchmentArea.class);
        when(area.getPostcode()).thenReturn(prefix);
        lenient().when(area.getLocCode()).thenReturn(court);
        return area;
    }
}
