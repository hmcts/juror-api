package uk.gov.hmcts.juror.api.moj.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import uk.gov.hmcts.juror.api.juror.domain.THistoryCode;
import uk.gov.hmcts.juror.api.moj.controller.response.juror.JurorHistoryResponseDto.JurorHistoryEntryDto;
import uk.gov.hmcts.juror.api.moj.domain.JurorHistory;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class HistoryTemplateServiceImplTest {

    private static final String TEMPLATE = "{other_information} on {other_info_date:dd/MM/yyyy}"
        + "\nReference {other_info_reference}\n{other_information_support}";
    private static final LocalDate DATE = LocalDate.of(2026, 3, 9);
    private static final LocalDateTime CREATED = DATE.atTime(15, 30);

    private final HistoryTemplateServiceImpl service = new HistoryTemplateServiceImpl();

    @Test
    void expandsTheTemplateIntoTemplateLines() {
        JurorHistory history = history(TEMPLATE, false);

        JurorHistoryEntryDto result = service.toJurorHistoryEntryDto(history);

        assertThat(result).usingRecursiveComparison()
            .isEqualTo(entry("Moved on 09/03/2026", "Reference 312", "Example Court"));
    }

    @ParameterizedTest
    @CsvSource({"true, true", "false, false"})
    void returnsLegacyDetailsForMigratedEntriesOrEntriesWithoutATemplate(boolean migrated, boolean hasTemplate) {
        JurorHistory history = history(hasTemplate ? TEMPLATE : null, migrated);

        assertThat(service.toJurorHistoryEntryDto(history)).usingRecursiveComparison()
            .isEqualTo(entry("Moved", "2026-03-09", "312"));
    }

    @Test
    void ignoresAbsentHistoryData() {
        JurorHistory history = history(TEMPLATE, false);
        history.setOtherInformationDate(null);
        history.setOtherInformationSupport(null);

        assertThat(service.toJurorHistoryEntryDto(history)).usingRecursiveComparison()
            .isEqualTo(entry("Moved on ", "Reference 312"));
    }

    private static JurorHistoryEntryDto entry(String... details) {
        return JurorHistoryEntryDto.builder().description("Pool updated").dateCreated(CREATED)
            .username("sample-user").poolNumber("415260301").details(List.of(details)).build();
    }

    private static JurorHistory history(String template, boolean migrated) {
        return JurorHistory.builder().history(THistoryCode.builder().description("Pool updated")
            .template(template).build()).migrated(migrated).dateCreated(CREATED)
            .createdBy("sample-user").poolNumber("415260301")
            .otherInformation("Moved").otherInformationDate(DATE)
            .otherInformationRef("312").otherInformationSupport("Example Court").build();
    }
}
