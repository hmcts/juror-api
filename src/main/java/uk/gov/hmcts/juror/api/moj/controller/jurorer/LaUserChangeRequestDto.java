package uk.gov.hmcts.juror.api.moj.controller.jurorer;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import org.springframework.util.StringUtils;

import java.util.List;

@Getter
@Setter
public class LaUserChangeRequestDto {

    @Email
    @Size(max = 200)
    private String email;

    @Size(min = 1)
    private List<@NotBlank @Email @Size(max = 200) String> emails;

    public List<String> emailsToProcess() {
        return emails == null ? List.of(email) : emails;
    }

    @JsonIgnore
    @AssertTrue(message = "Provide either email or emails")
    public boolean isExactlyOneEmailFormProvided() {
        return emails == null ? StringUtils.hasText(email) : email == null;
    }
}
