package uk.gov.hmcts.juror.api.moj.controller;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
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
import org.springframework.test.context.junit4.SpringRunner;
import uk.gov.hmcts.juror.api.AbstractIntegrationTest;
import uk.gov.hmcts.juror.api.juror.domain.ProcessingStatus;
import uk.gov.hmcts.juror.api.moj.controller.request.DeferralRequestDto;
import uk.gov.hmcts.juror.api.moj.domain.BulkPrintData;
import uk.gov.hmcts.juror.api.moj.domain.DeferralDecision;
import uk.gov.hmcts.juror.api.moj.domain.FormCode;
import uk.gov.hmcts.juror.api.moj.domain.IJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.Juror;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.DigitalResponse;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.PaperResponse;
import uk.gov.hmcts.juror.api.moj.enumeration.CommunicationChannel;
import uk.gov.hmcts.juror.api.moj.enumeration.DigitalByDefaultEmailTemplate;
import uk.gov.hmcts.juror.api.moj.enumeration.EmailStatus;
import uk.gov.hmcts.juror.api.moj.repository.BulkPrintDataRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorHistoryRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorPoolRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorRepository;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorDigitalResponseRepositoryMod;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorPaperResponseRepositoryMod;

import java.net.URI;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration tests for the API endpoints defined in {@link ExcusalResponseController}.
 */
@RunWith(SpringRunner.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "feature-flags.flags.digital-by-default=true")
@SuppressWarnings("PMD")
public class DeferralRequestControllerITest extends AbstractIntegrationTest {

    private static final String THIRD_PARTY_JUROR_NUMBER = "987654322";

    @Autowired
    private TestRestTemplate restTemplate;
    @Autowired
    private BulkPrintDataRepository bulkPrintDataRepository;
    @Autowired
    private JurorPaperResponseRepositoryMod paperResponseRepository;
    @Autowired
    private JurorDigitalResponseRepositoryMod digitalResponseRepository;
    @Autowired
    private JurorRepository jurorRepository;
    @Autowired
    private JurorPoolRepository jurorPoolRepository;
    @Autowired
    private JurorHistoryRepository jurorHistoryRepository;

    private HttpHeaders httpHeaders;

    @Before
    public void setUp() throws Exception {
        initHeaders();

    }

    @SuppressWarnings("PMD.SignatureDeclareThrowsException")
    private void initHeaders() throws Exception {
        final String bureauJwt = createJwtBureau("BUREAU_USER");

        httpHeaders = new HttpHeaders();
        httpHeaders.set(HttpHeaders.AUTHORIZATION, bureauJwt);
        httpHeaders.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createInitialPoolRecords.sql"})
    public void deny_Deferral_happyPath_bureauUser() {
        String jurorNumber = "987654321";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createDeferralDecisionDto(jurorNumber, deferralReason);

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be OK")
            .isEqualTo(HttpStatus.OK);
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createInitialPoolRecords.sql"})
    public void deny_Deferral_unhappyPath_deferred_before() {
        String jurorNumber = "987654321";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createDeferralDecisionDto(jurorNumber, deferralReason);
        requestDto.setAllowMultipleDeferrals(false);
        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be OK")
            .isEqualTo(HttpStatus.OK);
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createInitialPoolRecords.sql"})
    public void deny_Deferral_happyPath_courtUser() {
        String jurorNumber = "123456789";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createDeferralDecisionDto(jurorNumber, deferralReason);
        httpHeaders.set(HttpHeaders.AUTHORIZATION, createJwtCourt("COURT_USER", Set.of(), "415"));

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be OK")
            .isEqualTo(HttpStatus.OK);
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createInitialPoolRecords.sql"})
    public void refuseDeferralRequest_bureauUser_courtOwner() {
        String jurorNumber = "987654321";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createDeferralDecisionDto(jurorNumber, deferralReason);

        httpHeaders.set(HttpHeaders.AUTHORIZATION, createJwtCourt("COURT_USER", Set.of(), "415"));
        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be NOT_FOUND")
            .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createInitialPoolRecords.sql"})
    public void refuseDeferralRequest_courtUser_bureauOwner() {
        String jurorNumber = "123456789";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createDeferralDecisionDto(jurorNumber, deferralReason);

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be FORBIDDEN")
            .isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createInitialPoolRecords.sql"})
    public void refuseDeferralRequest_jurorRecordNotFound() {
        String jurorNumber = "945209589";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createDeferralDecisionDto(jurorNumber, deferralReason);

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be NOT_FOUND")
            .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createInitialPoolRecords.sql"})
    public void grant_Deferral_happyPath_bureauUser() {
        String jurorNumber = "987654321";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createGrantDeferralDecisionDto(jurorNumber, deferralReason);

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be OK")
            .isEqualTo(HttpStatus.OK);

    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    public void grantDeferralHappyPathBureauUserOpenPaperResponseNoDob() {
        String jurorNumber = "987654321";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createGrantDeferralDecisionDto(jurorNumber, deferralReason);

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be OK")
            .isEqualTo(HttpStatus.OK);

        // check if paper response record has been closed
        PaperResponse paperResponse = paperResponseRepository.findByJurorNumber(jurorNumber);
        assertThat(paperResponse).isNotNull()
            .as("Expect the paper response to be closed")
            .extracting(PaperResponse::getProcessingStatus)
            .isEqualTo(ProcessingStatus.CLOSED);

        Juror juror = jurorRepository.findByJurorNumber(jurorNumber);
        assertThat(juror).isNotNull()
            .as("Expect the juror to keep the DOB in juror record")
            .extracting(Juror::getDateOfBirth)
            .isEqualTo(LocalDate.of(1989, 3, 31));

    }


    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    @Sql(statements = "update juror_mod.juror set dob = null where juror_number = '987654321'")
    @Sql(statements = "update juror_mod.juror_response set date_of_birth = '2020-05-17' "
        + "where juror_number = '987654321'")
    public void grantDeferralHappyPathBureauUserOpenPaperResponseWithDob() {
        String jurorNumber = "987654321";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createGrantDeferralDecisionDto(jurorNumber, deferralReason);

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be OK")
            .isEqualTo(HttpStatus.OK);

        // check if paper response record has been closed
        PaperResponse paperResponse = paperResponseRepository.findByJurorNumber(jurorNumber);
        assertThat(paperResponse).isNotNull()
            .as("Expect the paper response to be closed")
            .extracting(PaperResponse::getProcessingStatus)
            .isEqualTo(ProcessingStatus.CLOSED);

        Juror juror = jurorRepository.findByJurorNumber(jurorNumber);
        assertThat(juror).isNotNull()
            .as("Expect the juror to have updated DOB in juror record")
            .extracting(Juror::getDateOfBirth)
            .isEqualTo(LocalDate.of(2020, 5, 17));

    }


    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    @Sql(statements = "update juror_mod.juror_response set date_of_birth = '2020-05-17' "
        + "where juror_number = '987654321'")
    public void grantDeferralHappyPathBureauUserOpenPaperResponseDobNotOverwritten() {
        String jurorNumber = "987654321";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createGrantDeferralDecisionDto(jurorNumber, deferralReason);

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be OK")
            .isEqualTo(HttpStatus.OK);

        // check if paper response record has been closed
        PaperResponse paperResponse = paperResponseRepository.findByJurorNumber(jurorNumber);
        assertThat(paperResponse).isNotNull()
            .as("Expect the paper response to be closed")
            .extracting(PaperResponse::getProcessingStatus)
            .isEqualTo(ProcessingStatus.CLOSED);

        Juror juror = jurorRepository.findByJurorNumber(jurorNumber);
        assertThat(juror).isNotNull()
            .as("Expect the juror to keep DOB in juror record")
            .extracting(Juror::getDateOfBirth)
            .isEqualTo(LocalDate.of(1989, 3, 31));

    }



    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    public void grantDeferralHappyPathBureauUserOpenDigitalResponseDobOverwritten() {
        String jurorNumber = "987654322";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createGrantDeferralDecisionDto(jurorNumber, deferralReason);

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                    URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be OK")
            .isEqualTo(HttpStatus.OK);

        // check if digital response record has been closed
        DigitalResponse digitalResponse = digitalResponseRepository.findByJurorNumber(jurorNumber);
        assertThat(digitalResponse).isNotNull()
            .as("Expect the paper response to be closed")
            .extracting(DigitalResponse::getProcessingStatus)
            .isEqualTo(ProcessingStatus.CLOSED);

        Juror juror = jurorRepository.findByJurorNumber(jurorNumber);
        assertThat(juror).isNotNull()
            .as("Expect the juror to have DOB in digital response")
            .extracting(Juror::getDateOfBirth)
            .isEqualTo(LocalDate.of(1995, 8, 24));

    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createInitialPoolRecords.sql"})
    public void grant_Deferral_happyPath_courtUser() {
        String jurorNumber = "123456789";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createDeferralDecisionDto(jurorNumber, deferralReason);
        httpHeaders.set(HttpHeaders.AUTHORIZATION, createJwtCourt("COURT_USER", Set.of(), "415"));

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be OK")
            .isEqualTo(HttpStatus.OK);
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createInitialPoolRecords.sql"})
    public void grant_Deferral_unhappyPath_deferred_before() {
        String jurorNumber = "987654321";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createGrantDeferralDecisionDto(jurorNumber, deferralReason);
        requestDto.setAllowMultipleDeferrals(false);
        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be OK")
            .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createInitialPoolRecords.sql"})
    public void grant_Deferral_unhappyPath_appearances_exist() {
        String jurorNumber = "222222222";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createGrantDeferralDecisionDto(jurorNumber, deferralReason);
        httpHeaders.set(HttpHeaders.AUTHORIZATION, createJwtCourt("COURT_USER", Set.of(), "415"));

        requestDto.setAllowMultipleDeferrals(false);
        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                                                      URI.create("/api/v1/moj/deferral-response/juror/"
                                                                     + jurorNumber)),
                                  DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be OK")
            .isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createInitialPoolRecords.sql"})
    public void grant_Deferral_Unhappy_MissingDate() {
        String jurorNumber = "987654321";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createGrantDeferralDecisionDto(jurorNumber, deferralReason);
        requestDto.setDeferralDate(null);

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode())
            .as("Expect the HTTP PUT request to be BAD_REQUEST")
            .isEqualTo(HttpStatus.BAD_REQUEST);

    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    public void grantDeferralHappyPathBureauUserDigitalByDefaultQueuesEmail() {
        String jurorNumber = "987654322";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createGrantDeferralDecisionDto(jurorNumber, deferralReason);

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                      URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        executeInTransaction(() -> {
            List<BulkPrintData> bulkPrintData = bulkPrintDataRepository.findByJurorNo(jurorNumber);
            assertThat(bulkPrintData).hasSize(1);

            BulkPrintData emailData = bulkPrintData.getFirst();
            assertThat(emailData.getCommunicationChannel()).isEqualTo(CommunicationChannel.EMAIL);
            assertThat(emailData.getEmailStatus()).isEqualTo(EmailStatus.PENDING);
            assertThat(emailData.getNotifyTemplateName()).isEqualTo(
                DigitalByDefaultEmailTemplate.DEFERRAL_GRANTED_ENGLISH.getTemplateName());
        });
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    public void denyDeferralHappyPathBureauUserDigitalByDefaultQueuesEmail() {
        String jurorNumber = "987654322";
        String deferralReason = "B";

        DeferralRequestDto requestDto = createDeferralDecisionDto(jurorNumber, deferralReason);

        ResponseEntity<DeferralRequestDto> response =
            restTemplate.exchange(new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + jurorNumber)), DeferralRequestDto.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        executeInTransaction(() -> {
            List<BulkPrintData> bulkPrintData = bulkPrintDataRepository.findByJurorNo(jurorNumber);
            assertThat(bulkPrintData).hasSize(1);

            BulkPrintData emailData = bulkPrintData.getFirst();
            assertThat(emailData.getCommunicationChannel()).isEqualTo(CommunicationChannel.EMAIL);
            assertThat(emailData.getEmailStatus()).isEqualTo(EmailStatus.PENDING);
            assertThat(emailData.getNotifyTemplateName()).isEqualTo(
                DigitalByDefaultEmailTemplate.DEFERRAL_DENIED_ENGLISH.getTemplateName());
        });
    }


    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    public void grantThirdPartyDbdDeferralWithoutJurorEmailQueuesPaper() {
        prepareThirdPartyDeferral(null, null);

        processThirdPartyDeferral(DeferralDecision.GRANT);

        assertThirdPartyDeferralOutcome(DeferralDecision.GRANT, "Paper", null);
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    public void refuseThirdPartyDbdDeferralWithoutJurorEmailQueuesPaper() {
        prepareThirdPartyDeferral(null, null);

        processThirdPartyDeferral(DeferralDecision.REFUSE);

        assertThirdPartyDeferralOutcome(DeferralDecision.REFUSE, "Paper", null);
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    public void grantThirdPartyDbdDeferralWithProvidedJurorEmailRetainsDigital() {
        prepareThirdPartyDeferral(null, "juror@example.com");

        processThirdPartyDeferral(DeferralDecision.GRANT);

        assertThirdPartyDeferralOutcome(DeferralDecision.GRANT, "Digital", "juror@example.com");
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    public void refuseThirdPartyDbdDeferralWithProvidedJurorEmailRetainsDigital() {
        prepareThirdPartyDeferral(null, "juror@example.com");

        processThirdPartyDeferral(DeferralDecision.REFUSE);

        assertThirdPartyDeferralOutcome(DeferralDecision.REFUSE, "Digital", "juror@example.com");
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    public void grantThirdPartyDbdDeferralWithExistingJurorEmailRetainsDigital() {
        prepareThirdPartyDeferral("existing@example.com", null);

        processThirdPartyDeferral(DeferralDecision.GRANT);

        assertThirdPartyDeferralOutcome(DeferralDecision.GRANT, "Digital", "existing@example.com");
    }

    @Test
    @Sql({"/db/mod/truncate.sql", "/db/DeferralRequestController_createPoolAndResponse.sql"})
    public void refuseThirdPartyDbdDeferralWithExistingJurorEmailRetainsDigital() {
        prepareThirdPartyDeferral("existing@example.com", null);

        processThirdPartyDeferral(DeferralDecision.REFUSE);

        assertThirdPartyDeferralOutcome(DeferralDecision.REFUSE, "Digital", "existing@example.com");
    }

    private void prepareThirdPartyDeferral(String existingJurorEmail, String suppliedJurorEmail) {
        jdbcTemplate.update("UPDATE juror_mod.juror SET h_email = ?, responded = false WHERE juror_number = ?",
            existingJurorEmail, THIRD_PARTY_JUROR_NUMBER);
        jdbcTemplate.update("UPDATE juror_mod.juror_pool SET status = ? WHERE juror_number = ? AND is_active = true",
            IJurorStatus.SUMMONED, THIRD_PARTY_JUROR_NUMBER);
        jdbcTemplate.update("UPDATE juror_mod.juror_response SET thirdparty_reason = ?, thirdparty_fname = ?, "
            + "thirdparty_lname = ?, relationship = ?, thirdparty_other_reason = ?, email_address = ?, "
            + "email = ?, juror_email_details = ? WHERE juror_number = ? AND reply_type = ?",
            "other", "Third", "Party", "Friend", "Helping with response", "third-party@example.com",
            suppliedJurorEmail == null ? "third-party@example.com" : suppliedJurorEmail,
            suppliedJurorEmail != null, THIRD_PARTY_JUROR_NUMBER, "Digital");
    }

    private void processThirdPartyDeferral(DeferralDecision decision) {
        DeferralRequestDto requestDto = decision == DeferralDecision.GRANT
            ? createGrantDeferralDecisionDto(THIRD_PARTY_JUROR_NUMBER, "B")
            : createDeferralDecisionDto(THIRD_PARTY_JUROR_NUMBER, "B");

        ResponseEntity<String> response = restTemplate.exchange(
            new RequestEntity<>(requestDto, httpHeaders, HttpMethod.PUT,
                URI.create("/api/v1/moj/deferral-response/juror/" + THIRD_PARTY_JUROR_NUMBER)), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private void assertThirdPartyDeferralOutcome(DeferralDecision decision, String expectedPreference,
                                                String expectedJurorEmail) {
        executeInTransaction(() -> {
            Juror juror = jurorRepository.findById(THIRD_PARTY_JUROR_NUMBER).orElseThrow();
            assertThat(juror.getDbdPreference()).isEqualTo(expectedPreference);
            assertThat(juror.getEmail()).isEqualTo(expectedJurorEmail);
            assertThat(juror.isResponded()).isTrue();
            DigitalResponse response = digitalResponseRepository.findByJurorNumber(THIRD_PARTY_JUROR_NUMBER);
            assertThat(response.getProcessingStatus()).isEqualTo(ProcessingStatus.CLOSED);
            assertThat(response.getProcessingComplete()).isTrue();
            assertThat(response.getCompletedAt()).isNotNull();
            JurorPool jurorPool = jurorPoolRepository.findByJurorJurorNumberAndIsActiveAndOwner(
                THIRD_PARTY_JUROR_NUMBER, true, "400");
            assertThat(jurorPool.getStatus().getStatus())
                .isEqualTo(decision == DeferralDecision.GRANT ? IJurorStatus.DEFERRED : IJurorStatus.RESPONDED);
            boolean paper = "Paper".equals(expectedPreference);
            assertThat(jurorHistoryRepository.findByJurorNumberOrderById(THIRD_PARTY_JUROR_NUMBER))
                .filteredOn(history -> "Communication preference changed".equals(history.getOtherInformation()))
                .hasSize(paper ? 1 : 0);
            List<BulkPrintData> communications = bulkPrintDataRepository.findByJurorNo(THIRD_PARTY_JUROR_NUMBER);
            assertThat(communications).hasSize(1);
            BulkPrintData communication = communications.getFirst();
            FormCode expectedForm = decision == DeferralDecision.GRANT
                ? FormCode.ENG_DEFERRAL : FormCode.ENG_DEFERRALDENIED;
            assertThat(communication.getFormAttribute().getFormType()).isEqualTo(expectedForm.getCode());
            assertThat(communication.getCommunicationChannel())
                .isEqualTo(paper ? CommunicationChannel.LETTER : CommunicationChannel.EMAIL);
            assertThat(communication.isDigitalComms()).isEqualTo(!paper);
            assertThat(communication.isExtractedFlag()).isEqualTo(!paper);
            assertThat(communication.getEmailStatus()).isEqualTo(paper ? null : EmailStatus.PENDING);
        });
    }

    private DeferralRequestDto createDeferralDecisionDto(String jurorNumber,
                                                         String deferralReason) {
        DeferralRequestDto deferralRequestDto = new DeferralRequestDto();
        deferralRequestDto.setJurorNumber(jurorNumber);
        deferralRequestDto.setDeferralReason(deferralReason);
        deferralRequestDto.setDeferralDecision(DeferralDecision.REFUSE);
        deferralRequestDto.setAllowMultipleDeferrals(true);
        return deferralRequestDto;
    }

    private DeferralRequestDto createGrantDeferralDecisionDto(String jurorNumber, String deferralReason) {
        DeferralRequestDto deferralRequestDto = new DeferralRequestDto();
        deferralRequestDto.setJurorNumber(jurorNumber);
        deferralRequestDto.setDeferralReason(deferralReason);
        deferralRequestDto.setDeferralDecision(DeferralDecision.GRANT);
        LocalDate deferralDate = LocalDate.now().plusDays(10);
        deferralRequestDto.setDeferralDate(deferralDate);
        deferralRequestDto.setAllowMultipleDeferrals(true);
        return deferralRequestDto;
    }
}
