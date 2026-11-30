package uk.gov.hmcts.juror.api.moj.service;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.juror.api.TestUtils;
import uk.gov.hmcts.juror.api.bureau.domain.ExcusalCodeRepository;
import uk.gov.hmcts.juror.api.config.FeatureFlagConfigurationProperties;
import uk.gov.hmcts.juror.api.config.bureau.BureauJwtPayload;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.moj.controller.request.ExcusalDecisionDto;
import uk.gov.hmcts.juror.api.moj.domain.ExcusalCode;
import uk.gov.hmcts.juror.api.moj.domain.ExcusalDecision;
import uk.gov.hmcts.juror.api.moj.domain.FormCode;
import uk.gov.hmcts.juror.api.moj.domain.Juror;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.JurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.PoolRequest;
import uk.gov.hmcts.juror.api.moj.enumeration.CommunicationChannel;
import uk.gov.hmcts.juror.api.moj.enumeration.ExcusalCodeEnum;
import uk.gov.hmcts.juror.api.moj.enumeration.ReplyMethod;
import uk.gov.hmcts.juror.api.moj.exception.ExcusalResponseException;
import uk.gov.hmcts.juror.api.moj.exception.MojException;
import uk.gov.hmcts.juror.api.moj.repository.JurorHistoryRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorPoolRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorStatusRepository;
import uk.gov.hmcts.juror.api.moj.service.summonsmanagement.JurorResponseService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static uk.gov.hmcts.juror.api.config.FeatureFlagConfigurationProperties.DIGITAL_BY_DEFAULT_FEATURE_FLAG;

@SuppressWarnings({"PMD.TooManyMethods", "PMD.ExcessiveImports"})
@ExtendWith({SpringExtension.class, MockitoExtension.class})
@MockitoSettings(strictness = Strictness.LENIENT)
class ExcusalResponseServiceImplTest {

    private static final String JUROR_NUMBER = "123456789";
    private static final String JUROR_NUMBER2 = "987654321";
    @Mock
    private ExcusalCodeRepository excusalCodeRepository;
    @Mock
    private JurorRepository jurorRepository;
    @Mock
    private JurorHistoryService jurorHistoryService;
    @Mock
    private JurorPoolRepository jurorPoolRepository;
    @Mock
    private JurorStatusRepository jurorStatusRepository;
    @Mock
    private JurorHistoryRepository jurorHistoryRepository;
    @Mock
    private PrintDataService printDataService;
    @Mock
    private JurorPoolService jurorPoolService;
    @Mock
    private JurorResponseService jurorResponseService;

    @Mock
    private JurorRecordService jurorRecordService;
    @Mock
    private EmailDataService emailDataService;
    @Mock
    private FeatureFlagConfigurationProperties featureFlags;

    @InjectMocks
    private ExcusalResponseServiceImpl excusalResponseService;

    @BeforeEach
    void setUpMocks() {
        List<ExcusalCode> excusalCodes = new ArrayList<>();
        ExcusalCode excusalCodeEntity = new ExcusalCode("A", "MOVED FROM AREA", false, true, false, false);
        excusalCodes.add(excusalCodeEntity);
        ExcusalCode excusalCodeEntity1 = new ExcusalCode("D", "DECEASED", false, true, false, false);
        excusalCodes.add(excusalCodeEntity1);
        Mockito.when(excusalCodeRepository.findAll()).thenReturn(excusalCodes);

        JurorPool jurorPool400 = createTestJurorPool("400", "123456789");
        Mockito.doReturn(jurorPool400)
            .when(jurorPoolService).getJurorPoolFromUser("123456789");
        JurorPool jurorPool415 = createTestJurorPool("415", "987654321");
        Mockito.doReturn(jurorPool415)
            .when(jurorPoolService).getJurorPoolFromUser("987654321");

        Mockito.doReturn(Optional.of(createJurorStatus(1))).when(jurorStatusRepository).findById(1);
        Mockito.doReturn(Optional.of(createJurorStatus(2))).when(jurorStatusRepository).findById(2);
        Mockito.doReturn(Optional.of(createJurorStatus(5))).when(jurorStatusRepository).findById(5);

        Mockito.doNothing().when(printDataService).printExcusalDeniedLetter(any());
        Mockito.doReturn(false).when(featureFlags).isEnabled(any());

        Mockito.doReturn(null).when(jurorHistoryRepository).save(any());
    }

    @AfterEach
    void afterEach() {
        TestUtils.afterAll();
    }

    @Test
    void testRefuseExcusalRequestHappyPathPaperResponseBureauUserBureauOwner() {
        TestUtils.mockBureauUser();
        String jurorNumber = "123456789";
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, jurorNumber);

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());

        verifyHappyRefuseJurorPoolPath(2, true);
        verifyHappyExcusalDeniedLetter();
    }

    @Test
    void testRefuseExcusalRequestHappyPathPaperResponseCourtUserCourtOwner() {
        String jurorNumber = "987654321";
        TestUtils.mockCourtUser("415");
        BureauJwtPayload courtPayload = TestUtils.createJwt("415", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();

        excusalResponseService.respondToExcusalRequest(courtPayload, excusalDecisionDto, jurorNumber);

        verify(jurorPoolService, times(1))
            .getJurorPoolFromUser(jurorNumber);

        verifyHappyRefuseJurorPoolPath(2, false);

        verify(printDataService, times(0))
            .printExcusalDeniedLetter(any());
    }

    @Test
    void testGrantExcusalRequestHappyPathPaperResponseBureauUserBureauOwner() {

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);

        JurorPool jurorPool = new JurorPool();
        jurorPool.setOwner("400");
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR_NUMBER);
        jurorPool.setJuror(new Juror());
        PoolRequest poolRequest = new PoolRequest();
        poolRequest.setPoolNumber("987654321");
        jurorPool.setPool(new PoolRequest());

        Mockito.doReturn(jurorPool).when(jurorPoolService)
            .getJurorPoolFromUser(JUROR_NUMBER);

        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");
        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());

        verify(jurorResponseService, times(1)).setResponseProcessingStatusToClosed(JUROR_NUMBER);
        verifyHappyGrantJurorPoolPath();
        verifyHappyExcusalLetter(jurorPool, excusalDecisionDto);
    }

    @Test
    void testGrantExcusalRequestHappyPathPaperResponseCourtUserCourtOwner() {
        TestUtils.mockCourtUser("415");
        final BureauJwtPayload courtPayload = TestUtils.createJwt("415", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);

        excusalResponseService.respondToExcusalRequest(courtPayload, excusalDecisionDto, JUROR_NUMBER2);

        verify(jurorPoolService, times(1))
            .getJurorPoolFromUser(any());

        verify(jurorResponseService, times(1)).setResponseProcessingStatusToClosed(JUROR_NUMBER2);
        verifyHappyGrantJurorPoolPathNoLetter(); // court users don't automatically send letters
    }

    @Test
    void testRefuseExcusalRequestHappyPathDigitalResponseBureauUserBureauOwner() {
        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setReplyMethod(ReplyMethod.DIGITAL);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());

        verifyHappyRefuseJurorPoolPath(2, true);
        verifyHappyExcusalDeniedLetter();
    }

    @Test
    void testRefuseExcusalRequestHappyPathDigitalResponseCourtUserCourtOwner() {
        TestUtils.mockCourtUser("415");
        final BureauJwtPayload courtPayload = TestUtils.createJwt("415", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setReplyMethod(ReplyMethod.DIGITAL);

        excusalResponseService.respondToExcusalRequest(courtPayload, excusalDecisionDto, JUROR_NUMBER2);

        verify(jurorPoolService, times(1))
            .getJurorPoolFromUser(any());

        verifyHappyRefuseJurorPoolPath(2, false);
        verify(printDataService, times(0))
            .printExcusalDeniedLetter(any());
    }

    @Test
    void testGrantExcusalRequestHappyPathDigitalResponseBureauUserBureauOwner() {
        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setReplyMethod(ReplyMethod.DIGITAL);
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);

        JurorPool jurorPool = new JurorPool();
        jurorPool.setOwner("400");
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR_NUMBER);
        jurorPool.setJuror(new Juror());
        PoolRequest poolRequest = new PoolRequest();
        poolRequest.setPoolNumber("987654321");
        jurorPool.setPool(new PoolRequest());

        Mockito.doReturn(jurorPool).when(jurorPoolService)
            .getJurorPoolFromUser(JUROR_NUMBER);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());

        verify(jurorResponseService, times(1)).setResponseProcessingStatusToClosed(JUROR_NUMBER);
        verifyHappyGrantJurorPoolPath();
        verifyHappyExcusalLetter(jurorPool, excusalDecisionDto);
    }

    @Test
    void testGrantExcusalRequestHappyPathDigitalResponseCourtUserCourtOwner() {
        TestUtils.mockCourtUser("415");
        final BureauJwtPayload courtPayload = TestUtils.createJwt("415", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setReplyMethod(ReplyMethod.DIGITAL);
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);

        excusalResponseService.respondToExcusalRequest(courtPayload, excusalDecisionDto, JUROR_NUMBER2);

        verify(jurorPoolService, times(1))
            .getJurorPoolFromUser(any());

        verify(jurorResponseService, times(1)).setResponseProcessingStatusToClosed(JUROR_NUMBER2);
        verifyHappyGrantJurorPoolPathNoLetter(); // court users don't automatically send letters
    }

    @Test
    void testGrantExcusalRequestHappyPathExcusalCodeDeceased() {
        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);
        excusalDecisionDto.setExcusalReasonCode(ExcusalCodeEnum.D.getCode());

        JurorPool jurorPool = new JurorPool();
        jurorPool.setOwner("400");
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR_NUMBER);
        jurorPool.setJuror(new Juror());
        PoolRequest poolRequest = new PoolRequest();
        poolRequest.setPoolNumber("987654321");
        jurorPool.setPool(new PoolRequest());

        Mockito.doReturn(jurorPool).when(jurorPoolService)
            .getJurorPoolFromUser(JUROR_NUMBER);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());
        verifyHappyGrantJurorPoolPathNoLetter(); // deceased jurors don't get letters
        verifyHappyExcusalLetter(jurorPool, excusalDecisionDto);
    }

    @Test
    void testExcusalRequestPaperResponseBureauUserCourtOwner() {
        TestUtils.mockBureauUser();
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();

        Assertions.assertThatExceptionOfType(MojException.Forbidden.class)
            .isThrownBy(() -> excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto,
                JUROR_NUMBER2));

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());

        verifyFailedInitialChecksPath();
    }

    @Test
    void testExcusalRequestPaperResponseCourtUserBureauOwner() {
        TestUtils.mockCourtUser("415");
        BureauJwtPayload courtPayload = TestUtils.createJwt("415", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();

        Assertions.assertThatExceptionOfType(MojException.Forbidden.class)
            .isThrownBy(() -> excusalResponseService.respondToExcusalRequest(courtPayload, excusalDecisionDto,
                JUROR_NUMBER));

        verify(jurorPoolService, times(1))
            .getJurorPoolFromUser(any());

        verifyFailedInitialChecksPath();
    }

    @Test
    void testExcusalRequestPaperResponseAlreadyClosed() {
        final ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);


        JurorPool jurorPool = new JurorPool();
        jurorPool.setOwner("400");
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR_NUMBER);
        jurorPool.setJuror(new Juror());
        PoolRequest poolRequest = new PoolRequest();
        poolRequest.setPoolNumber("987654321");
        jurorPool.setPool(new PoolRequest());

        Mockito.doReturn(jurorPool).when(jurorPoolService)
            .getJurorPoolFromUser(JUROR_NUMBER);

        TestUtils.mockBureauUser();
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");
        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());

        verifyHappyExcusalLetter(jurorPool, excusalDecisionDto);
    }

    @Test
    void testExcusalRequestDigitalResponseAlreadyClosed() {
        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setReplyMethod(ReplyMethod.DIGITAL);
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);

        JurorPool jurorPool = new JurorPool();
        jurorPool.setOwner("400");
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR_NUMBER);
        jurorPool.setJuror(new Juror());
        PoolRequest poolRequest = new PoolRequest();
        poolRequest.setPoolNumber("987654321");
        jurorPool.setPool(new PoolRequest());

        Mockito.doReturn(jurorPool).when(jurorPoolService)
            .getJurorPoolFromUser(JUROR_NUMBER);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());
        verifyHappyExcusalLetter(jurorPool, excusalDecisionDto);
    }

    @Test
    void testExcusalRequestInvalidExcusalCode() {
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setExcusalReasonCode("E");

        Assertions.assertThatExceptionOfType(ExcusalResponseException.InvalidExcusalCode.class)
            .isThrownBy(() -> excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto,
                JUROR_NUMBER));

        verify(jurorPoolRepository, never())
            .findByJurorJurorNumberAndIsActiveOrderByPoolReturnDateDesc(any(), Mockito.anyBoolean());

        verifyFailedInitialChecksPath();
    }

    @Test
    void testExcusalRequestUnableToRetrieveValidExcusalCodeList() {
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        List<ExcusalCode> emptyList = Collections.emptyList();
        Mockito.when(excusalCodeRepository.findAll()).thenReturn(emptyList);

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();

        Assertions.assertThatExceptionOfType(ExcusalResponseException.UnableToRetrieveExcusalCodeList.class)
            .isThrownBy(() -> excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto,
                JUROR_NUMBER));

        verify(jurorPoolRepository, never())
            .findByJurorJurorNumberAndIsActiveOrderByPoolReturnDateDesc(any(), Mockito.anyBoolean());

        verifyFailedInitialChecksPath();
    }

    @Test
    void testExcusalRequestNoJurorRecord() {
        String jurorNumber = "111111111";
        TestUtils.mockBureauUser();
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        doThrow(MojException.NotFound.class).when(jurorPoolService)
            .getJurorPoolFromUser(jurorNumber);

        Assertions.assertThatExceptionOfType(MojException.NotFound.class)
            .isThrownBy(() -> excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, jurorNumber));

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());

        verifyFailedInitialChecksPath();
    }

    @Test
    void testExcusalRequestPaperResponseDoesNotExist() {
        TestUtils.mockBureauUser();
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setExcusalReasonCode("A");

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());

    }

    @Test
    void testExcusalRequestWithoutResponseGrantBureauUserBureauOwner() {
        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        final ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequestNoResponse(ExcusalDecision.GRANT);

        JurorPool jurorPool = new JurorPool();
        jurorPool.setOwner("400");
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR_NUMBER);
        jurorPool.setJuror(new Juror());
        PoolRequest poolRequest = new PoolRequest();
        poolRequest.setPoolNumber("987654321");
        jurorPool.setPool(new PoolRequest());

        Mockito.doReturn(jurorPool).when(jurorPoolService)
            .getJurorPoolFromUser(JUROR_NUMBER);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());

        verifyHappyGrantJurorPoolPath();
        verifyHappyExcusalLetter(jurorPool, excusalDecisionDto);
    }

    @Test
    void testExcusalRequestWithoutResponseRefuseBureauUserBureauOwner() {
        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        final ExcusalDecisionDto excusalDecisionDto =
            createTestExcusalDecisionRequestNoResponse(ExcusalDecision.REFUSE);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());

        verifyHappyRefuseJurorPoolPath(2, true);
        verifyHappyExcusalDeniedLetter();
    }

    @Test
    void testExcusalRequestWithoutResponseGrantCourtUserCourtOwner() {
        TestUtils.mockCourtUser("415");
        final BureauJwtPayload payload = TestUtils.createJwt("415", "SOME_USER");

        final ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequestNoResponse(ExcusalDecision.GRANT);

        JurorPool jurorPool = new JurorPool();
        jurorPool.setOwner("415");
        Juror juror = new Juror();
        juror.setJurorNumber(JUROR_NUMBER);
        jurorPool.setJuror(new Juror());
        PoolRequest poolRequest = new PoolRequest();
        poolRequest.setPoolNumber("987654321");
        jurorPool.setPool(new PoolRequest());

        Mockito.doReturn(jurorPool).when(jurorPoolService)
            .getJurorPoolFromUser(JUROR_NUMBER);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorPoolService, times(1))
            .getJurorPoolFromUser(any());

        verifyHappyGrantJurorPoolPathNoLetter(); // court users don't automatically send letters
    }

    @Test
    void testExcusalRequestWithoutResponseRefuseCourtUserCourtOwner() {
        TestUtils.mockCourtUser("415");
        final BureauJwtPayload payload = TestUtils.createJwt("415", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequestNoResponse(ExcusalDecision.REFUSE);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER2);

        verify(jurorPoolService, times(1))
            .getJurorPoolFromUser(any());

        verifyHappyRefuseJurorPoolPath(2, false);
        verify(printDataService, times(0))
            .printExcusalDeniedLetter(any());
    }

    @Test
    void testExcusalRequestWithoutResponseGrantBureauUserCourtOwner() {
        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequestNoResponse(ExcusalDecision.GRANT);

        Assertions.assertThatExceptionOfType(MojException.Forbidden.class)
            .isThrownBy(() ->
                excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER2));

        verify(jurorPoolService, times(1)).getJurorPoolFromUser(any());

        verifyFailedInitialChecksPath();
    }

    @Test
    void testExcusalRequestWithoutResponseGrantCourtUserBureauOwner() {
        TestUtils.mockCourtUser("415");
        final BureauJwtPayload payload = TestUtils.createJwt("415", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequestNoResponse(ExcusalDecision.GRANT);

        Assertions.assertThatExceptionOfType(MojException.Forbidden.class)
            .isThrownBy(() ->
                excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER));

        verify(jurorPoolService, times(1))
            .getJurorPoolFromUser(any());

        verifyFailedInitialChecksPath();
    }

    @Test
    void testRefuseExcusalRequestUseSummonsAddressTrueBureauUser() {
        TestUtils.mockBureauUser();
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setUseSummonsAddress(true);

        JurorPool jurorPool = createTestJurorPool("400", JUROR_NUMBER);
        Mockito.doReturn(jurorPool).when(jurorPoolService).getJurorPoolFromUser(JUROR_NUMBER);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorRecordService, times(1)).updateJurorAddressFromResponse(jurorPool);
        verifyHappyRefuseJurorPoolPath(2, true);
        verifyHappyExcusalDeniedLetter();
    }

    @Test
    void testGrantExcusalRequestUseSummonsAddressTrueBureauUser() {
        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);
        excusalDecisionDto.setUseSummonsAddress(true);

        JurorPool jurorPool = createTestJurorPool("400", JUROR_NUMBER);
        Mockito.doReturn(jurorPool).when(jurorPoolService).getJurorPoolFromUser(JUROR_NUMBER);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorRecordService, times(1)).updateJurorAddressFromResponse(jurorPool);
        verify(jurorResponseService, times(1)).setResponseProcessingStatusToClosed(JUROR_NUMBER);
        verifyHappyGrantJurorPoolPath();
        verifyHappyExcusalLetter(jurorPool, excusalDecisionDto);
    }

    @Test
    void testRefuseExcusalRequestUseSummonsAddressTrueCourtUser() {
        TestUtils.mockCourtUser("415");
        BureauJwtPayload payload = TestUtils.createJwt("415", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setUseSummonsAddress(true);

        JurorPool jurorPool = createTestJurorPool("415", JUROR_NUMBER2);
        Mockito.doReturn(jurorPool).when(jurorPoolService).getJurorPoolFromUser(JUROR_NUMBER2);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER2);

        verify(jurorRecordService, times(1)).updateJurorAddressFromResponse(jurorPool);
        verifyHappyRefuseJurorPoolPath(2, false);
        verify(printDataService, times(0)).printExcusalDeniedLetter(any());
    }

    @Test
    void testGrantExcusalRequestUseSummonsAddressTrueCourtUser() {
        TestUtils.mockCourtUser("415");
        final BureauJwtPayload payload = TestUtils.createJwt("415", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);
        excusalDecisionDto.setUseSummonsAddress(true);

        JurorPool jurorPool = createTestJurorPool("415", JUROR_NUMBER2);
        Mockito.doReturn(jurorPool).when(jurorPoolService).getJurorPoolFromUser(JUROR_NUMBER2);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER2);

        verify(jurorRecordService, times(1)).updateJurorAddressFromResponse(jurorPool);
        verify(jurorResponseService, times(1)).setResponseProcessingStatusToClosed(JUROR_NUMBER2);
        verifyHappyGrantJurorPoolPathNoLetter();
    }

    @Test
    void testRefuseExcusalRequestUseSummonsAddressFalseDoesNotUpdateAddress() {
        TestUtils.mockBureauUser();
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setUseSummonsAddress(false);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorRecordService, never()).updateJurorAddressFromResponse(any());
        verifyHappyRefuseJurorPoolPath(2, true);
        verifyHappyExcusalDeniedLetter();
    }

    @Test
    void testGrantExcusalRequestUseSummonsAddressFalseDoesNotUpdateAddress() {
        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);
        excusalDecisionDto.setUseSummonsAddress(false);

        JurorPool jurorPool = createTestJurorPool("400", JUROR_NUMBER);
        Mockito.doReturn(jurorPool).when(jurorPoolService).getJurorPoolFromUser(JUROR_NUMBER);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorRecordService, never()).updateJurorAddressFromResponse(any());
        verify(jurorResponseService, times(1)).setResponseProcessingStatusToClosed(JUROR_NUMBER);
        verifyHappyGrantJurorPoolPath();
        verifyHappyExcusalLetter(jurorPool, excusalDecisionDto);
    }

    @Test
    void testRefuseExcusalRequestUseSummonsAddressNullDoesNotUpdateAddress() {
        TestUtils.mockBureauUser();
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        // createTestExcusalDecisionRequest does not set useSummonsAddress, so it defaults to null
        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorRecordService, never()).updateJurorAddressFromResponse(any());
        verifyHappyRefuseJurorPoolPath(2, true);
        verifyHappyExcusalDeniedLetter();
    }

    @Test
    void testGrantExcusalRequestUseSummonsAddressNullDoesNotUpdateAddress() {
        TestUtils.mockBureauUser();
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);
        // useSummonsAddress intentionally not set — remains null

        JurorPool jurorPool = createTestJurorPool("400", JUROR_NUMBER);
        Mockito.doReturn(jurorPool).when(jurorPoolService).getJurorPoolFromUser(JUROR_NUMBER);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorRecordService, never()).updateJurorAddressFromResponse(any());
        verify(jurorResponseService, times(1)).setResponseProcessingStatusToClosed(JUROR_NUMBER);
        verifyHappyGrantJurorPoolPath();
        verifyHappyExcusalLetter(jurorPool, excusalDecisionDto);
    }

    @Test
    void testExcusalRequestUseSummonsAddressTrueFailsOwnershipCheckDoesNotUpdateAddress() {
        TestUtils.mockBureauUser();
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setUseSummonsAddress(true);

        // JUROR_NUMBER2 is owned by 415, not 400 — ownership check will throw
        Assertions.assertThatExceptionOfType(MojException.Forbidden.class)
            .isThrownBy(() -> excusalResponseService.respondToExcusalRequest(
                payload, excusalDecisionDto, JUROR_NUMBER2));

        verify(jurorRecordService, never()).updateJurorAddressFromResponse(any());
        verifyFailedInitialChecksPath();
    }

    @Test
    void testGrantExcusalRequestDigitalByDefaultQueuesEmail() {
        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        ExcusalDecisionDto excusalDecisionDto = createTestExcusalDecisionRequest();
        excusalDecisionDto.setReplyMethod(ReplyMethod.DIGITAL);
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.GRANT);

        JurorPool jurorPool = createTestJurorPool("400", JUROR_NUMBER);
        jurorPool.getJuror().setDigitalByDefault(true);
        jurorPool.getJuror().setDbdPreference(ReplyMethod.DIGITAL.getDescription());
        jurorPool.getCourt().setDigitalByDefault(true);

        Mockito.doReturn(true).when(featureFlags).isEnabled(DIGITAL_BY_DEFAULT_FEATURE_FLAG);
        Mockito.doReturn(jurorPool).when(jurorPoolService).getJurorPoolFromUser(JUROR_NUMBER);

        excusalResponseService.respondToExcusalRequest(payload, excusalDecisionDto, JUROR_NUMBER);

        verify(jurorResponseService, times(1)).setResponseProcessingStatusToClosed(JUROR_NUMBER);
        verify(jurorPoolRepository, times(1)).save(any());
        verify(jurorHistoryRepository, times(1)).save(any());

        verify(printDataService, times(1)).removeQueuedLetterForJuror(jurorPool, List.of(FormCode.ENG_EXCUSAL,
            FormCode.BI_EXCUSAL));
        verify(emailDataService, times(1)).emailExcusalGrantedLetter(jurorPool);
        verify(printDataService, never()).printExcusalLetter(any());
        verify(jurorHistoryService, never()).createExcusedLetter(any(), eq(CommunicationChannel.LETTER));
    }

    @Test
    void refuseDigitalExcusalAppliesPaperFallbackBeforeSavingAndQueuingLetter() {
        TestUtils.mockBureauUser();
        final BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");
        ExcusalDecisionDto decision = createTestExcusalDecisionRequest();
        decision.setReplyMethod(ReplyMethod.DIGITAL);
        JurorPool jurorPool = createTestJurorPool("400", JUROR_NUMBER);
        jurorPool.getJuror().setDigitalByDefault(true);
        jurorPool.getJuror().setDbdPreference("Digital");
        jurorPool.getCourt().setDigitalByDefault(true);
        Mockito.doReturn(true).when(featureFlags).isEnabled(DIGITAL_BY_DEFAULT_FEATURE_FLAG);
        Mockito.doReturn(jurorPool).when(jurorPoolService).getJurorPoolFromUser(JUROR_NUMBER);
        Mockito.doAnswer(invocation -> {
            jurorPool.getJuror().setDbdPreference("Paper");
            return null;
        }).when(jurorResponseService).applyPaperCommunicationFallback(jurorPool);

        excusalResponseService.respondToExcusalRequest(payload, decision, JUROR_NUMBER);

        InOrder order = Mockito.inOrder(jurorResponseService, jurorRepository, printDataService);
        order.verify(jurorResponseService).applyPaperCommunicationFallback(jurorPool);
        order.verify(jurorRepository).save(jurorPool.getJuror());
        order.verify(printDataService).printExcusalDeniedLetter(jurorPool);
        verify(emailDataService, never()).emailExcusalDeniedLetter(any(), any());
        verify(jurorResponseService, never()).setResponseProcessingStatusToClosed(any());
    }

    @Test
    void refusePaperExcusalDoesNotApplyDigitalFallback() {
        TestUtils.mockBureauUser();
        BureauJwtPayload payload = TestUtils.createJwt("400", "SOME_USER");

        excusalResponseService.respondToExcusalRequest(payload, createTestExcusalDecisionRequest(), JUROR_NUMBER);

        verify(jurorResponseService, never()).applyPaperCommunicationFallback(any(JurorPool.class));
        verify(printDataService).printExcusalDeniedLetter(any());
    }

    private void verifyHappyRefuseJurorPoolPath(int jurorHistoryRepositoryTimes, boolean shouldCreateNonExcusedLetter) {
        verify(jurorPoolRepository, times(1)).save(any());
        verify(jurorHistoryRepository, times(jurorHistoryRepositoryTimes)).save(any());
        if (shouldCreateNonExcusedLetter) {
            verify(jurorHistoryService).createNonExcusedLetterHistory(any(), eq("Refused Excusal"),
                                                              eq(CommunicationChannel.LETTER));
        } else {
            verify(jurorHistoryService, never()).createNonExcusedLetterHistory(any(), any(),any());
        }
    }

    private void verifyHappyGrantJurorPoolPath() {
        verify(jurorPoolRepository, times(1)).save(any());
        verify(jurorHistoryRepository, times(1)).save(any());
        verify(jurorHistoryService).createExcusedLetter(any(), eq(CommunicationChannel.LETTER));
    }

    private void verifyHappyGrantJurorPoolPathNoLetter() {
        verify(jurorPoolRepository, times(1)).save(any());
        verify(jurorHistoryRepository, times(1)).save(any());
        verify(printDataService, never()).printExcusalLetter(any());
    }


    private void verifyHappyExcusalDeniedLetter() {
        verify(printDataService, times(1))
            .printExcusalDeniedLetter(any());
    }

    private void verifyHappyExcusalLetter(JurorPool jurorPool,
                                          ExcusalDecisionDto excusalDecisionDto) {
        if (ExcusalCodeEnum.D.getCode().equals(excusalDecisionDto.getExcusalReasonCode())) {
            verify(printDataService, never())
                .printExcusalLetter(jurorPool);
        } else {
            verify(printDataService, times(1))
                .printExcusalLetter(jurorPool);
        }
        verify(printDataService, never())
            .printExcusalDeniedLetter(any());
    }

    private void verifyFailedInitialChecksPath() {
        verify(jurorResponseService, never()).setResponseProcessingStatusToClosed(any());
        verify(jurorPoolRepository, never()).save(any());
        verify(jurorHistoryRepository, never()).save(any());
        verify(printDataService, never()).printExcusalDeniedLetter(any());
    }

    private ExcusalDecisionDto createTestExcusalDecisionRequest() {
        ExcusalDecisionDto excusalDecisionDto = new ExcusalDecisionDto();
        excusalDecisionDto.setExcusalReasonCode("A");
        excusalDecisionDto.setExcusalDecision(ExcusalDecision.REFUSE);
        excusalDecisionDto.setReplyMethod(ReplyMethod.PAPER);
        return excusalDecisionDto;
    }

    private ExcusalDecisionDto createTestExcusalDecisionRequestNoResponse(ExcusalDecision decision) {
        ExcusalDecisionDto excusalDecisionDto = new ExcusalDecisionDto();
        excusalDecisionDto.setExcusalReasonCode("A");
        excusalDecisionDto.setExcusalDecision(decision);
        return excusalDecisionDto;
    }

    private JurorPool createTestJurorPool(String owner, String jurorNumber) {
        CourtLocation courtLocation = new CourtLocation();
        courtLocation.setLocCourtName("CHESTER");
        courtLocation.setLocCode("415");

        PoolRequest poolRequest = new PoolRequest();
        poolRequest.setPoolNumber("415230101");
        poolRequest.setCourtLocation(courtLocation);

        Juror juror = new Juror();
        juror.setJurorNumber(jurorNumber);
        juror.setFirstName("juror1");
        juror.setLastName("juror1L");
        juror.setPostcode("M24 4GT");

        JurorStatus jurorStatus = new JurorStatus();
        jurorStatus.setStatus(1);
        jurorStatus.setStatusDesc("Responded");
        jurorStatus.setActive(true);

        JurorPool jurorPool = new JurorPool();
        jurorPool.setOwner(owner);
        jurorPool.setStatus(jurorStatus);
        jurorPool.setPool(poolRequest);

        juror.setAssociatedPools(Set.of(jurorPool));
        jurorPool.setJuror(juror);

        return jurorPool;
    }

    private JurorStatus createJurorStatus(int statusCode) {
        JurorStatus jurorStatus = new JurorStatus();
        jurorStatus.setStatus(statusCode);
        return jurorStatus;
    }
}
