package uk.gov.hmcts.juror.api.jurorer.client;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import uk.gov.hmcts.juror.api.config.EntraInvitationConfig;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaUserCreationDto;
import uk.gov.hmcts.juror.api.moj.exception.MojException;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;

@Component
public class EntraInvitationClient {

    private static final String TOKEN_URL = "https://login.microsoftonline.com/{tenantId}/oauth2/v2.0/token";
    private static final String GRAPH_URL = "https://graph.microsoft.com";
    private static final String INVITATION_URL = GRAPH_URL + "/v1.0/invitations";
    private static final String USER_URL = GRAPH_URL + "/v1.0/users/{objectId}";

    private final RestTemplate restTemplate;
    private final EntraInvitationConfig config;

    public EntraInvitationClient(RestTemplateBuilder builder, EntraInvitationConfig config) {
        this.restTemplate = builder.connectTimeout(Duration.ofSeconds(5))
            .readTimeout(Duration.ofSeconds(10))
            .build();
        this.config = config;
    }

    public LaUserCreationDto invite(String email) {
        requireCredentials();
        if (!isHttpsUrl(config.getRedirectUrl())) {
            throw new MojException.RemoteGatewayException("Entra invitations are not configured", null);
        }
        InvitationResponse invitation = requestInvitation(email);
        if (invitation == null || invitation.invitedUser() == null || invitation.invitedUser().id() == null
            || !isHttpsUrl(invitation.inviteRedeemUrl())) {
            throw new MojException.RemoteGatewayException("Entra returned an incomplete invitation", null);
        }
        return new LaUserCreationDto(invitation.invitedUser().id().toString(), invitation.inviteRedeemUrl());
    }

    @SuppressWarnings("PMD.PreserveStackTrace") // Upstream exception bodies can contain personal data.
    public void deleteUser(String objectId) {
        requireCredentials();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(getAccessToken());
        try {
            restTemplate.exchange(USER_URL, HttpMethod.DELETE, new HttpEntity<>(headers), Void.class,
                UUID.fromString(objectId));
        } catch (HttpClientErrorException.NotFound ignored) {
            // The account is already absent.
        } catch (RestClientException | IllegalArgumentException exception) {
            throw new MojException.RemoteGatewayException("Unable to delete Entra user", null);
        }
    }

    private void requireCredentials() {
        if (!StringUtils.hasText(config.getClientId()) || !StringUtils.hasText(config.getTenantId())
            || !StringUtils.hasText(config.getClientSecret())) {
            throw new MojException.RemoteGatewayException("Entra credentials are not configured", null);
        }
    }

    @SuppressWarnings("PMD.PreserveStackTrace") // Upstream exception bodies can contain personal data.
    private InvitationResponse requestInvitation(String email) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(getAccessToken());
            InvitationRequest request = new InvitationRequest(email, config.getRedirectUrl(), false);
            return restTemplate.postForObject(
                INVITATION_URL, new HttpEntity<>(request, headers), InvitationResponse.class);
        } catch (RestClientException exception) {
            throw new MojException.RemoteGatewayException("Unable to create Entra invitation", null);
        }
    }

    @SuppressWarnings("PMD.PreserveStackTrace") // Upstream exception bodies can contain sensitive data.
    private String getAccessToken() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        form.add("client_id", config.getClientId());
        form.add("client_secret", config.getClientSecret());
        form.add("scope", GRAPH_URL + "/.default");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        TokenResponse response;
        try {
            response = restTemplate.postForObject(
                TOKEN_URL, new HttpEntity<>(form, headers), TokenResponse.class, config.getTenantId());
        } catch (RestClientException exception) {
            throw new MojException.RemoteGatewayException("Unable to obtain Entra access token", null);
        }
        if (response == null || !StringUtils.hasText(response.accessToken())) {
            throw new MojException.RemoteGatewayException("Entra returned no access token", null);
        }
        return response.accessToken();
    }

    private boolean isHttpsUrl(URI uri) {
        return uri != null && "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
    }

    private record InvitationRequest(String invitedUserEmailAddress, URI inviteRedirectUrl,
                                     boolean sendInvitationMessage) {
    }

    private record InvitationResponse(URI inviteRedeemUrl, InvitedUser invitedUser) {
    }

    private record InvitedUser(UUID id) {
    }

    private record TokenResponse(@JsonProperty("access_token") String accessToken) {
    }
}
