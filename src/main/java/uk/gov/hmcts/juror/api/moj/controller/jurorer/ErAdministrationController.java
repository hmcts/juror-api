package uk.gov.hmcts.juror.api.moj.controller.jurorer;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.juror.api.config.security.IsBureauUser;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaUserEmailDto;
import uk.gov.hmcts.juror.api.jurorer.service.LaUserService;
import uk.gov.hmcts.juror.api.moj.service.jurorer.ErAdministrationService;
import uk.gov.hmcts.juror.api.moj.service.jurorer.LaUserBatchService;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;
import uk.gov.hmcts.juror.api.validation.ValidationConstants;

import java.util.List;

@Slf4j
@RestController
@RequestMapping(value = "/api/v1/moj/er-administration", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor(onConstructor_ = {@Autowired})
@Validated
@Tag(name = "ER Portal Administration")
public class ErAdministrationController {

    private final ErAdministrationService erAdministrationService;
    private final LaUserService laUserService;
    private final LaUserBatchService laUserBatchService;

    @IsBureauUser
    @PostMapping(path = "/local-authorities/{laCode}/users", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Create or associate ER Portal users for a Local Authority")
    public ResponseEntity<List<LaUserBatchResultDto>> createLaUser(
        @PathVariable("laCode") @Pattern(regexp = ValidationConstants.LA_CODE) String laCode,
        @RequestBody @Valid LaUserChangeRequestDto request
    ) {
        log.info("Bureau user {} attempting to add an LA user for authority {}",
            SecurityUtil.getActiveLogin(), laCode);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(laUserBatchService.createUsers(request.emailsToProcess(), laCode));
    }

    @IsBureauUser
    @PostMapping(path = "/local-authorities/{laCode}/users/resend-invitation",
        consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Resend an existing ER Portal invitation email via GOV.UK Notify")
    public ResponseEntity<Void> resendLaUserInvitation(
        @PathVariable("laCode") @Pattern(regexp = ValidationConstants.LA_CODE) String laCode,
        @RequestBody @Valid LaUserEmailDto request
    ) {
        log.info("Bureau user {} attempting to resend an LA invitation for authority {}",
            SecurityUtil.getActiveLogin(), laCode);
        if (laUserService.resendInvitation(request.getEmail(), laCode)) {
            return ResponseEntity.noContent().build();
        }

        return ResponseEntity.status(HttpStatus.CONFLICT).build();
    }

    @IsBureauUser
    @DeleteMapping(path = "/local-authorities/{laCode}/users", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Delete ER Portal user memberships from a Local Authority")
    public ResponseEntity<List<LaUserBatchResultDto>> deleteLaUser(
        @PathVariable("laCode") @Pattern(regexp = ValidationConstants.LA_CODE) String laCode,
        @RequestBody @Valid LaUserChangeRequestDto request
    ) {
        log.info("Bureau user {} attempting to delete an LA user from authority {}",
            SecurityUtil.getActiveLogin(), laCode);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(laUserBatchService.deleteUsers(request.emailsToProcess(), laCode));
    }

    @PutMapping(path = "/deactivate-la")
    @Operation(summary = "Deactivate a Local Authority in the ER Portal")
    @IsBureauUser
    public ResponseEntity<Void> deactivateLa(
        @RequestBody @Valid DeactiveLaRequestDto deactiveLaRequest) {
        erAdministrationService.deactivateLa(deactiveLaRequest);
        return ResponseEntity.ok().build();
    }

    @PutMapping(path = "/activate-la")
    @Operation(summary = "Activate a Local Authority in the ER Portal")
    @IsBureauUser
    public ResponseEntity<Void> activateLa(
        @RequestBody @Valid ActiveLaRequestDto activeLaRequest) {
        erAdministrationService.activateLa(activeLaRequest);
        return ResponseEntity.ok().build();
    }


    @IsBureauUser
    @PutMapping("/deadline")
    @Operation(summary = "Updates the deadline date for local authority uploads")
    public ResponseEntity<UpdateDeadlineResponseDto> updateDeadline(
        @Valid @RequestBody UpdateDeadlineRequestDto request) {
        UpdateDeadlineResponseDto dto = erAdministrationService.updateDeadline(request);
        return ResponseEntity.ok().body(dto);
    }

    @IsBureauUser
    @PutMapping("/mark-delivered")
    @Operation(summary = "Updates local authorities for initial request emails sent to be set to delivered")
    public ResponseEntity<MarkAsDeliveredResponseDto> markAsDelivered(
        @Valid @RequestBody MarkAsDeliveredRequestDto request) {
        MarkAsDeliveredResponseDto response = erAdministrationService.markAsDelivered(request);
        return ResponseEntity.ok().body(response);
    }

    @IsBureauUser
    @PutMapping("/email-sent")
    @Operation(summary = "Updates the email request sent status for a local authority")
    public ResponseEntity<Void> updateEmailSent(
        @Valid @RequestBody UpdateEmailRequestSentDto request) {
        erAdministrationService.updateEmailRequestSent(request);
        return ResponseEntity.ok().build();
    }


}
