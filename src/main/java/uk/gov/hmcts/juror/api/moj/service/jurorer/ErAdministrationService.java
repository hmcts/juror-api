package uk.gov.hmcts.juror.api.moj.service.jurorer;

import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaUserCreationDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.ActiveLaRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.DeactiveLaRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.MarkAsDeliveredRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.MarkAsDeliveredResponseDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.UpdateDeadlineRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.UpdateDeadlineResponseDto;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.UpdateEmailRequestSentDto;

import java.util.Optional;

public interface ErAdministrationService {

    Optional<LaUserCreationDto> createLaUser(String email, String laCode);

    void deactivateLa(DeactiveLaRequestDto requestDto);

    void activateLa(ActiveLaRequestDto requestDto);

    UpdateDeadlineResponseDto updateDeadline(UpdateDeadlineRequestDto request);

    MarkAsDeliveredResponseDto markAsDelivered(MarkAsDeliveredRequestDto request);

    void updateEmailRequestSent(UpdateEmailRequestSentDto request);
}
