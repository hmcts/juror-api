package uk.gov.hmcts.juror.api.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.net.URI;

@Getter
@Setter
@Component
@ConfigurationProperties("entra.invitation")
public class EntraInvitationConfig {

    private String clientId;
    private String tenantId;
    private String clientSecret;
    private URI redirectUrl;
}
