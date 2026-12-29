package uk.gov.hmcts.juror.api.bureau.service;


import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.juror.api.juror.domain.WelshCourtLocationRepository;
import uk.gov.hmcts.juror.api.moj.domain.BulkPrintData;
import uk.gov.hmcts.juror.api.moj.domain.FormAttribute;
import uk.gov.hmcts.juror.api.moj.domain.FormCode;
import uk.gov.hmcts.juror.api.moj.domain.IJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.JurorStatus;
import uk.gov.hmcts.juror.api.moj.exception.MojException;
import uk.gov.hmcts.juror.api.moj.repository.BulkPrintDataRepository;
import uk.gov.hmcts.juror.api.moj.repository.FormAttributeRepository;
import uk.gov.hmcts.juror.api.moj.service.CourtLocationService;
import uk.gov.hmcts.juror.api.moj.service.PrintDataServiceImpl;
import uk.gov.hmcts.juror.api.moj.utils.RepositoryUtils;
import uk.gov.hmcts.juror.api.moj.xerox.LetterBase;
import uk.gov.hmcts.juror.api.moj.xerox.LetterTestUtils;

import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;


@ExtendWith({SpringExtension.class, MockitoExtension.class})
@MockitoSettings(strictness = Strictness.LENIENT)
@SuppressWarnings({"PMD.TooManyMethods", "PMD.ExcessiveImports"})
class PrintDataServiceImplTest {
    private MockedStatic<RepositoryUtils> mockRepositoryUtils;
    @Mock
    private BulkPrintDataRepository bulkPrintDataRepository;
    @Mock
    private CourtLocationService courtLocationService;
    @Mock
    private WelshCourtLocationRepository welshCourtLocationRepository;
    @Mock
    private FormAttribute formAttribute;
    @Mock
    private LetterBase letterBase;
    @Mock
    private JurorStatus jurorStatus;

    @InjectMocks
    private PrintDataServiceImpl printDataService;

    @BeforeEach
    void setStaticMocks() {
        mockRepositoryUtils = mockStatic(RepositoryUtils.class);
        mockRepositoryUtils.when(() -> RepositoryUtils.retrieveFromDatabase(
                eq("FORM_CODE_ENUM"),
                (FormAttributeRepository) any()))
            .thenReturn(formAttribute);
        doReturn(LetterTestUtils.createBureauLocation()).when(courtLocationService)
            .getCourtLocation(PrintDataServiceImpl.BUREAU_LOC_CODE);
        doReturn(LetterTestUtils.createWelshCourtLocation()).when(welshCourtLocationRepository)
            .findByLocCode(any());
    }

    @AfterEach
    void clearStaticMocks() {
        if (mockRepositoryUtils != null) {
            mockRepositoryUtils.close();
        }
    }

    @Test
    void bulkPrintSummonsLetterThrowsWithNullList() {
        assertThatExceptionOfType(MojException.InternalServerError.class).isThrownBy(() ->
            printDataService.bulkPrintSummonsLetter(null));
    }

    @Test
    void bulkPrintSummonsLetterThrowsWithEmptyList() {
        assertThatExceptionOfType(MojException.InternalServerError.class).isThrownBy(() ->
            printDataService.bulkPrintSummonsLetter(new ArrayList<>()));
    }

    @Test
    void bulkPrintSummonsLetterCallsForEachListMember() {
        final LocalDate date = LocalDate.of(2017, Month.FEBRUARY, 6);

        doReturn(IJurorStatus.SUMMONED).when(jurorStatus).getStatus();
        ArrayList<JurorPool> dummyList = new ArrayList<>();
        dummyList.add(LetterTestUtils.createJurorPool(date));
        dummyList.add(LetterTestUtils.createJurorPool(date));
        dummyList.add(LetterTestUtils.createJurorPool(date));
        printDataService.bulkPrintSummonsLetter(dummyList);
        verify(bulkPrintDataRepository, times(3)).save(any());
    }

    @Test
    void bulkPrintSummonsLetterSkipsDisqualifiedListMembers() {
        final LocalDate date = LocalDate.of(2017, Month.FEBRUARY, 6);

        doReturn(IJurorStatus.SUMMONED).when(jurorStatus).getStatus();
        ArrayList<JurorPool> dummyList = new ArrayList<>();
        dummyList.add(LetterTestUtils.createJurorPool(date));
        dummyList.add(LetterTestUtils.createJurorPool(date));
        dummyList.add(LetterTestUtils.createDisqualifiedJurorPool(date));
        printDataService.bulkPrintSummonsLetter(dummyList);
        verify(bulkPrintDataRepository, times(2)).save(any());
    }

    @Test
    void printDeferralLetterThrowsWithNullList() {
        assertThatExceptionOfType(MojException.InternalServerError.class)
            .isThrownBy(() -> printDataService.printDeferralLetter(null));
    }

    @Test
    void printDeferralLetterCallsCommit() {
        final LocalDate date = LocalDate.of(2017, Month.FEBRUARY, 6);

        doReturn(IJurorStatus.SUMMONED).when(jurorStatus).getStatus();
        printDataService.printDeferralLetter(LetterTestUtils.createJurorPool(date));
        verify(bulkPrintDataRepository, times(1)).save(any());
    }

    @Test
    void printDeferralDeniedLetterThrowsWithNullList() {
        assertThatExceptionOfType(MojException.InternalServerError.class)
            .isThrownBy(() -> printDataService.printDeferralDeniedLetter(null));
    }

    @Test
    void printDeferralDeniedLetterCallsCommit() {
        final LocalDate date = LocalDate.of(2017, Month.FEBRUARY, 6);

        doReturn(IJurorStatus.SUMMONED).when(jurorStatus).getStatus();
        printDataService.printDeferralDeniedLetter(LetterTestUtils.createJurorPool(date));
        verify(bulkPrintDataRepository, times(1)).save(any());
    }

    @Test
    void printExcusalDeniedLetterThrowsWithNullList() {
        assertThatExceptionOfType(MojException.InternalServerError.class)
            .isThrownBy(() -> printDataService.printExcusalDeniedLetter(null));
    }

    @Test
    void printExcusalDeniedLetterCallsCommit() {
        final LocalDate date = LocalDate.of(2017, Month.FEBRUARY, 6);

        doReturn(IJurorStatus.SUMMONED).when(jurorStatus).getStatus();
        printDataService.printExcusalDeniedLetter(LetterTestUtils.createJurorPool(date));
        verify(bulkPrintDataRepository, times(1)).save(any());
    }

    @Test
    void printConfrimationLetterThrowsWithNullList() {
        assertThatExceptionOfType(MojException.InternalServerError.class)
            .isThrownBy(() -> printDataService.printConfirmationLetter(null));
    }

    @Test
    void printConfirmationLetterCallsCommit() {
        final LocalDate date = LocalDate.of(2017, Month.FEBRUARY, 6);

        doReturn(IJurorStatus.SUMMONED).when(jurorStatus).getStatus();
        printDataService.printConfirmationLetter(LetterTestUtils.createJurorPool(date));
        verify(bulkPrintDataRepository, times(1)).save(any());
    }

    @Test
    void printPostponeLetterThrowsWithNullList() {
        assertThatExceptionOfType(MojException.InternalServerError.class)
            .isThrownBy(() -> printDataService.printPostponeLetter(null));
    }

    @Test
    @SuppressWarnings("PMD.UnitTestShouldIncludeAssert")
    void printPostponeLetterCallsCommit() {
        final LocalDate date = LocalDate.of(2017, Month.FEBRUARY, 6);

        doReturn(IJurorStatus.SUMMONED).when(jurorStatus).getStatus();
        printDataService.printPostponeLetter(LetterTestUtils.createJurorPool(date));
    }

    @Test
    void printExcusalLetterThrowsWithNullList() {
        assertThatExceptionOfType(MojException.InternalServerError.class)
            .isThrownBy(() -> printDataService.printExcusalLetter(null));
    }

    @Test
    void printExcusalLetterCallsCommit() {
        final LocalDate date = LocalDate.of(2017, Month.FEBRUARY, 6);
        doReturn(IJurorStatus.SUMMONED).when(jurorStatus).getStatus();
        printDataService.printExcusalLetter(LetterTestUtils.createJurorPool(date));
        verify(bulkPrintDataRepository, times(1)).save(any());
    }

    @Test
    void printWithdrawalLetterThrowsWithNullList() {
        assertThatExceptionOfType(MojException.InternalServerError.class)
            .isThrownBy(() -> printDataService.printWithdrawalLetter(null));
    }

    @Test
    void printWithdrawalLetterCallsCommit() {
        final LocalDate date = LocalDate.of(2017, Month.FEBRUARY, 6);
        doReturn(IJurorStatus.SUMMONED).when(jurorStatus).getStatus();
        printDataService.printWithdrawalLetter(LetterTestUtils.createJurorPool(date));
        verify(bulkPrintDataRepository, times(1)).save(any());
    }

    @Test
    void printDbdResponseLetterThrowsWithNullJurorPool() {
        assertThatExceptionOfType(MojException.InternalServerError.class)
            .isThrownBy(() -> printDataService.printDbdResponseLetter(null));
    }

    @Test
    void printDbdResponseLetterCallsCommitWithEnglishResponseFormCode() {
        mockFormAttributeLookup(FormCode.ENG_DBD_RESPONSE);
        doReturn(null).when(welshCourtLocationRepository).findByLocCode(any());

        printDataService.printDbdResponseLetter(LetterTestUtils.createJurorPool(LocalDate.of(2017, Month.FEBRUARY, 6)));

        ArgumentCaptor<BulkPrintData> committedRecord = ArgumentCaptor.forClass(BulkPrintData.class);
        verify(bulkPrintDataRepository).save(committedRecord.capture());

        assertThat(committedRecord.getValue().getFormAttribute()).isEqualTo(formAttribute);
    }

    @Test
    void printDbdResponseLetterCallsCommitWithWelshResponseFormCode() {
        mockFormAttributeLookup(FormCode.BI_DBD_RESPONSE);

        printDataService.printDbdResponseLetter(LetterTestUtils.createJurorPool(LocalDate.of(2017, Month.FEBRUARY, 6)));

        ArgumentCaptor<BulkPrintData> committedRecord = ArgumentCaptor.forClass(BulkPrintData.class);
        verify(bulkPrintDataRepository).save(committedRecord.capture());

        assertThat(committedRecord.getValue().getFormAttribute()).isEqualTo(formAttribute);
    }

    @Test
    void commitDataWritesLetterData() {
        doReturn("test-letter-string").when(letterBase).getLetterString();
        doReturn("123456789").when(letterBase).getJurorNumber();
        doReturn("FORM_CODE_ENUM").when(letterBase).getFormCode();

        printDataService.commitData(letterBase);

        ArgumentCaptor<BulkPrintData> committedRecord = ArgumentCaptor.forClass(BulkPrintData.class);
        verify(bulkPrintDataRepository).save(committedRecord.capture());

        assertThat(committedRecord.getValue().getJurorNo()).isEqualTo("123456789");
        assertThat(committedRecord.getValue().getFormAttribute()).isEqualTo(formAttribute);
        assertThat(committedRecord.getValue().getDetailRec()).isEqualTo("test-letter-string");
        assertThat(committedRecord.getValue().getCreationDate()).isEqualTo(LocalDate.now());

    }

    private void mockFormAttributeLookup(FormCode formCode) {
        mockRepositoryUtils.when(() -> RepositoryUtils.retrieveFromDatabase(
                eq(formCode.getCode()),
                (FormAttributeRepository) any()))
            .thenReturn(formAttribute);
    }

    @Test
    void reprintsTheLatestInformationRequestWithANewHeaderAndKeepsTheExistingPayload() {
        JurorPool pool = LetterTestUtils.createJurorPool(LocalDate.of(2026, 3, 2));
        String details = "01 January 2025   Information requested for the juror";
        BulkPrintData latest = BulkPrintData.builder().jurorNo(pool.getJurorNumber())
            .extractedFlag(true).formAttribute(formAttribute).detailRec(details).build();
        when(bulkPrintDataRepository.findByJurorNoAndFormAttributeFormTypeInOrderByCreationDateDesc(
            pool.getJurorNumber(), List.of("5227", "5227C"))).thenReturn(List.of(latest));

        printDataService.reprintRequestInfoLetter(pool);

        ArgumentCaptor<BulkPrintData> saved = ArgumentCaptor.forClass(BulkPrintData.class);
        verify(bulkPrintDataRepository).save(saved.capture());
        BulkPrintData reprint = saved.getValue();
        assertThat(reprint.getJurorNo()).isEqualTo(pool.getJurorNumber());
        assertThat(reprint.getFormAttribute()).isSameAs(formAttribute);
        assertThat(reprint.getCreationDate()).isEqualTo(LocalDate.now());
        assertThat(reprint.getDetailRec()).startsWith(LetterBase.getDateOfLetter())
            .endsWith("Information requested for the juror");
        assertThat(reprint.isExtractedFlag()).isFalse();
        assertThat(latest.getDetailRec()).isEqualTo(details);
    }

    @Test
    void rejectsAReprintWhenThereIsNoPriorInformationRequest() {
        JurorPool pool = LetterTestUtils.createJurorPool(LocalDate.of(2026, 3, 2));

        assertThatExceptionOfType(MojException.InternalServerError.class)
            .isThrownBy(() -> printDataService.reprintRequestInfoLetter(pool))
            .withMessageContaining("no existing request info letter");
        verify(bulkPrintDataRepository, times(0)).save(any());
    }

    @Test
    void removesOnlyTodaysQueuedLettersWithTheRequestedForms() {
        JurorPool pool = LetterTestUtils.createJurorPool(LocalDate.of(2026, 3, 2));
        List<BulkPrintData> queued = List.of(BulkPrintData.builder().jurorNo(pool.getJurorNumber()).build());
        when(bulkPrintDataRepository.findByJurorNoAndCreationDateAndFormAttributeFormTypeIn(
            pool.getJurorNumber(), LocalDate.now(), List.of(FormCode.ENG_DBD_SUMMONS.getCode())))
            .thenReturn(queued);

        printDataService.removeQueuedLetterForJuror(pool, List.of(FormCode.ENG_DBD_SUMMONS));

        verify(bulkPrintDataRepository).deleteAll(queued);
    }
}
