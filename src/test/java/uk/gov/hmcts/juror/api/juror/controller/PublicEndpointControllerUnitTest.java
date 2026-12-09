package uk.gov.hmcts.juror.api.juror.controller;

import jakarta.validation.groups.Default;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.Errors;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
import org.springframework.web.bind.MethodArgumentNotValidException;
import uk.gov.hmcts.juror.api.config.InvalidJwtAuthenticationException;
import uk.gov.hmcts.juror.api.config.public1.PublicJwtPayload;
import uk.gov.hmcts.juror.api.juror.controller.PublicEndpointController.InvalidEmailSettingsProvided;
import uk.gov.hmcts.juror.api.juror.controller.PublicEndpointController.InvalidPhoneNumberSettingsProvided;
import uk.gov.hmcts.juror.api.juror.controller.request.JurorHolidaysRequestDto;
import uk.gov.hmcts.juror.api.juror.controller.request.JurorResponseDto;
import uk.gov.hmcts.juror.api.juror.controller.response.DbdInformationResponseDto;
import uk.gov.hmcts.juror.api.juror.controller.response.JurorDetailDto;
import uk.gov.hmcts.juror.api.juror.controller.response.JurorHolidaysResponseDto.MatchingHolidayDates;
import uk.gov.hmcts.juror.api.juror.service.HolidaysService;
import uk.gov.hmcts.juror.api.juror.service.JurorPersistenceService;
import uk.gov.hmcts.juror.api.juror.service.JurorService;
import uk.gov.hmcts.juror.api.moj.enumeration.ReplyMethod;
import uk.gov.hmcts.juror.api.moj.service.summonsmanagement.JurorResponseService;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.TooManyMethods"})
class PublicEndpointControllerUnitTest {
    private static final String JUROR = "123456789";
    private static final String OTHER_JUROR = "123456780";
    private static final LocalDate BIRTH_DATE = LocalDate.of(1980, 1, 1);
    private static final String PHONE = "07700900123";

    @Mock
    private JurorPersistenceService persistence;
    @Mock
    private JurorService jurors;
    @Mock
    private HolidaysService holidays;
    @Mock
    private SpringValidatorAdapter validator;
    @Mock
    private JurorResponseService responses;
    @InjectMocks
    private PublicEndpointController controller;

    private final PublicJwtPayload principal = PublicJwtPayload.builder().jurorNumber(JUROR).build();

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = OTHER_JUROR)
    void checksTheRequestedJurorBeforeReadingAnyDetails(String requestedJuror) {
        assertThatThrownBy(() -> controller.retrieveJurorById(principal, requestedJuror))
            .isInstanceOf(InvalidJwtAuthenticationException.class);
        assertThatThrownBy(() -> controller.retrieveDbdInformation(principal, requestedJuror))
            .isInstanceOf(InvalidJwtAuthenticationException.class);
        verifyNoInteractions(jurors);
    }

    @Test
    void returnsNotFoundWhenTheJurorHasNoDetails() {
        assertThat(controller.retrieveJurorById(principal, JUROR).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(controller.retrieveDbdInformation(principal, JUROR).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void returnsTheRequestedJurorDetailsAndDbdInformation() {
        JurorDetailDto juror = mock(JurorDetailDto.class);
        DbdInformationResponseDto information = mock(DbdInformationResponseDto.class);
        when(jurors.getJurorByJurorNumber(JUROR)).thenReturn(juror);
        when(jurors.getDbdInformation(JUROR)).thenReturn(information);

        assertThat(controller.retrieveJurorById(principal, JUROR).getBody()).isSameAs(juror);
        assertThat(controller.retrieveDbdInformation(principal, JUROR).getBody()).isSameAs(information);
    }

    @Test
    void returnsMatchingHolidayDatesFromTheHolidayService() {
        JurorHolidaysRequestDto request = mock(JurorHolidaysRequestDto.class);
        MatchingHolidayDates dates = new MatchingHolidayDates();
        when(holidays.getMatchingHolidayDates(request)).thenReturn(dates);

        assertThat(controller.jurorHolidayDates(principal, request).getBody())
            .isNotNull().satisfies(body -> assertThat(body.getMatchingHolidayDates()).isSameAs(dates));
    }

    @ParameterizedTest
    @CsvSource({"false, false", "true, false", "true, true"})
    void validatesByAgeEligibilityAndSavesTheDigitalResponse(boolean birthDateGiven, boolean eligibilityGiven)
        throws Exception {
        JurorResponseDto response = JurorResponseDto.realBuilder().jurorNumber(JUROR)
            .dateOfBirth(birthDateGiven ? BIRTH_DATE : null)
            .qualify(eligibilityGiven ? JurorResponseDto.Qualify.builder().build() : null).build();

        final ResponseEntity<String> result = controller.respondToSummons(principal, response);

        Class<?> group = Default.class;
        if (birthDateGiven) {
            group = eligibilityGiven ? JurorResponseDto.FirstPersonValidationGroup.class
                : JurorResponseDto.IneligibleAgeValidationGroup.class;
        }
        verify(validator).validate(eq(response), any(Errors.class), eq(group));
        verify(persistence).persistJurorResponse(response);
        assertThat(response.getReplyMethod()).isEqualTo(ReplyMethod.DIGITAL);
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(result.getBody()).isEqualTo("Saved");
    }

    @Test
    void usesDeceasedValidationForAThirdPartyResponseWithoutADateOfBirth() throws Exception {
        JurorResponseDto response = JurorResponseDto.realBuilder().jurorNumber(JUROR)
            .thirdParty(JurorResponseDto.ThirdParty.builder().thirdPartyReason("  Deceased  ").build()).build();

        controller.respondToSummons(principal, response);

        verify(validator).validate(eq(response), any(Errors.class),
            eq(JurorResponseDto.ThirdPartyDeceasedValidationGroup.class));
        verify(persistence).persistJurorResponse(response);
    }

    @Test
    void fallsBackToThirdPartyContactsForAnAgeIneligibleJurorWithoutContactDetails() throws Exception {
        JurorResponseDto response = thirdPartyResponse(false);

        controller.respondToSummons(principal, response);

        verify(validator).validate(eq(response), any(Errors.class),
            eq(JurorResponseDto.ThirdPartyValidationGroup.class));
        verify(persistence).persistJurorResponse(response);
        assertThat(response.getThirdParty().getUseJurorPhoneDetails()).isFalse();
        assertThat(response.getThirdParty().getUseJurorEmailDetails()).isFalse();
    }

    @Test
    void rejectsAThirdPartyResponseAboutALivingJurorWithoutADateOfBirth() {
        JurorResponseDto response = thirdPartyResponse(true);
        response.setDateOfBirth(null);

        assertThatIllegalStateException().isThrownBy(() -> controller.respondToSummons(principal, response));
        verifyNoInteractions(validator, persistence);
    }

    @Test
    void rejectsAMissingJurorPhoneWhenChosenAsTheMainContact() {
        JurorResponseDto response = thirdPartyResponse(true);

        assertThatThrownBy(() -> controller.respondToSummons(principal, response))
            .isInstanceOf(InvalidPhoneNumberSettingsProvided.class);
        verifyNoInteractions(validator, persistence);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void requiresTheEmailAddressOfTheChosenContact(boolean useJurorEmail) {
        JurorResponseDto response = thirdPartyResponse(true);
        response.setPrimaryPhone(PHONE);
        response.getThirdParty().setUseJurorEmailDetails(useJurorEmail);
        response.getThirdParty().setEmailAddress(null);

        assertThatThrownBy(() -> controller.respondToSummons(principal, response))
            .isInstanceOf(InvalidEmailSettingsProvided.class);
        verifyNoInteractions(validator, persistence);
    }

    @Test
    void reportsValidationErrorsBeforePersistence() {
        JurorResponseDto response = JurorResponseDto.realBuilder().jurorNumber(JUROR).build();
        doAnswer(invocation -> {
            Errors errors = invocation.getArgument(1);
            errors.rejectValue("lastName", "required");
            return null;
        }).when(validator).validate(eq(response), any(Errors.class), eq(Default.class));

        assertThatThrownBy(() -> controller.respondToSummons(principal, response))
            .isInstanceOfSatisfying(MethodArgumentNotValidException.class, failure ->
                assertThat(failure.getBindingResult().getFieldError("lastName")).isNotNull());
        verifyNoInteractions(persistence);
    }

    @Test
    void doesNotSaveAResponseForADifferentJuror() {
        JurorResponseDto response = JurorResponseDto.realBuilder().jurorNumber(OTHER_JUROR).build();

        assertThatThrownBy(() -> controller.respondToSummons(principal, response))
            .isInstanceOf(InvalidJwtAuthenticationException.class);
        verifyNoInteractions(persistence);
    }

    private static JurorResponseDto thirdPartyResponse(boolean eligible) {
        return JurorResponseDto.realBuilder().jurorNumber(JUROR).dateOfBirth(BIRTH_DATE)
            .qualify(eligible ? JurorResponseDto.Qualify.builder().build() : null)
            .thirdParty(JurorResponseDto.ThirdParty.builder()
                .thirdPartyReason("Helping with a response").emailAddress("contact@example.test")
                .useJurorPhoneDetails(true).useJurorEmailDetails(true).build()).build();
    }
}
