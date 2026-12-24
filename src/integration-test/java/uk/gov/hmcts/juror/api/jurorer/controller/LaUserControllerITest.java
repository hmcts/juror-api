package uk.gov.hmcts.juror.api.jurorer.controller;

import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.juror.api.AbstractIntegrationTest;
import uk.gov.hmcts.juror.api.config.jurorer.JurorErJwtPayload;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaUserDetailsDto;
import uk.gov.hmcts.juror.api.jurorer.domain.LaUserStatus;

import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.GET;

@ExtendWith(SpringExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("Controller: " + LaUserControllerITest.BASE_URL)
@Sql({"/db/jurorer/teardownUsers.sql", "/db/jurorer/createUsers.sql"})
@RequiredArgsConstructor(onConstructor_ = @Autowired)
class LaUserControllerITest extends AbstractIntegrationTest {
    static final String BASE_URL = "/api/v1/juror-er/users";

    @Autowired
    private TestRestTemplate restTemplate;
    private HttpHeaders httpHeaders;

    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    @BeforeEach
    void setUp() throws Exception {
        initHeadersLaUsers("001");
    }


    @Nested
    @DisplayName("GET Juror ER local authority users")
    class GetLaUsers  {
        private static final String URL = BASE_URL + "/001";

        @DisplayName("Positive")
        @Nested
        class Positive {

            @Test
            void laUsersHappyPath() {

                ResponseEntity<LaUserDetailsDto> response =
                    restTemplate.exchange(new RequestEntity<>(httpHeaders, GET, URI.create(URL)),
                                                                            LaUserDetailsDto.class);
                assertThat(response.getStatusCode()).as("Expect the status to be OK").isEqualTo(HttpStatus.OK);

                LaUserDetailsDto laUserDetailsDto = response.getBody();
                assertThat(laUserDetailsDto).isNotNull();
                assertThat(laUserDetailsDto.getLaUserDetails()).hasSize(2);

                List<LaUserDetailsDto.LaUserDetails> laUsers = laUserDetailsDto.getLaUserDetails();
                assertThat(laUsers).extracting(LaUserDetailsDto.LaUserDetails::getStatus)
                    .containsOnly(LaUserStatus.UNKNOWN);
                assertThat(laUsers).extracting("username")
                    .containsExactlyInAnyOrder("test_user1@localauthority1.council.uk",
                                                        "test_user2@localauthority1.council.uk");

            }
        }

        @DisplayName("Negative")
        @Nested
        class Negative {

            @Test
            void laUsersInvalidLaAndTooLong() {
                ResponseEntity<LaUserDetailsDto> response =
                        restTemplate.exchange(new RequestEntity<>(httpHeaders, GET,
                                        URI.create(BASE_URL + "/13323456789")),
                                LaUserDetailsDto.class);
                assertThat(response.getStatusCode()).as("Expect the status to be bad request")
                        .isEqualTo(HttpStatus.BAD_REQUEST);
            }

            @Test
            void laUsersInvalidLaAndWrongType() {
                ResponseEntity<LaUserDetailsDto> response =
                        restTemplate.exchange(new RequestEntity<>(httpHeaders, GET, URI.create(BASE_URL + "/bad")),
                                LaUserDetailsDto.class);
                assertThat(response.getStatusCode()).as("Expect the status to be bad request")
                        .isEqualTo(HttpStatus.BAD_REQUEST);
            }

            @Test
            void noLaUsersFoundAsNoneExist() {
                initHeadersLaUsers("007");
                ResponseEntity<LaUserDetailsDto> response =
                        restTemplate.exchange(new RequestEntity<>(httpHeaders, GET, URI.create(BASE_URL + "/007")),
                                LaUserDetailsDto.class);
                assertThat(response.getStatusCode()).as("Expect the status to be ok")
                        .isEqualTo(HttpStatus.OK);
                LaUserDetailsDto laUserDetailsDto = response.getBody();
                assertThat(laUserDetailsDto).isNotNull();
                assertThat(laUserDetailsDto.getLaUserDetails()).isEmpty();
            }

            @Test
            void laUsersNotActive() {
                initHeadersLaUsers("004");
                ResponseEntity<LaUserDetailsDto> response =
                        restTemplate.exchange(new RequestEntity<>(httpHeaders, GET, URI.create(BASE_URL + "/004")),
                                LaUserDetailsDto.class);
                assertThat(response.getStatusCode()).as("Expect the status to be forbidden")
                        .isEqualTo(HttpStatus.FORBIDDEN);
            }

        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "DELETE"})
    void laPortalDoesNotExposeUserMutations(String method) {
        httpHeaders.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<Void> response = restTemplate.exchange(
            new RequestEntity<>(Map.of("email", "test_user2@localauthority1.council.uk"),
                httpHeaders, HttpMethod.valueOf(method), URI.create(BASE_URL)),
            Void.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    private void initHeadersLaUsers(String laCode) {

        JurorErJwtPayload payload = JurorErJwtPayload.builder()
            .username("test_user1@localauthority1.council.uk")
            .laCode(laCode)
            .laName("Local Authority X")
            .roles(Collections.singletonList("LA_USER"))
            .build();

        httpHeaders = new HttpHeaders();
        httpHeaders.set(HttpHeaders.AUTHORIZATION, mintJurorErJwt(payload));
        httpHeaders.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));

    }
}
