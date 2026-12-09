package uk.gov.hmcts.juror.api.bureau.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import uk.gov.hmcts.juror.api.bureau.domain.SurveyResponse;
import uk.gov.hmcts.juror.api.bureau.domain.SurveyResponseKey;
import uk.gov.hmcts.juror.api.bureau.domain.SurveyResponseRepository;
import uk.gov.hmcts.juror.api.config.SmartSurveyConfigurationProperties;
import uk.gov.hmcts.juror.api.moj.client.contracts.SchedulerServiceClient.Result;
import uk.gov.hmcts.juror.api.moj.service.AppSettingService;

import java.net.Proxy;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.TooManyMethods"})
class JurorDashboardSmartSurveyImportImplTest {

    private static final String SURVEY_ID = "sample-survey";
    private static final String EXPORTS_URL = "https://survey.example.test/surveys/{surveyId}/exports";
    private static final String DOWNLOAD_URL = "https://survey.example.test/latest.csv";
    private static final String DOWNLOAD_REQUEST =
        DOWNLOAD_URL + "?api_token={apiToken}&api_token_secret={apiTokenSecret}";
    private static final String EXPORT_LIST = """
        {"records":[
            {"name":"another export","href_download":"https://survey.example.test/other.csv"},
            {"name":"summons","href_download":"https://survey.example.test/latest.csv"},
            {"name":"summons","href_download":"https://survey.example.test/older.csv"}
        ]}
        """;

    @Mock
    private AppSettingService settings;
    @Mock
    private SurveyResponseRepository repository;

    private final SmartSurveyConfigurationProperties config = new SmartSurveyConfigurationProperties();
    private JurorDashboardSmartSurveyImportImpl service;

    @BeforeEach
    void setUp() {
        config.setEnabled(true);
        config.setExportsUrl(EXPORTS_URL);
        config.setToken("sample");
        config.setSecret("fixture");
        config.setProxy(new SmartSurveyConfigurationProperties.Proxy());
        service = new JurorDashboardSmartSurveyImportImpl(settings, config, repository);
    }

    @Test
    void importsTheLatestMatchingExportAndReportsDuplicatesAndWriteErrors() {
        LocalDate currentDate = LocalDate.now();
        String export = String.join("\r\n", "header",
            row("new", currentDate, "Satisfied"),
            row("existing", currentDate, "Neutral"),
            row("failed", currentDate, "Dissatisfied"),
            row("old", currentDate.minusDays(8), "Satisfied"));
        when(settings.getSmartSurveySummonsResponseDays()).thenReturn(7);
        when(repository.existsById(any(SurveyResponseKey.class)))
            .thenAnswer(invocation -> new SurveyResponseKey("existing", SURVEY_ID).equals(invocation.getArgument(0)));
        when(repository.save(any(SurveyResponse.class))).thenAnswer(invocation -> {
            SurveyResponse response = invocation.getArgument(0);
            if ("failed".equals(response.getId())) {
                throw new IllegalStateException("database unavailable");
            }
            return response;
        });
        givenSurvey();

        SmartSurveyConfigurationProperties.Proxy proxy = config.getProxy();
        proxy.setEnabled(true);
        proxy.setHost("localhost");
        proxy.setPort("8080");
        proxy.setType(Proxy.Type.HTTP);

        try (MockedConstruction<RestTemplate> templates = mockExport(EXPORT_LIST, export)) {
            Result result = service.process();

            assertThat(result.getStatus()).isEqualTo(Result.Status.PARTIAL_SUCCESS);
            assertThat(result.getMetaData()).isEqualTo(Map.of(
                "RECORDS_INSERTED", "1", "RECORDS_SKIPPED", "1", "ERROR_COUNT", "1"));
            assertThat(templates.constructed()).hasSize(2);
        }

        ArgumentCaptor<SurveyResponse> savedResponse = ArgumentCaptor.forClass(SurveyResponse.class);
        verify(repository, times(2)).save(savedResponse.capture());
        assertThat(savedResponse.getAllValues()).extracting(SurveyResponse::getId).containsExactly("new", "failed");
        SurveyResponse imported = savedResponse.getAllValues().getFirst();
        assertThat(imported.getSurveyId()).isEqualTo(SURVEY_ID);
        assertThat(imported.getUserNo()).isEqualTo(42);
        assertThat(imported.getSatisfactionDesc()).isEqualTo("Satisfied");
        assertThat(imported.getSurveyResponseDate().toInstant())
            .isEqualTo(currentDate.atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    @Test
    void skipsTheImportWhenDisabled() {
        config.setEnabled(false);

        try (MockedConstruction<RestTemplate> templates = mockConstruction(RestTemplate.class)) {
            Result result = service.process();

            assertThat(result.getStatus()).isEqualTo(Result.Status.SUCCESS);
            assertThat(result.getMetaData()).containsOnly(
                Map.entry("RECORDS_INSERTED", "0"), Map.entry("RECORDS_SKIPPED", "0"), Map.entry("ERROR_COUNT", "0"));
            assertThat(templates.constructed()).isEmpty();
        }
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingExportConfiguration() {
        config.setExportsUrl("");

        assertThatThrownBy(service::process).isInstanceOf(IllegalStateException.class)
            .hasMessage("smartsurvey exportsurl null or empty");
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsAnExportListWithoutTheConfiguredExport() {
        givenSurvey();

        try (MockedConstruction<RestTemplate> templates = mockExport("{\"records\":[]}", null)) {
            assertThatThrownBy(service::process).isInstanceOf(IllegalStateException.class)
                .hasMessage("unable to obtain export download url from smart survey api");
            assertThat(templates.constructed()).hasSize(1);
        }
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsAnEmptyExportDownload() {
        givenSurvey();

        try (MockedConstruction<RestTemplate> templates = mockExport(EXPORT_LIST, "")) {
            assertThatThrownBy(service::process).isInstanceOf(IllegalStateException.class)
                .hasMessage("smartSurveyExportData null or empty");
            assertThat(templates.constructed()).hasSize(2);
        }
        verifyNoInteractions(repository);
    }

    @Test
    void returnsPartialSuccessWhenTheProxyConfigurationIsInvalid() {
        givenSurvey();
        config.setProxy(null);

        try (MockedConstruction<RestTemplate> templates = mockExport(EXPORT_LIST, "header only")) {
            Result result = service.process();

            assertThat(result.getStatus()).isEqualTo(Result.Status.PARTIAL_SUCCESS);
            assertThat(result.getMetaData()).containsEntry("RECORDS_INSERTED", "0").containsEntry("ERROR_COUNT", "1");
            assertThat(templates.constructed()).hasSize(2);
        }
        verifyNoInteractions(repository);
    }

    @Test
    void wrapsAnExportListRequestFailure() {
        givenSurvey();
        ResourceAccessException failure = new ResourceAccessException("survey service unavailable");

        try (MockedConstruction<RestTemplate> templates = mockConstruction(RestTemplate.class,
            (template, context) -> when(template.exchange(eq(EXPORTS_URL), eq(HttpMethod.GET),
                any(HttpEntity.class), eq(String.class), anyMap())).thenThrow(failure))) {
            assertThatThrownBy(service::process).isInstanceOf(IllegalStateException.class)
                .hasCause(failure);
            assertThat(templates.constructed()).hasSize(1);
        }
        verifyNoInteractions(repository);
    }

    private void givenSurvey() {
        when(settings.getSmartSurveySummonsResponseSurveyId()).thenReturn(SURVEY_ID);
        when(settings.getSmartSurveySummonsResponseExportName()).thenReturn("summons");
    }

    private static String row(String id, LocalDate endDate, String satisfaction) {
        return "\"" + id + "\",42,,,,,,," + endDate + ",\"" + satisfaction + "\"";
    }

    private static MockedConstruction<RestTemplate> mockExport(String exports, String download) {
        Map<String, String> variables = Map.of(
            "surveyId", SURVEY_ID, "apiToken", "sample", "apiTokenSecret", "fixture");
        return mockConstruction(RestTemplate.class, (template, context) -> {
            String url = context.getCount() == 1 ? EXPORTS_URL : DOWNLOAD_REQUEST;
            String response = context.getCount() == 1 ? exports : download;
            when(template.exchange(eq(url), eq(HttpMethod.GET), argThat(request ->
                "Basic c2FtcGxlOmZpeHR1cmU=".equals(request.getHeaders().getFirst("Authorization"))),
                eq(String.class), eq(variables))).thenReturn(ResponseEntity.ok(response));
        });
    }
}
