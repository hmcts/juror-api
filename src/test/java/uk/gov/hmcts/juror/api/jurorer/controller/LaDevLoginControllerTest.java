package uk.gov.hmcts.juror.api.jurorer.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import uk.gov.hmcts.juror.api.jurorer.service.LaUserService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class LaDevLoginControllerTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
        .withBean(LaUserService.class, () -> mock(LaUserService.class))
        .withUserConfiguration(LaAuthenticationController.class, LaDevLoginController.class);

    @Test
    void registersDevLoginWhenEnabledInTest() {
        contextRunner.withPropertyValues("auth.dev-login.enabled=true", "deployment.environment=test")
            .run(context -> assertThat(context).hasSingleBean(LaDevLoginController.class));
    }

    @Test
    void skipsDevLoginByDefault() {
        contextRunner.withPropertyValues("deployment.environment=test")
            .run(context -> assertThat(context).doesNotHaveBean(LaDevLoginController.class));
    }

    @Test
    void skipsDevLoginWhenDisabledInTest() {
        contextRunner.withPropertyValues("auth.dev-login.enabled=false", "deployment.environment=test")
            .run(context -> assertThat(context).doesNotHaveBean(LaDevLoginController.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "production", "unknown"})
    void skipsDevLoginInProductionOrUnknownEnvironments(String environment) {
        contextRunner.withPropertyValues("auth.dev-login.enabled=true", "deployment.environment=" + environment)
            .run(context -> {
                assertThat(context).doesNotHaveBean(LaDevLoginController.class);
                assertThat(context).hasSingleBean(LaAuthenticationController.class);
            });
    }

    @Test
    void skipsDevLoginWhenDeploymentEnvironmentIsMissing() {
        contextRunner.withPropertyValues("auth.dev-login.enabled=true")
            .run(context -> assertThat(context).doesNotHaveBean(LaDevLoginController.class));
    }
}
