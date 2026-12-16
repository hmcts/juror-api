package uk.gov.hmcts.juror.api.jurorer.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaDevLoginDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaObjectIdDto;
import uk.gov.hmcts.juror.api.jurorer.service.LaUserService;

import java.util.Set;

@RestController
@RequestMapping(value = "/api/v1/auth/juror-er", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Authentication")
@ConditionalOnProperty(prefix = "auth.dev-login", name = "enabled", havingValue = "true")
@Conditional(LaDevLoginController.NonProductionEnvironment.class)
@RequiredArgsConstructor
public class LaDevLoginController {

    private final LaUserService userService;

    @PostMapping("/dev-login")
    @Operation(summary = "Look up an LA user object ID by email for dev login")
    public ResponseEntity<LaObjectIdDto> devLogin(@RequestBody @Valid LaDevLoginDto request) {
        return ResponseEntity.ok(new LaObjectIdDto(userService.getObjectIdByEmail(request.getEmail())));
    }

    static class NonProductionEnvironment implements Condition {

        private static final Set<String> ALLOWED_ENVIRONMENTS =
            Set.of("local", "dev", "sandbox", "test", "staging", "demo", "ithc");

        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return ALLOWED_ENVIRONMENTS.contains(context.getEnvironment().getProperty("deployment.environment", ""));
        }
    }
}
