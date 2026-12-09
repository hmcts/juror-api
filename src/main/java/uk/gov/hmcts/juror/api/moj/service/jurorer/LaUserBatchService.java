package uk.gov.hmcts.juror.api.moj.service.jurorer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.juror.api.jurorer.service.LaUserService;
import uk.gov.hmcts.juror.api.moj.controller.jurorer.LaUserBatchResultDto;
import uk.gov.hmcts.juror.api.moj.exception.MojException;

import java.util.List;
import java.util.function.Function;

@Slf4j
@Service
@RequiredArgsConstructor
public class LaUserBatchService {

    private final ErAdministrationService erAdministrationService;
    private final LaUserService laUserService;

    public List<LaUserBatchResultDto> createUsers(List<String> emails, String laCode) {
        return emails.stream().map(email -> process(email, laCode, address ->
            erAdministrationService.createLaUser(address, laCode)
                .map(user -> new LaUserBatchResultDto(address, HttpStatus.CREATED.value(), user, null))
                .orElseGet(() -> new LaUserBatchResultDto(address, HttpStatus.CONFLICT.value(), null,
                    "User already belongs to the Local Authority")))).toList();
    }

    public List<LaUserBatchResultDto> deleteUsers(List<String> emails, String laCode) {
        return emails.stream().map(email -> process(email, laCode, address -> {
            laUserService.deleteLaUser(address, laCode);
            return new LaUserBatchResultDto(address, HttpStatus.NO_CONTENT.value(), null, null);
        })).toList();
    }

    private LaUserBatchResultDto process(String email, String laCode, Function<String, LaUserBatchResultDto> change) {
        try {
            return change.apply(email);
        } catch (RuntimeException exception) {
            HttpStatus status = switch (exception) {
                case MojException.Forbidden ignored -> HttpStatus.FORBIDDEN;
                case MojException.NotFound ignored -> HttpStatus.NOT_FOUND;
                case MojException.RemoteGatewayException ignored -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.INTERNAL_SERVER_ERROR;
            };
            if (status == HttpStatus.INTERNAL_SERVER_ERROR) {
                log.error("Unexpected LA user batch failure for authority {} ({})",
                    laCode, exception.getClass().getSimpleName());
                return new LaUserBatchResultDto(email, status.value(), null, "Unable to complete LA user operation");
            }
            return new LaUserBatchResultDto(email, status.value(), null, exception.getMessage());
        }
    }
}
