package uk.gov.hmcts.juror.api.moj.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.jdbc.Sql;
import uk.gov.hmcts.juror.api.AbstractIntegrationTest;
import uk.gov.hmcts.juror.api.moj.controller.request.FilterableJurorDetailsRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.response.FilterableJurorDetailsResponseDto;
import uk.gov.hmcts.juror.api.moj.domain.UserType;

import java.net.URI;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Sql({"/db/mod/truncate.sql", "/db/JurorRecordControllerITest_getJurorDetailsFiltered_typical.sql"})
class JurorDetailsAccessControllerITest extends AbstractIntegrationTest {

    private static final URI DETAILS_URI = URI.create("/api/v1/moj/juror-record/details");

    @Autowired
    private TestRestTemplate restTemplate;

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {1L})
    void foreignCourtCannotReadCurrentOrHistoricalDetails(Long version) {
        ResponseEntity<String> response = restTemplate.exchange(new RequestEntity<>(List.of(request(version)),
            initialiseHeaders("COURT_USER", UserType.COURT, Collections.emptySet(), "416"),
            HttpMethod.POST, DETAILS_URI), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).doesNotContain("FNAME", "Bank NAME", "12345678");
    }

    @Test
    void inactiveOwnershipCannotReadDetails() {
        jdbcTemplate.update("UPDATE juror_mod.juror_pool SET is_active = false WHERE juror_number = '123456789'");
        ResponseEntity<String> response = restTemplate.exchange(new RequestEntity<>(List.of(request(null)),
            initialiseHeaders("COURT_USER", UserType.COURT, Collections.emptySet(), "415"),
            HttpMethod.POST, DETAILS_URI), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).doesNotContain("FNAME", "Bank NAME");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {1L})
    void bureauCanReadWithoutActivePools(Long version) {
        jdbcTemplate.update("UPDATE juror_mod.juror_pool SET is_active = false WHERE juror_number = '123456789'");
        ResponseEntity<FilterableJurorDetailsResponseDto[]> response = restTemplate.exchange(
            new RequestEntity<>(List.of(request(version)),
                initialiseHeaders("BUREAU_USER", UserType.BUREAU, Collections.emptySet(), "400"),
                HttpMethod.POST, DETAILS_URI), FilterableJurorDetailsResponseDto[].class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(1);
        assertThat(response.getBody()[0].getNameDetails().getFirstName())
            .isEqualTo(version == null ? "FNAME" : "FNAME1");
        assertThat(response.getBody()[0].getPaymentDetails()).isNotNull();
    }

    @Test
    void mixedBatchDoesNotReturnOwnedJurorWhenAnotherIsForbidden() {
        jdbcTemplate.update("UPDATE juror_mod.juror_pool SET owner = '416' WHERE juror_number = '223456789'");
        FilterableJurorDetailsRequestDto foreignRequest = request(null);
        foreignRequest.setJurorNumber("223456789");
        ResponseEntity<String> response = restTemplate.exchange(new RequestEntity<>(
            List.of(request(null), foreignRequest),
            initialiseHeaders("COURT_USER", UserType.COURT, Collections.emptySet(), "415"),
            HttpMethod.POST, DETAILS_URI), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).doesNotContain("FNAME", "Bank NAME", "12345678");
    }

    private FilterableJurorDetailsRequestDto request(Long version) {
        return FilterableJurorDetailsRequestDto.builder()
            .jurorNumber("123456789")
            .jurorVersion(version)
            .include(List.of(FilterableJurorDetailsRequestDto.IncludeType.NAME_DETAILS,
                FilterableJurorDetailsRequestDto.IncludeType.ADDRESS_DETAILS,
                FilterableJurorDetailsRequestDto.IncludeType.PAYMENT_DETAILS,
                FilterableJurorDetailsRequestDto.IncludeType.MILEAGE))
            .build();
    }
}
