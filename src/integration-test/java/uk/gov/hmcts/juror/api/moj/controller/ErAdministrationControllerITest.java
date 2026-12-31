package uk.gov.hmcts.juror.api.moj.controller;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatcher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.juror.api.AbstractIntegrationTest;
import uk.gov.hmcts.juror.api.jurorer.client.EntraInvitationClient;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaEmailDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaJwtDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaUserCreationDto;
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
import uk.gov.hmcts.juror.api.moj.exception.MojException;
import uk.gov.service.notify.NotificationClientApi;
import uk.gov.service.notify.NotificationClientException;
import uk.gov.service.notify.SendEmailResponse;

import java.net.URI;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Integration tests for the ER Administration controller.
 */

@SuppressWarnings({"PMD.ExcessiveImports", "PMD.CouplingBetweenObjects"})
@ExtendWith(SpringExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "notify.disabled=false")
@RequiredArgsConstructor(onConstructor_ = @Autowired)
class ErAdministrationControllerITest extends AbstractIntegrationTest {

    private static final String INVITED_OBJECT_ID = "77777777-7777-7777-7777-777777777777";
    private static final String INVITE_URL = "https://login.microsoftonline.com/redeem?token=synthetic";
    private static final String LOCAL_AUTHORITY_URL = "/api/v1/moj/er-administration/local-authorities/";

    static final String EXPECT_THE_STATUS_TO_BE_FORBIDDEN = "Expect the status to be forbidden.";
    @Autowired
    private TestRestTemplate restTemplate;

    @MockitoBean
    private EntraInvitationClient entraInvitationClient;

    @MockitoBean
    private NotificationClientApi notifyClient;

    private HttpHeaders httpHeaders;

    private final LocalAuthorityRepository localAuthorityRepository;
    private final DeadlineRepository deadlineRepository;
    private final LaUserRepository laUserRepository;

    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    @BeforeEach
    void setUp() throws Exception {
        initHeadersBureau();
        jdbcTemplate.update("""
            INSERT INTO juror_er.allowed_email_domain (domain) VALUES ('council.uk')
            ON CONFLICT (domain) DO NOTHING
            """);
    }

    @AfterEach
    void removeTestEmailDomain() {
        jdbcTemplate.update("DELETE FROM juror_er.allowed_email_domain WHERE domain = 'council.uk'");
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
            jdbcTemplate.update("DELETE FROM juror_er.user_invitation WHERE email = ?", PENDING_EMAIL);
            jdbcTemplate.update("DELETE FROM juror_er.file_uploads WHERE la_username = ? AND la_code = '002'",
                EMAIL);
            jdbcTemplate.update("DELETE FROM juror_er.user_audit WHERE username IN (?, ?) AND la_code = '002'",
                EMAIL, PENDING_EMAIL);
            jdbcTemplate.update("DELETE FROM juror_er.\"user\" WHERE username IN (?, ?) AND la_code = '002'",
                EMAIL, PENDING_EMAIL);
            jdbcTemplate.update("""
                UPDATE juror_er."user" SET object_id = NULL, status = 'UNKNOWN' WHERE username = ?
                """, PENDING_EMAIL);
        }

        @Test
        void addsExistingEntraIdentityAndAllowsFileUploadsInTargetAuthority() {
            assertThat(addUser("002", "TEST_USER1@localauthority1.council.uk")).isEqualTo(HttpStatus.CREATED);
            assertThat(addUser("002", EMAIL)).isEqualTo(HttpStatus.CONFLICT);
            verifyNoInteractions(entraInvitationClient, notifyClient);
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
        void provisionsAnExistingUserWithoutAnEntraIdentity() {
            stubInvitation(PENDING_EMAIL);
            assertThat(addUser("002", PENDING_EMAIL)).isEqualTo(HttpStatus.CREATED);
            assertThat(addUser("002", PENDING_EMAIL)).isEqualTo(HttpStatus.CONFLICT);
            assertThat(jdbcTemplate.queryForList("""
                SELECT la_code FROM juror_er."user" WHERE username = ? AND object_id = ?
                """, String.class, PENDING_EMAIL, INVITED_OBJECT_ID)).containsExactlyInAnyOrder("001", "002");
            verify(entraInvitationClient).invite(PENDING_EMAIL);
        }

        private HttpStatusCode addUser(String laCode, String email) {
            return sendUserRequest(HttpMethod.POST, laCode, email);
        }
    }

    @Nested
    @DisplayName("Create a new LA user as a bureau user")
    @Sql({"/db/mod/truncate.sql", "/db/jurorer/teardownUsers.sql", "/db/jurorer/createUsers.sql"})
    class CreateLaUser {
        private static final String NEW_USER = "test_new_user@example.gov.uk";

        @AfterEach
        void removeCreatedUserAndAudit() {
            jdbcTemplate.update("DELETE FROM juror_er.user_invitation WHERE email = ?", NEW_USER);
            jdbcTemplate.update("DELETE FROM juror_er.user_audit WHERE username = ?", NEW_USER);
            jdbcTemplate.update("DELETE FROM juror_er.\"user\" WHERE username = ?", NEW_USER);
        }

        @Test
        void createsUserAndAuditsOnceWhenRetriedWithDifferentCase() {
            stubInvitation(NEW_USER);
            ResponseEntity<JsonNode> result = restTemplate.exchange(
                new RequestEntity<>(Map.of("email", "TEST_NEW_USER@EXAMPLE.GOV.UK"), httpHeaders, HttpMethod.POST,
                    URI.create(LOCAL_AUTHORITY_URL + "001/users")), JsonNode.class);

            assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(result.getHeaders().getCacheControl()).isEqualTo("no-store");
            assertThat(result.getBody()).isNotNull();
            assertThat(result.getBody().findValues("status")).extracting(JsonNode::asInt)
                .containsExactly(HttpStatus.CREATED.value());
            JsonNode user = result.getBody().get(0).path("user");
            assertThat(user.path("objectId").asText()).isEqualTo(INVITED_OBJECT_ID);
            assertThat(user.path("inviteRedeemUrl").asText()).isEqualTo(INVITE_URL);
            assertThat(user.path("inviteEmailSent").booleanValue()).isFalse();
            verifyNoInteractions(notifyClient);
            assertThat(createUser(NEW_USER)).isEqualTo(HttpStatus.CONFLICT);
            verify(entraInvitationClient).invite(NEW_USER);

            assertThat(jdbcTemplate.queryForList("""
                SELECT la_code, active, object_id FROM juror_er."user" WHERE username = ?
                """, NEW_USER)).containsExactly(
                Map.of("la_code", "001", "active", true, "object_id", INVITED_OBJECT_ID));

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

        @Nested
        class BatchCreation {

            @ParameterizedTest
            @ValueSource(strings = {MediaType.APPLICATION_JSON_VALUE, "application/vnd.api+json"})
            void createsValidUsersAndReportsFailuresInInputOrder(String contentType) {
                httpHeaders.setContentType(MediaType.parseMediaType(contentType));
                String unlistedEmail = "test_user@example.invalid";
                String existingEmail = "test_user1@localauthority1.council.uk";
                String repeatedEmail = "TEST_NEW_USER@EXAMPLE.GOV.UK";
                stubInvitation(NEW_USER);

                ResponseEntity<JsonNode> response = sendBatchUserRequest(HttpMethod.POST,
                    List.of(unlistedEmail, existingEmail, NEW_USER, repeatedEmail));

                assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
                assertThat(response.getBody()).isNotNull();
                assertThat(response.getBody().findValues("email")).extracting(JsonNode::asText)
                    .containsExactly(unlistedEmail, existingEmail, NEW_USER, repeatedEmail);
                assertThat(response.getBody().findValues("status")).extracting(JsonNode::asInt)
                    .containsExactly(403, 409, 201, 409);
                assertThat(response.getBody().get(2).path("user").path("objectId").asText())
                    .isEqualTo(INVITED_OBJECT_ID);
                assertThat(response.getBody().get(2).path("user").path("inviteRedeemUrl").asText())
                    .isEqualTo(INVITE_URL);
                verify(entraInvitationClient).invite(NEW_USER);
            }

            @Test
            void rejectsInvalidEmailSyntaxBeforeProcessingTheBatch() {
                assertThat(sendBatchUserRequest(HttpMethod.POST, List.of(NEW_USER, "invalid-email")).getStatusCode())
                    .isEqualTo(HttpStatus.BAD_REQUEST);
                verifyNoInteractions(entraInvitationClient, notifyClient);
            }

            @Test
            void rejectsAnEmptyBatch() {
                assertThat(sendBatchUserRequest(HttpMethod.POST, List.of()).getStatusCode())
                    .isEqualTo(HttpStatus.BAD_REQUEST);
                verifyNoInteractions(entraInvitationClient, notifyClient);
            }
        }

        @Nested
        class DomainRestriction {

            @ParameterizedTest
            @ValueSource(strings = {
                "test_user@example.invalid", "test_user@notgov.uk", "test_user@gov.uk.example.invalid"
            })
            void rejectsUnlistedAndLookalikeDomains(String email) {
                assertThat(createUser(email)).isEqualTo(HttpStatus.FORBIDDEN);
                verifyNoInteractions(entraInvitationClient, notifyClient);
                assertThat(jdbcTemplate.queryForList("""
                    SELECT 1 FROM juror_er."user" WHERE username = ?
                    """, email)).isEmpty();
            }
        }

        @Nested
        class DeadlineRestriction {

            private Optional<Deadline> originalDeadline;

            @BeforeEach
            void rememberCurrentDeadline() {
                originalDeadline = deadlineRepository.getCurrentDeadline();
            }

            @AfterEach
            void restoreDeadline() {
                if (originalDeadline.isPresent()) {
                    setDeadline(originalDeadline.get().getDeadlineDate());
                } else {
                    jdbcTemplate.update("DELETE FROM juror_er.deadline WHERE id = 1");
                }
            }

            @Test
            void allowsCreationOnTheDeadlineDate() {
                setDeadline(LocalDate.now());
                stubInvitation(NEW_USER);

                assertThat(createUser(NEW_USER)).isEqualTo(HttpStatus.CREATED);
                verify(entraInvitationClient).invite(NEW_USER);
            }

            @Test
            void rejectsCreationAfterTheDeadlineBeforeProvisioning() {
                setDeadline(LocalDate.now().minusDays(1));

                assertThat(createUser(NEW_USER)).isEqualTo(HttpStatus.FORBIDDEN);
                verifyNoInteractions(entraInvitationClient, notifyClient);
                assertThat(jdbcTemplate.queryForList("""
                    SELECT 1 FROM juror_er."user" WHERE username = ?
                    """, NEW_USER)).isEmpty();
            }

            private void setDeadline(LocalDate deadline) {
                jdbcTemplate.update("""
                    INSERT INTO juror_er.deadline (id, deadline_date) VALUES (1, ?)
                    ON CONFLICT (id) DO UPDATE SET deadline_date = EXCLUDED.deadline_date
                    """, deadline);
            }
        }

        @Nested
        class InvitationDelivery {

            private static final String TEMPLATE_ID = "11111111-1111-4111-8111-111111111111";
            private static final String REFERENCE = "ER_INVITE_" + INVITED_OBJECT_ID;
            private static final ArgumentMatcher<Map<String, String>> PERSONALISATION = payload -> {
                String greeting = payload.get("GREETINGS");
                return INVITE_URL.equals(payload.get("INVITEURL"))
                    && ("Morning".equals(greeting) || "Afternoon".equals(greeting));
            };

            @BeforeEach
            void configureInviteTemplate() {
                jdbcTemplate.update("""
                    INSERT INTO juror_mod.app_setting (setting, value) VALUES ('NOTIFY_ER_INVITE', ?)
                    ON CONFLICT (setting) DO UPDATE SET value = EXCLUDED.value
                    """, TEMPLATE_ID);
                stubInvitation(NEW_USER);
            }

            @AfterEach
            void restoreInviteTemplate() {
                jdbcTemplate.update("DELETE FROM juror_mod.app_setting WHERE setting = 'NOTIFY_ER_INVITE'");
            }

            @Test
            void sendsTheInviteViaNotifyOnlyOnceEvenIfTheRequestIsRepeated() throws NotificationClientException {
                when(notifyClient.sendEmail(eq(TEMPLATE_ID), eq(NEW_USER), argThat(PERSONALISATION), eq(REFERENCE)))
                    .thenReturn(mock(SendEmailResponse.class));

                ResponseEntity<JsonNode> response = createUserWithResponse();

                assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                assertThat(response.getBody()).isNotNull();
                assertThat(response.getBody().get(0).path("user").path("inviteEmailSent").booleanValue()).isTrue();
                assertThat(createUser(NEW_USER)).isEqualTo(HttpStatus.CONFLICT);
                verify(notifyClient).sendEmail(eq(TEMPLATE_ID), eq(NEW_USER), argThat(PERSONALISATION), eq(REFERENCE));
            }

            @Test
            void returnsTheLinkAndKeepsTheMembershipWhenNotifyRejectsTheSend() throws NotificationClientException {
                when(notifyClient.sendEmail(eq(TEMPLATE_ID), eq(NEW_USER), argThat(PERSONALISATION), eq(REFERENCE)))
                    .thenThrow(new NotificationClientException("Notify rejected the email"));

                ResponseEntity<JsonNode> response = createUserWithResponse();

                assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
                assertThat(response.getBody()).isNotNull();
                assertThat(response.getBody().get(0).path("user").path("inviteEmailSent").booleanValue()).isFalse();
                assertThat(response.getBody().get(0).path("user").path("inviteRedeemUrl").asText())
                    .isEqualTo(INVITE_URL);
                assertThat(jdbcTemplate.queryForObject("""
                    SELECT status FROM juror_er."user" WHERE username = ? AND la_code = '001'
                    """, String.class, NEW_USER)).isEqualTo("PENDING_ACCEPTANCE");
                verify(notifyClient).sendEmail(eq(TEMPLATE_ID), eq(NEW_USER), argThat(PERSONALISATION), eq(REFERENCE));
            }

            @Test
            void resendsTheSavedLinkWithoutCreatingAnotherEntraInvitation() throws NotificationClientException {
                when(notifyClient.sendEmail(eq(TEMPLATE_ID), eq(NEW_USER), argThat(PERSONALISATION), eq(REFERENCE)))
                    .thenReturn(mock(SendEmailResponse.class));

                assertThat(createUser(NEW_USER)).isEqualTo(HttpStatus.CREATED);
                assertThat(resendInvitation(NEW_USER)).isEqualTo(HttpStatus.NO_CONTENT);

                verify(entraInvitationClient).invite(NEW_USER);
                verify(notifyClient, times(2))
                    .sendEmail(eq(TEMPLATE_ID), eq(NEW_USER), argThat(PERSONALISATION), eq(REFERENCE));
            }

            @Test
            void reportsNotifyFailureAndAllowsAnotherResend() throws NotificationClientException {
                assertThat(createUser(NEW_USER)).isEqualTo(HttpStatus.CREATED);
                doThrow(new NotificationClientException("Notify rejected the email")).when(notifyClient)
                    .sendEmail(eq(TEMPLATE_ID), eq(NEW_USER), argThat(PERSONALISATION), eq(REFERENCE));

                assertThat(resendInvitation(NEW_USER)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);

                doReturn(mock(SendEmailResponse.class)).when(notifyClient)
                    .sendEmail(eq(TEMPLATE_ID), eq(NEW_USER), argThat(PERSONALISATION), eq(REFERENCE));
                assertThat(resendInvitation(NEW_USER)).isEqualTo(HttpStatus.NO_CONTENT);
                verify(entraInvitationClient).invite(NEW_USER);
            }

            private ResponseEntity<JsonNode> createUserWithResponse() {
                return restTemplate.exchange(
                    new RequestEntity<>(Map.of("email", NEW_USER), httpHeaders, HttpMethod.POST,
                        URI.create(LOCAL_AUTHORITY_URL + "001/users")), JsonNode.class);
            }
        }

        @Nested
        class InvitationAcceptance {

            @Test
            void acceptsTheInvitationAcrossMembershipsOnFirstSuccessfulLogin() {
                stubInvitation(NEW_USER);
                assertThat(createUser(NEW_USER)).isEqualTo(HttpStatus.CREATED);
                assertThat(sendUserRequest(HttpMethod.POST, "002", NEW_USER)).isEqualTo(HttpStatus.CREATED);

                assertThat(loginToAuthority("003")).isEqualTo(HttpStatus.NOT_FOUND);
                assertThat(membershipStatuses()).containsExactly(
                    Map.of("la_code", "001", "status", "PENDING_ACCEPTANCE", "signed_in", false),
                    Map.of("la_code", "002", "status", "PENDING_ACCEPTANCE", "signed_in", false));

                assertThat(loginToAuthority("002")).isEqualTo(HttpStatus.OK);
                assertThat(resendInvitation(NEW_USER)).isEqualTo(HttpStatus.CONFLICT);
                assertThat(jdbcTemplate.queryForList(
                    "SELECT 1 FROM juror_er.user_invitation WHERE object_id = ?", INVITED_OBJECT_ID)).isEmpty();
                assertThat(sendUserRequest(HttpMethod.POST, "003", NEW_USER)).isEqualTo(HttpStatus.CREATED);
                assertThat(membershipStatuses()).containsExactly(
                    Map.of("la_code", "001", "status", "ACCEPTED", "signed_in", false),
                    Map.of("la_code", "002", "status", "ACCEPTED", "signed_in", true),
                    Map.of("la_code", "003", "status", "ACCEPTED", "signed_in", false));
                verify(entraInvitationClient).invite(NEW_USER);
            }

            private HttpStatusCode loginToAuthority(String laCode) {
                HttpHeaders loginHeaders = new HttpHeaders();
                loginHeaders.set(HttpHeaders.AUTHORIZATION, createHmacJwt());
                return restTemplate.exchange(
                    new RequestEntity<>(new LaEmailDto(INVITED_OBJECT_ID), loginHeaders, HttpMethod.POST,
                        URI.create("/api/v1/auth/juror-er/jwt/" + laCode)), Void.class).getStatusCode();
            }

            private List<Map<String, Object>> membershipStatuses() {
                return jdbcTemplate.queryForList("""
                    SELECT la_code, status, last_logged_in IS NOT NULL AS signed_in
                    FROM juror_er."user" WHERE username = ? ORDER BY la_code
                    """, NEW_USER);
            }
        }

        @Test
        void returnsServiceUnavailableWithoutCreatingUserOrAuditWhenEntraFails() {
            when(entraInvitationClient.invite(NEW_USER))
                .thenThrow(new MojException.RemoteGatewayException("Unable to create Entra invitation", null));

            assertThat(createUser(NEW_USER)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(jdbcTemplate.queryForList("SELECT 1 FROM juror_er.\"user\" WHERE username = ?", NEW_USER))
                .isEmpty();
            assertThat(jdbcTemplate.queryForList("SELECT 1 FROM juror_er.user_audit WHERE username = ?", NEW_USER))
                .isEmpty();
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

        private HttpStatusCode resendInvitation(String email) {
            return restTemplate.exchange(
                new RequestEntity<>(Map.of("email", email), httpHeaders, HttpMethod.POST,
                    URI.create(LOCAL_AUTHORITY_URL + "001/users/resend-invitation")), Void.class)
                .getStatusCode();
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
        private static final String SINGLE_MEMBERSHIP_USER = "test_user1@localauthority1.council.uk";
        private static final String SINGLE_MEMBERSHIP_OBJECT_ID = "11111111-1111-1111-1111-111111111111";
        private static final String UNLINKED_USER = "test_user2@localauthority1.council.uk";

        @AfterEach
        void removeDeletionAuditAndUpload() {
            jdbcTemplate.update("""
                DELETE FROM juror_er.user_audit WHERE username IN (?, ?, ?) AND la_code = '001'
                """, TARGET_USER, SINGLE_MEMBERSHIP_USER, UNLINKED_USER);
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
            verifyNoInteractions(entraInvitationClient);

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
        void deletesTheEntraAccountWhenItsLastMembershipIsRemoved() {
            assertThat(deleteUser(SINGLE_MEMBERSHIP_USER)).isEqualTo(HttpStatus.NO_CONTENT);
            verify(entraInvitationClient).deleteUser(SINGLE_MEMBERSHIP_OBJECT_ID);
            assertThat(deleteUser(SINGLE_MEMBERSHIP_USER)).isEqualTo(HttpStatus.NOT_FOUND);
        }

        @Test
        void keepsTheMembershipAndRollsBackAuditWhenEntraRejectsDeletion() {
            doThrow(new MojException.RemoteGatewayException("Unable to delete Entra user", null))
                .when(entraInvitationClient).deleteUser(SINGLE_MEMBERSHIP_OBJECT_ID);

            assertThat(deleteUser(SINGLE_MEMBERSHIP_USER)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(jdbcTemplate.queryForList("""
                SELECT la_code FROM juror_er."user" WHERE username = ?
                """, String.class, SINGLE_MEMBERSHIP_USER)).containsExactly("001");
            assertThat(jdbcTemplate.queryForList("""
                SELECT action FROM juror_er.user_audit WHERE username = ?
                """, String.class, SINGLE_MEMBERSHIP_USER)).isEmpty();
        }

        @Test
        void removesUnlinkedMembershipWithoutCallingEntra() {
            assertThat(deleteUser(UNLINKED_USER)).isEqualTo(HttpStatus.NO_CONTENT);
            verifyNoInteractions(entraInvitationClient);
        }

        @ParameterizedTest
        @ValueSource(strings = {MediaType.APPLICATION_JSON_VALUE, "application/vnd.api+json"})
        void continuesDeletingAfterAnEntraFailureAndMissingMembership(String contentType) {
            httpHeaders.setContentType(MediaType.parseMediaType(contentType));
            doThrow(new MojException.RemoteGatewayException("Unable to delete Entra user", null))
                .when(entraInvitationClient).deleteUser(SINGLE_MEMBERSHIP_OBJECT_ID);

            ResponseEntity<JsonNode> response = sendBatchUserRequest(HttpMethod.DELETE,
                List.of(SINGLE_MEMBERSHIP_USER, "test_absent@example.gov.uk", UNLINKED_USER));

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().findValues("status")).extracting(JsonNode::asInt)
                .containsExactly(503, 404, 204);
            assertThat(jdbcTemplate.queryForList("""
                SELECT username FROM juror_er."user" WHERE la_code = '001' AND username IN (?, ?)
                """, String.class, SINGLE_MEMBERSHIP_USER, UNLINKED_USER)).containsExactly(SINGLE_MEMBERSHIP_USER);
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

    private void stubInvitation(String email) {
        when(entraInvitationClient.invite(email))
            .thenReturn(new LaUserCreationDto(INVITED_OBJECT_ID, URI.create(INVITE_URL)));
    }

    private ResponseEntity<JsonNode> sendBatchUserRequest(HttpMethod method, List<String> emails) {
        return restTemplate.exchange(new RequestEntity<>(Map.of("emails", emails), httpHeaders, method,
            URI.create(LOCAL_AUTHORITY_URL + "001/users")), JsonNode.class);
    }

    private HttpStatusCode sendUserRequest(HttpMethod method, String laCode, String email) {
        ResponseEntity<JsonNode> response =
            restTemplate.exchange(new RequestEntity<>(Map.of("email", email), httpHeaders, method,
                URI.create(LOCAL_AUTHORITY_URL + laCode + "/users")), JsonNode.class);
        if (!response.getStatusCode().is2xxSuccessful()) {
            return response.getStatusCode();
        }

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().isArray()).isTrue();
        assertThat(response.getBody().size()).isEqualTo(1);
        assertThat(response.getBody().get(0).path("email").asText()).isEqualTo(email);
        return HttpStatusCode.valueOf(response.getBody().get(0).path("status").asInt());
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
