package uk.gov.hmcts.juror.api.moj.controller.jurorer;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Getter;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaUserCreationDto;

@Getter
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LaUserBatchResultDto {
    private final String email;
    private final int status;
    private final LaUserCreationDto user;
    private final String message;
}
