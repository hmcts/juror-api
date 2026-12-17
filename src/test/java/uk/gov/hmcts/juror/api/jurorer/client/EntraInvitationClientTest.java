package uk.gov.hmcts.juror.api.jurorer.client;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import uk.gov.hmcts.juror.api.config.EntraInvitationConfig;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaUserCreationDto;
import uk.gov.hmcts.juror.api.moj.exception.MojException;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class EntraInvitationClientTest {

    private static final String EMAIL = "invited@example.invalid";
    private static final String GRAPH_URL = "https://graph.microsoft.com/v1.0/invitations";
    private static final String OBJECT_ID = "33333333-3333-3333-3333-333333333333";
    private static final String USER_URL = "https://graph.microsoft.com/v1.0/users/" + OBJECT_ID;
    private static final String TENANT_ID = "11111111-1111-1111-1111-111111111111";

    private MockRestServiceServer server;
    private EntraInvitationClient client;

    @BeforeEach
    void setUp() {
        EntraInvitationConfig config = new EntraInvitationConfig();
        config.setClientId("22222222-2222-2222-2222-222222222222");
        config.setTenantId(TENANT_ID);
        config.setClientSecret("synthetic+secret");
        config.setRedirectUrl(URI.create("https://portal.example.invalid/"));

        client = new EntraInvitationClient(new RestTemplateBuilder()
            .additionalCustomizers(template -> server = MockRestServiceServer.bindTo(template).build()), config);
    }

    @Test
    void createsInvitationWithoutSendingEmailAndReturnsUserIdAndRedeemUrl() {
        expectToken();
        server.expect(requestTo(GRAPH_URL))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer synthetic-token"))
            .andExpect(content().json("""
                {
                    "invitedUserEmailAddress": "invited@example.invalid",
                    "inviteRedirectUrl": "https://portal.example.invalid/",
                    "sendInvitationMessage": false
                }
                """))
            .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON).body("""
                {
                    "id": "invitation-id",
                    "inviteRedeemUrl": "https://login.microsoftonline.com/redeem?token=synthetic",
                    "invitedUser": {"id": "33333333-3333-3333-3333-333333333333"}
                }
                """));

        LaUserCreationDto result = client.invite(EMAIL);

        assertThat(result.getObjectId()).isEqualTo("33333333-3333-3333-3333-333333333333");
        assertThat(result.getInviteRedeemUrl())
            .isEqualTo(URI.create("https://login.microsoftonline.com/redeem?token=synthetic"));
        server.verify();
    }

    @Test
    void reportsGraphFailureWithoutExposingTheResponseBody() {
        expectToken();
        server.expect(requestTo(GRAPH_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN).body(EMAIL));

        assertThatThrownBy(() -> client.invite(EMAIL))
            .isInstanceOf(MojException.RemoteGatewayException.class)
            .hasMessage("Unable to create Entra invitation")
            .hasNoCause();
        server.verify();
    }

    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"NO_CONTENT", "NOT_FOUND"})
    void deletesTheEntraUserOrTreatsAnAlreadyAbsentAccountAsCleanedUp(HttpStatus status) {
        expectToken();
        server.expect(requestTo(USER_URL))
            .andExpect(method(HttpMethod.DELETE))
            .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer synthetic-token"))
            .andRespond(withStatus(status));

        client.deleteUser(OBJECT_ID);

        server.verify();
    }

    @Test
    void reportsAnEntraDeletionFailureWithoutTheUpstreamBody() {
        expectToken();
        server.expect(requestTo(USER_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN).body(EMAIL));

        assertThatThrownBy(() -> client.deleteUser(OBJECT_ID))
            .isInstanceOf(MojException.RemoteGatewayException.class)
            .hasMessage("Unable to delete Entra user")
            .hasNoCause();
        server.verify();
    }

    private void expectToken() {
        server.expect(requestTo("https://login.microsoftonline.com/" + TENANT_ID + "/oauth2/v2.0/token"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_FORM_URLENCODED))
            .andExpect(content().string(containsString("grant_type=client_credentials")))
            .andExpect(content().string(containsString("client_id=22222222-2222-2222-2222-222222222222")))
            .andExpect(content().string(containsString("client_secret=synthetic%2Bsecret")))
            .andExpect(content().string(containsString("scope=https%3A%2F%2Fgraph.microsoft.com%2F.default")))
            .andRespond(withSuccess("{\"access_token\":\"synthetic-token\"}", MediaType.APPLICATION_JSON));
    }
}
