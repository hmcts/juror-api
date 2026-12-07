package uk.gov.hmcts.juror.api.moj.controller;

import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.juror.api.AbstractIntegrationTest;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaEmailDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaJwtDto;
import uk.gov.hmcts.juror.api.jurorer.domain.Deadline;
import uk.gov.hmcts.juror.api.jurorer.domain.EmailRequestStatus;
import uk.gov.hmcts.juror.api.jurorer.domain.LaUser;
import uk.gov.hmcts.juror.api.jurorer.domain.LocalAuthority;
import uk.gov.hmcts.juror.api.jurorer.repository.DeadlineRepository;
import uk.gov.hmcts.juror.api.jurorer.repository.LaUserRepository;
import uk.gov.hmcts.juror.api.jurorer.repository.LocalAuthorityRepository;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.ActiveLaRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.DeactiveLaRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.MarkAsDeliveredRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.UpdateDeadlineRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.UpdateDeadlineResponseDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.UpdateEmailRequestSentDto;
import uk.gov.hmcts.juror.api.moj.domain.UserType;

import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for the ER Administration controller.
 */

@SuppressWarnings("PMD.ExcessiveImports")
@ExtendWith(SpringExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@RequiredArgsConstructor(onConstructor_ = @Autowired)
class ErAdministrationControllerITest extends AbstractIntegrationTest {

    private static final String LOCAL_AUTHORITY_URL = "/api/v1/moj/er-administration/local-authorities/";

    static final String EXPECT_THE_STATUS_TO_BE_FORBIDDEN = "Expect the status to be forbidden.";
    @Autowired
    private TestRestTemplate restTemplate;

    private HttpHeaders httpHeaders;

    private final LocalAuthorityRepository localAuthorityRepository;
    private final DeadlineRepository deadlineRepository;
    private final LaUserRepository laUserRepository;

    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    @BeforeEach
    void setUp() throws Exception {
        initHeadersBureau();
    }


    @Nested
    @DisplayName("GET /api/v1/moj/er-administration/deactivate-la")
    @Sql({"/db/mod/truncate.sql","/db/jurorer/ErDashboardData.sql"})
    class DeactivateLaTest {

        @Test
        void testDeactivateLocalAuthority() {

            DeactiveLaRequestDto requestDto = new DeactiveLaRequestDto();
            requestDto.setLaCode("002");
            requestDto.setReason("This is a test reason for deactivating LA2");

            ResponseEntity<Void> responseEntity =
                restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                                         URI.create("/api/v1/moj/er-administration/deactivate-la")), Void.class);

            assertThat(responseEntity.getStatusCode())
                .as("Expect the status to be OK.")
                .isEqualTo(HttpStatus.OK);

            // the initial data has LA2 as active, so we can check that it has been deactivated
            // and the reason has been set correctly

            executeInTransaction(() -> {
                Optional<LocalAuthority> localAuthority = localAuthorityRepository.findByLaCode("002");
                assertThat(localAuthority)
                    .as("Expect the local authority to be present.")
                    .isPresent();
                assertThat(localAuthority.get().getActive())
                    .as("Expect the local authority to be deactivated.")
                    .isFalse();
                assertThat(localAuthority.get().getInactiveReason())
                    .as("Expect the local authority to have the correct inactive reason.")
                    .isEqualTo("This is a test reason for deactivating LA2");
            });

        }

        @Test
        void testDeactivateLaForCourtUserShouldBeForbidden() {
            initHeadersCourt();
            DeactiveLaRequestDto requestDto = new DeactiveLaRequestDto();
            requestDto.setLaCode("LA2");
            requestDto.setReason("This is a test reason for deactivating LA2");

            ResponseEntity<Void> responseEntity =
                restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                                              URI.create("/api/v1/moj/er-administration/deactivate-la")), Void.class);

            assertThat(responseEntity.getStatusCode())
                .as(EXPECT_THE_STATUS_TO_BE_FORBIDDEN)
                .isEqualTo(HttpStatus.FORBIDDEN);

        }

    }


    @Nested
    @DisplayName("GET /api/v1/moj/er-administration/activate-la")
    @Sql({"/db/mod/truncate.sql","/db/jurorer/ErDashboardData.sql"})
    class ActivateLaTest {

        @Test
        void testActivateLocalAuthority() {

            ActiveLaRequestDto requestDto = new ActiveLaRequestDto("004");

            ResponseEntity<Void> responseEntity =
                restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                                                  URI.create("/api/v1/moj/er-administration/activate-la")),
                                      Void.class);

            assertThat(responseEntity.getStatusCode())
                .as("Expect the status to be OK.")
                .isEqualTo(HttpStatus.OK);

            // the initial data has LA4 as inactive, so we can check that it has been activated
            // and the reason has been cleared (set to null)

            executeInTransaction(() -> {
                Optional<LocalAuthority> localAuthorityOpt = localAuthorityRepository.findByLaCode("004");
                assertThat(localAuthorityOpt)
                    .as("Expect the local authority to be present.")
                    .isPresent();
                LocalAuthority localAuthority = localAuthorityOpt.get();
                assertThat(localAuthority.getActive())
                    .as("Expect the local authority to be activated.")
                    .isTrue();
                assertThat(localAuthority.getInactiveReason())
                    .as("Expect the local authority to have no inactive reason (null).")
                    .isNull();

                List<LaUser> laUsers = laUserRepository.findByLocalAuthority(localAuthority);

                // also check that the users associated with the LA have been activated
                laUsers.forEach(user -> assertThat(user.isActive())
                    .as("Expect the users associated with the LA to be activated.")
                    .isTrue());
            });
        }

        @Test
        void testActivateLaForCourtUserShouldBeForbidden() {
            initHeadersCourt();
            ActiveLaRequestDto requestDto = new ActiveLaRequestDto("004");

            ResponseEntity<Void> responseEntity =
                restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                                                          URI.create("/api/v1/moj/er-administration/activate-la")),
                                      Void.class);

            assertThat(responseEntity.getStatusCode())
                .as(EXPECT_THE_STATUS_TO_BE_FORBIDDEN)
                .isEqualTo(HttpStatus.FORBIDDEN);

        }

    }

    @Nested
    @DisplayName("PUT /api/v1/moj/er-administration/deadline")
    @Sql({"/db/mod/truncate.sql","/db/jurorer/ErDashboardData.sql"})
    class ChangeDeadlineTest {

        @Test
        void testChangeDeadlineHappy() {

            UpdateDeadlineRequestDto requestDto = new UpdateDeadlineRequestDto();
            requestDto.setDeadlineDate(LocalDate.now().plusDays(30));

            ResponseEntity<UpdateDeadlineResponseDto> responseEntity =
                restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                                              URI.create("/api/v1/moj/er-administration/deadline")),
                                      UpdateDeadlineResponseDto.class);

            assertThat(responseEntity.getStatusCode())
                .as("Expect the status to be OK.")
                .isEqualTo(HttpStatus.OK);

            UpdateDeadlineResponseDto responseBody = responseEntity.getBody();
            assertThat(responseBody)
                .as("Expect the response body to be present.")
                .isNotNull();
            assertThat(responseBody.getDeadlineDate())
                .as("Expect the response body to have the correct deadline date.")
                .isEqualTo(LocalDate.now().plusDays(30));
            assertThat(responseBody.getDaysRemaining()).as("Expect the response body to have the correct days "
                                                               + "remaining.")
                .isEqualTo(30L);
            assertThat(responseBody.getLastUpdated())
                .as("Expect the response body to have the last updated date and time set to now.")
                .isBetween(LocalDateTime.now().minusSeconds(5), LocalDateTime.now().plusSeconds(5));
            assertThat(responseBody.getUpdatedBy())
                .as("Expect the response body to have the updated by field set to the current user.")
                .isEqualTo("BUREAU_USER");

            executeInTransaction(() -> {
                Optional<Deadline> deadline = deadlineRepository.getCurrentDeadline();
                assertThat(deadline)
                    .as("Expect the deadline to be present.")
                    .isPresent();
                assertThat(deadline.get().getDeadlineDate())
                    .as("Expect the deadline date to be updated.")
                    .isEqualTo(LocalDate.now().plusDays(30));

                // also check the audit fields have been updated correctly
                assertThat(deadline.get().getLastUpdated())
                    .as("Expect the last updated date to be set to now.")
                    .isBetween(LocalDateTime.now().minusSeconds(5), LocalDateTime.now().plusSeconds(5));
                assertThat(deadline.get().getUpdatedBy())
                    .as("Expect the updated by field to be set to the current user.")
                    .isEqualTo("BUREAU_USER");

            });

        }

        @Test
        void testChangeDeadlineForCourtUserShouldBeForbidden() {
            initHeadersCourt();

            UpdateDeadlineRequestDto requestDto = new UpdateDeadlineRequestDto();
            requestDto.setDeadlineDate(LocalDate.now().plusDays(30));

            ResponseEntity<UpdateDeadlineResponseDto> responseEntity =
                restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                                                          URI.create("/api/v1/moj/er-administration/deadline")),
                                      UpdateDeadlineResponseDto.class);

            assertThat(responseEntity.getStatusCode())
                .as(EXPECT_THE_STATUS_TO_BE_FORBIDDEN)
                .isEqualTo(HttpStatus.FORBIDDEN);

        }

    }

    @Nested
    @DisplayName("PUT /api/v1/moj/er-administration/mark-delivered")
    @Sql({"/db/mod/truncate.sql","/db/jurorer/ErDashboardData.sql"})
    class MarkAsDeliveredTest {

        @Test
        void testMarkAsDeliveredHappy() {

            // the initial data has LA1 and LA2 with the email request sent flag is null
            MarkAsDeliveredRequestDto requestDto = new MarkAsDeliveredRequestDto();
            requestDto.setLaCodes(List.of("001", "002"));

            ResponseEntity<Void> responseEntity =
                restTemplate.exchange(
                    new RequestEntity<>(
                        requestDto, httpHeaders, HttpMethod.PUT,
                        URI.create("/api/v1/moj/er-administration/mark-delivered")
                    ),
                    Void.class
                );

            assertThat(responseEntity.getStatusCode())
                .as("Expect the status to be OK.")
                .isEqualTo(HttpStatus.OK);

            executeInTransaction(() -> {
                Optional<LocalAuthority> localAuthorityOpt = localAuthorityRepository.findByLaCode("001");
                assertThat(localAuthorityOpt).isPresent();
                LocalAuthority localAuthority1 = localAuthorityOpt.get();
                assertThat(localAuthority1.getEmailRequestStatus())
                    .as("Expect LA 001 to have the email request sent flag set to SENT.")
                    .isEqualTo(EmailRequestStatus.SENT);

                localAuthorityOpt = localAuthorityRepository.findByLaCode("002");
                assertThat(localAuthorityOpt).isPresent();
                LocalAuthority localAuthority2 = localAuthorityOpt.get();
                assertThat(localAuthority2.getEmailRequestStatus())
                    .as("Expect LA 002 to have the email request sent flag set to SENT.")
                    .isEqualTo(EmailRequestStatus.SENT);
            });
        }

        @Test
        void testMarkAsDeliveredForCourtUserShouldBeForbidden() {
            initHeadersCourt();

            UpdateDeadlineRequestDto requestDto = new UpdateDeadlineRequestDto();
            requestDto.setDeadlineDate(LocalDate.now().plusDays(30));

            ResponseEntity<UpdateDeadlineResponseDto> responseEntity =
                restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                                                          URI.create("/api/v1/moj/er-administration/mark-delivered")),
                                      UpdateDeadlineResponseDto.class);

            assertThat(responseEntity.getStatusCode())
                .as(EXPECT_THE_STATUS_TO_BE_FORBIDDEN)
                .isEqualTo(HttpStatus.FORBIDDEN);

        }

    }

    @Nested
    @DisplayName("PUT /api/v1/moj/er-administration/email-sent")
    @Sql({"/db/mod/truncate.sql","/db/jurorer/ErDashboardData.sql"})
    class UpdateEmailRequestSentTest {

        @Test
        void testEmailRequestSentHappy() {

            // the initial data has LA1 and LA2 with the email request sent flag is null
            UpdateEmailRequestSentDto requestDto = new UpdateEmailRequestSentDto();
            requestDto.setLaCode("001");
            requestDto.setEmailRequestStatus(EmailRequestStatus.UNDELIVERED);

            ResponseEntity<Void> responseEntity =
                restTemplate.exchange(
                    new RequestEntity<>(
                        requestDto, httpHeaders, HttpMethod.PUT,
                        URI.create("/api/v1/moj/er-administration/email-sent")
                    ),
                    Void.class
                );

            assertThat(responseEntity.getStatusCode())
                .as("Expect the status to be OK.")
                .isEqualTo(HttpStatus.OK);

            executeInTransaction(() -> {
                Optional<LocalAuthority> localAuthorityOpt = localAuthorityRepository.findByLaCode("001");
                assertThat(localAuthorityOpt).isPresent();
                LocalAuthority localAuthority1 = localAuthorityOpt.get();
                assertThat(localAuthority1.getEmailRequestStatus())
                    .as("Expect LA 001 to have the email request sent flag set to UNDELIVERED.")
                    .isEqualTo(EmailRequestStatus.UNDELIVERED);

            });
        }

        @Test
        void testUpdateEmailSentForCourtUserShouldBeForbidden() {
            initHeadersCourt();
            UpdateEmailRequestSentDto requestDto = new UpdateEmailRequestSentDto();
            requestDto.setLaCode("001");
            requestDto.setEmailRequestStatus(EmailRequestStatus.UNDELIVERED);

            ResponseEntity<UpdateDeadlineResponseDto> responseEntity =
                restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                                                          URI.create("/api/v1/moj/er-administration/email-sent")),
                                      UpdateDeadlineResponseDto.class);

            assertThat(responseEntity.getStatusCode())
                .as(EXPECT_THE_STATUS_TO_BE_FORBIDDEN)
                .isEqualTo(HttpStatus.FORBIDDEN);

        }

    }

    @Nested
    @DisplayName("POST /api/v1/moj/er-administration/local-authorities/{laCode}/users")
    @Sql({"/db/mod/truncate.sql", "/db/jurorer/teardownUsers.sql", "/db/jurorer/createUsers.sql"})
    class AddLaUserTest {
        private static final String EMAIL = "test_user1@localauthority1.council.uk";
        private static final String PENDING_EMAIL = "test_user2@localauthority1.council.uk";
        private static final String OBJECT_ID = "11111111-1111-1111-1111-111111111111";

        @AfterEach
        void removeMembershipAuditAndUpload() {
            jdbcTemplate.update("DELETE FROM juror_er.file_uploads WHERE la_username = ? AND la_code = '002'",
                EMAIL);
            jdbcTemplate.update("DELETE FROM juror_er.user_audit WHERE username IN (?, ?) AND la_code = '002'",
                EMAIL, PENDING_EMAIL);
            jdbcTemplate.update("DELETE FROM juror_er.\"user\" WHERE username IN (?, ?) AND la_code = '002'",
                EMAIL, PENDING_EMAIL);
        }

        @Test
        void addsExistingEntraIdentityAndAllowsFileUploadsInTargetAuthority() {
            assertThat(addUser("002", "TEST_USER1@localauthority1.council.uk")).isEqualTo(HttpStatus.CREATED);
            assertThat(addUser("002", EMAIL)).isEqualTo(HttpStatus.CONFLICT);
            assertThat(jdbcTemplate.queryForList("""
                SELECT la_code, object_id FROM juror_er."user" WHERE username = ?
                """, EMAIL)).containsExactlyInAnyOrder(
                Map.of("la_code", "001", "object_id", OBJECT_ID),
                Map.of("la_code", "002", "object_id", OBJECT_ID)
            );
            assertThat(jdbcTemplate.queryForList("""
                SELECT la_code, action, changed_by FROM juror_er.user_audit WHERE username = ?
                """, EMAIL)).containsExactly(
                Map.of("la_code", "002", "action", "CREATED", "changed_by", "BUREAU_USER"));

            HttpHeaders loginHeaders = new HttpHeaders();
            loginHeaders.set(HttpHeaders.AUTHORIZATION, createHmacJwt());
            ResponseEntity<LaJwtDto> loginResponse = restTemplate.exchange(
                new RequestEntity<>(new LaEmailDto(OBJECT_ID), loginHeaders, HttpMethod.POST,
                    URI.create("/api/v1/auth/juror-er/jwt/002")), LaJwtDto.class);
            assertThat(loginResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(loginResponse.getBody()).isNotNull();

            HttpHeaders uploadHeaders = new HttpHeaders();
            uploadHeaders.set(HttpHeaders.AUTHORIZATION, loginResponse.getBody().getJwt());
            ResponseEntity<Void> uploadResponse = restTemplate.exchange(
                new RequestEntity<>(Map.of("filename", "test_upload.csv", "file_format", "CSV"),
                    uploadHeaders, HttpMethod.POST, URI.create("/api/v1/juror-er/upload/file")), Void.class);
            assertThat(uploadResponse.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            assertThat(jdbcTemplate.queryForList("""
                SELECT la_code FROM juror_er.file_uploads WHERE la_username = ? AND filename = 'test_upload.csv'
                """, String.class, EMAIL)).containsExactly("002");
        }

        @Test
        void associatesExistingUserWithoutAnEntraIdentity() {
            assertThat(addUser("002", PENDING_EMAIL)).isEqualTo(HttpStatus.CREATED);
            assertThat(addUser("002", PENDING_EMAIL)).isEqualTo(HttpStatus.CONFLICT);
            assertThat(jdbcTemplate.queryForList("""
                SELECT la_code FROM juror_er."user" WHERE username = ? AND object_id IS NULL
                """, String.class, PENDING_EMAIL)).containsExactlyInAnyOrder("001", "002");
        }

        private HttpStatusCode addUser(String laCode, String email) {
            return sendUserRequest(HttpMethod.POST, laCode, email);
        }
    }

    @Nested
    @DisplayName("Create a new LA user as a bureau user")
    @Sql({"/db/mod/truncate.sql", "/db/jurorer/teardownUsers.sql", "/db/jurorer/createUsers.sql"})
    class CreateLaUser {
        private static final String NEW_USER = "test_new_user@example.invalid";

        @AfterEach
        void removeCreatedUserAndAudit() {
            jdbcTemplate.update("DELETE FROM juror_er.user_audit WHERE username = ?", NEW_USER);
            jdbcTemplate.update("DELETE FROM juror_er.\"user\" WHERE username = ?", NEW_USER);
        }

        @Test
        void createsUserAndAuditsOnceWhenRetriedWithDifferentCase() {
            assertThat(createUser("TEST_NEW_USER@example.invalid")).isEqualTo(HttpStatus.CREATED);
            assertThat(createUser(NEW_USER)).isEqualTo(HttpStatus.CONFLICT);

            assertThat(jdbcTemplate.queryForList("""
                SELECT la_code, active FROM juror_er."user" WHERE username = ?
                """, NEW_USER)).containsExactly(Map.of("la_code", "001", "active", true));

            assertThat(jdbcTemplate.queryForList("""
                SELECT la_code, changed_by, action, changed_at IS NOT NULL AS timestamp_recorded
                FROM juror_er.user_audit WHERE username = ?
                """, NEW_USER)).containsExactly(Map.of(
                    "la_code", "001",
                    "changed_by", "BUREAU_USER",
                    "action", "CREATED",
                    "timestamp_recorded", true
                ));
        }

        @Test
        void rejectsExistingMembership() {
            assertThat(createUser("TEST_USER1@localauthority1.council.uk"))
                .isEqualTo(HttpStatus.CONFLICT);
        }

        @Test
        void rejectsInvalidEmail() {
            assertThat(createUser("invalid-email")).isEqualTo(HttpStatus.BAD_REQUEST);
        }

        @Test
        void rejectsCourtUser() {
            initHeadersCourt();
            assertThat(createUser(NEW_USER)).isEqualTo(HttpStatus.FORBIDDEN);
        }

        @Test
        void rejectsInactiveAuthority() {
            assertThat(sendUserRequest(HttpMethod.POST, "004", NEW_USER))
                .isEqualTo(HttpStatus.FORBIDDEN);
        }

        @Test
        void rejectsInvalidAuthorityCode() {
            assertThat(sendUserRequest(HttpMethod.POST, "bad", NEW_USER))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        }

        private HttpStatusCode createUser(String email) {
            return sendUserRequest(HttpMethod.POST, "001", email);
        }
    }

    @Nested
    @DisplayName("Delete an LA user membership as a bureau user")
    @Sql({"/db/mod/truncate.sql", "/db/jurorer/teardownUsers.sql", "/db/jurorer/createUsers.sql"})
    class DeleteLaUser {
        private static final String TARGET_USER = "test_user3@localauthority2.council.uk";

        @AfterEach
        void removeDeletionAuditAndUpload() {
            jdbcTemplate.update("DELETE FROM juror_er.user_audit WHERE username = ? AND la_code = '001'", TARGET_USER);
            jdbcTemplate.update("DELETE FROM juror_er.file_uploads WHERE la_username = ? AND la_code = '001'",
                TARGET_USER);
        }

        @Test
        void deletesOnlySelectedMembershipAndRetainsUploadAndAuditHistory() {
            assertThat(sendUserRequest(HttpMethod.POST, "001", TARGET_USER)).isEqualTo(HttpStatus.CREATED);
            jdbcTemplate.update("""
                INSERT INTO juror_er.file_uploads (la_code, la_username, filename, file_format, upload_date)
                VALUES ('001', ?, 'test_upload.csv', 'CSV', CURRENT_TIMESTAMP)
                """, TARGET_USER);

            assertThat(deleteUser("TEST_USER3@localauthority2.council.uk"))
                .isEqualTo(HttpStatus.NO_CONTENT);
            assertThat(deleteUser(TARGET_USER)).isEqualTo(HttpStatus.NOT_FOUND);

            assertThat(jdbcTemplate.queryForList("""
                SELECT la_code FROM juror_er."user" WHERE username = ?
                """, String.class, TARGET_USER)).containsExactlyInAnyOrder("002", "003");
            assertThat(jdbcTemplate.queryForList("""
                SELECT la_username FROM juror_er.file_uploads WHERE la_code = '001' AND la_username = ?
                """, String.class, TARGET_USER)).containsExactly(TARGET_USER);
            assertThat(jdbcTemplate.queryForList("""
                SELECT action, changed_by FROM juror_er.user_audit
                WHERE username = ? AND la_code = '001' ORDER BY audit_id
                """, TARGET_USER)).containsExactly(
                Map.of("action", "CREATED", "changed_by", "BUREAU_USER"),
                Map.of("action", "DELETED", "changed_by", "BUREAU_USER")
            );
        }

        @Test
        void rejectsInvalidEmail() {
            assertThat(deleteUser("invalid-email")).isEqualTo(HttpStatus.BAD_REQUEST);
        }

        @Test
        void rejectsCourtUser() {
            initHeadersCourt();
            assertThat(deleteUser(TARGET_USER)).isEqualTo(HttpStatus.FORBIDDEN);
        }

        private HttpStatusCode deleteUser(String email) {
            return sendUserRequest(HttpMethod.DELETE, "001", email);
        }
    }

    private HttpStatusCode sendUserRequest(HttpMethod method, String laCode, String email) {
        return restTemplate.exchange(new RequestEntity<>(Map.of("email", email), httpHeaders, method,
            URI.create(LOCAL_AUTHORITY_URL + laCode + "/users")), Void.class).getStatusCode();
    }

    private void initHeadersCourt() {
        httpHeaders =
            initialiseHeaders("COURT_USER", UserType.COURT,null,"435");
    }

    private void initHeadersBureau() {
        httpHeaders =
            initialiseHeaders("BUREAU_USER", UserType.BUREAU,null,"400");
    }
}
