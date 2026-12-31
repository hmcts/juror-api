package uk.gov.hmcts.juror.api.moj.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.bureau.domain.SystemParameter;
import uk.gov.hmcts.juror.api.bureau.domain.SystemParameterRepository;
import uk.gov.hmcts.juror.api.moj.domain.AppSetting;
import uk.gov.hmcts.juror.api.moj.repository.AppSettingRepository;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.TooManyMethods"})
class AppSettingServiceImplTest {
    @Mock
    private AppSettingRepository settings;
    @Mock
    private SystemParameterRepository parameters;
    @InjectMocks
    private AppSettingServiceImpl service;

    @Test
    void combinesApplicationAndLegacySettingsWithoutDuplicates() {
        AppSetting appSetting = setting("SMART_SURVEY_SUMMONS_RESPONSE_DAYS", "7");
        AppSetting shared = setting("101", "18");
        when(settings.findAll()).thenReturn(List.of(appSetting, shared));
        when(parameters.findAll()).thenReturn(List.of(
            parameter(101, "18"), parameter(100, "76")));

        assertThat(service.findAllSettings()).containsExactly(appSetting, shared, setting("100", "76"));
    }

    @ParameterizedTest
    @MethodSource("integerSettings")
    void readsIntegerSettings(String key, Function<AppSettingService, Integer> readSetting) {
        givenSetting(key, "42");

        assertThat(readSetting.apply(service)).isEqualTo(42);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "-1", "3.5", "not a number"})
    void returnsNullForMissingOrNonNumericCapacity(String value) {
        givenSetting("AUTO_ASSIGNMENT_DEFAULT_CAPACITY", value);

        assertThat(service.getDefaultCapacity()).isNull();
    }

    @ParameterizedTest
    @MethodSource("textSettings")
    void readsTextSettings(String key, Function<AppSettingService, String> readSetting) {
        givenSetting(key, "initial value");
        assertThat(readSetting.apply(service)).isEqualTo("initial value");

        givenSetting(key, null);
        assertThat(readSetting.apply(service)).isNull();
    }

    @ParameterizedTest
    @CsvSource({"yes, true", "ON, true", "false, false", "unexpected, false", ", false"})
    void evaluatesWhetherWelshIsEnabled(String value, boolean expected) {
        givenSetting("WELSH_LANGUAGE_ENABLED", value);

        assertThat(service.isWelshEnabled()).isEqualTo(expected);
    }

    private void givenSetting(String key, String value) {
        when(settings.findById(key))
            .thenReturn(value == null ? Optional.empty() : Optional.of(setting(key, value)));
    }

    private static AppSetting setting(String key, String value) {
        return AppSetting.builder().setting(key).value(value).build();
    }

    private static SystemParameter parameter(int id, String value) {
        SystemParameter parameter = new SystemParameter();
        parameter.setSpId(id);
        parameter.setSpValue(value);
        return parameter;
    }

    private static Stream<Arguments> integerSettings() {
        return Stream.of(
            integerSetting("SEARCH_RESULT_LIMIT_BUREAU_OFFICER", AppSettingService::getBureauOfficerSearchResultLimit),
            integerSetting("SEARCH_RESULT_LIMIT_TEAM_LEADER", AppSettingService::getTeamLeaderSearchResultLimit),
            integerSetting("AUTO_ASSIGNMENT_DEFAULT_CAPACITY", AppSettingService::getDefaultCapacity),
            integerSetting("TOTAL_NUMBER_SUMMONSES_SENT", AppSettingService::getTotalNumberSummonsesSent),
            integerSetting("TOTAL_NUMBER_ONLINE_REPLIES", AppSettingService::getTotalNumberOnlineReplies),
            integerSetting("SEND_EMAIL_OR_SMS", AppSettingService::getSendEmailOrSms),
            integerSetting("TRIGGERED_COMMS_EXCUSAL_DAYS", AppSettingService::getTriggeredCommsExcusalDays),
            integerSetting("TRIGGERED_COMMS_SERVICE_COMPLETED_DAYS",
                AppSettingService::getTriggeredCommsServiceCompletedDays),
            integerSetting("SMART_SURVEY_SUMMONS_RESPONSE_DAYS", AppSettingService::getSmartSurveySummonsResponseDays));
    }

    private static Stream<Arguments> textSettings() {
        return Stream.of(
            textSetting("WELSH_TRANSLATION", AppSettingService::getWelshTranslation),
            textSetting("SMART_SURVEY_SUMMONS_RESPONSE_SURVEY_ID",
                AppSettingService::getSmartSurveySummonsResponseSurveyId),
            textSetting("SMART_SURVEY_SUMMONS_RESPONSE_EXPORT_NAME",
                AppSettingService::getSmartSurveySummonsResponseExportName),
            textSetting("NOTIFY_ER_REMINDER", AppSettingService::getNotifyErReminderTemplateId),
            textSetting("WE_ARE_GROUP_CONTACT_INFORMATION_TEMPLATE_ID",
                AppSettingService::getWeAreGroupContactInformationTemplateId),
            textSetting("WE_ARE_GROUP_REFERRAL_CONFIRMED_TEMPLATE_ID",
                AppSettingService::getWeAreGroupReferralConfirmedTemplateId));
    }

    private static Arguments integerSetting(String key, Function<AppSettingService, Integer> accessor) {
        return Arguments.of(key, accessor);
    }

    private static Arguments textSetting(String key, Function<AppSettingService, String> accessor) {
        return Arguments.of(key, accessor);
    }
}
