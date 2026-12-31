package uk.gov.hmcts.juror.api.moj.service;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.moj.domain.CoronerPool;
import uk.gov.hmcts.juror.api.moj.repository.CoronerPoolRepository;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GenerateCoronerPoolNumberServiceImplTest {

    @Mock
    private CoronerPoolRepository repository;
    @InjectMocks
    private GenerateCoronerPoolNumberServiceImpl service;

    @ParameterizedTest
    @CsvSource({
        "2026-01-05,, 926010001",
        "2026-01-05, 925120171, 926010001",
        "2026-10-03, 926090019, 926100001",
        "2026-10-03, 926100009, 926100010",
        "2026-10-03, 926109998, 926109999"
    })
    void startsOrIncrementsTheSequenceForTheCurrentMonth(LocalDate today, String previous, String expected) {
        givenLatestPool(previous);

        try (MockedStatic<LocalDate> dates = mockStatic(LocalDate.class, CALLS_REAL_METHODS)) {
            dates.when(LocalDate::now).thenReturn(today);

            assertThat(service.generateCoronerPoolNumber()).isEqualTo(expected);
        }
    }

    @ParameterizedTest
    @CsvSource("2026-10-03, 926109999")
    void rejectsASequenceThatCannotFitInFourDigits(LocalDate today, String previous) {
        givenLatestPool(previous);

        try (MockedStatic<LocalDate> dates = mockStatic(LocalDate.class, CALLS_REAL_METHODS)) {
            dates.when(LocalDate::now).thenReturn(today);

            assertThatIllegalArgumentException().isThrownBy(service::generateCoronerPoolNumber)
                .withMessage("Integer value to be converted must be between 1 and 9999 (inclusive)");
        }
    }

    private void givenLatestPool(String poolNumber) {
        when(repository.findFirstByOrderByPoolNumberDesc())
            .thenReturn(Optional.ofNullable(poolNumber).map(number -> {
                CoronerPool pool = new CoronerPool();
                pool.setPoolNumber(number);
                return pool;
            }));
    }
}
