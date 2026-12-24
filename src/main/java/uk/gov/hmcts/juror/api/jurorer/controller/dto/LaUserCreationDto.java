package uk.gov.hmcts.juror.api.jurorer.controller.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.net.URI;

@Getter
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LaUserCreationDto {

    private final String objectId;
    private final URI inviteRedeemUrl;
    private final Boolean inviteEmailSent;

    public LaUserCreationDto(String objectId, URI inviteRedeemUrl) {
        this(objectId, inviteRedeemUrl, null);
    }
}
