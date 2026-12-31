package uk.gov.hmcts.juror.api.jurorer.controller.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;
import lombok.experimental.SuperBuilder;
import uk.gov.hmcts.juror.api.jurorer.domain.LaUserStatus;
import uk.gov.hmcts.juror.api.validation.ValidationConstants;

import java.time.LocalDateTime;
import java.util.List;

@Data
@SuperBuilder
@AllArgsConstructor
@ToString(callSuper = true)
@NoArgsConstructor
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class LaUserDetailsDto {

    private List<LaUserDetails> laUserDetails;


    @Builder
    @Getter
    public static class LaUserDetails {

        @NotBlank
        private String username;

        @NotBlank
        private String laCode;

        private boolean isActive;

        private LaUserStatus status;

        @JsonFormat(pattern = ValidationConstants.DATETIME_FORMAT)
        private LocalDateTime lastSignIn;

    }
}
