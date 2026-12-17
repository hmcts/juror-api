package uk.gov.hmcts.juror.api.moj.controller.bureaudashboard;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.junit4.SpringRunner;
import uk.gov.hmcts.juror.api.AbstractIntegrationTest;
import uk.gov.hmcts.juror.api.moj.controller.response.PoolRequestActiveDataDto;
import uk.gov.hmcts.juror.api.moj.domain.PaginatedList;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.OK;

@RunWith(SpringRunner.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class BureauDashboardInfoControllerITest extends AbstractIntegrationTest {

    @Autowired
    private TestRestTemplate restTemplate;

    private HttpHeaders httpHeaders;

    @Before
    public void setUp() {
        httpHeaders = new HttpHeaders();
        httpHeaders.set(HttpHeaders.AUTHORIZATION, getBureauJwt());
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/ActivePools_sortByPoolType.sql"})
    @Sql(scripts = "/db/mod/truncate.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
    public void poolsUnderResponded_sortByPoolTypeAscending() {
        assertPoolsUnderRespondedSortRequestSuccessful("ASC");
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/ActivePools_sortByPoolType.sql"})
    @Sql(scripts = "/db/mod/truncate.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
    public void poolsUnderResponded_sortByPoolTypeDescending() {
        assertPoolsUnderRespondedSortRequestSuccessful("DESC");
    }

    private void assertPoolsUnderRespondedSortRequestSuccessful(String sortOrder) {
        String requestUrl = "/api/v1/moj/bureau-dashboard/pools-under-responded"
            + "?tab=bureau"
            + "&pageNumber=1"
            + "&pageLimit=25"
            + "&sortBy=POOL_TYPE"
            + "&sortOrder=" + sortOrder;

        ResponseEntity<PaginatedList<PoolRequestActiveDataDto>> response =
            restTemplate.exchange(new RequestEntity<>(httpHeaders,
                HttpMethod.GET, URI.create(requestUrl)), new ParameterizedTypeReference<>() {});

        assertThat(response.getStatusCode()).isEqualTo(OK);
        PaginatedList<PoolRequestActiveDataDto> responseBody = response.getBody();
        assertThat(responseBody).isNotNull();
        assertThat(responseBody.getCurrentPage()).isEqualTo(1L);
        assertThat(responseBody.getTotalItems()).isEqualTo(4L);
        assertThat(responseBody.getData()).hasSize(4);
    }
}
