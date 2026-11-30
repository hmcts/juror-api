package uk.gov.hmcts.juror.api.moj.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.juror.api.bureau.domain.ExcusalCodeRepository;
import uk.gov.hmcts.juror.api.config.FeatureFlagConfigurationProperties;
import uk.gov.hmcts.juror.api.config.bureau.BureauJwtPayload;
import uk.gov.hmcts.juror.api.moj.controller.request.ExcusalDecisionDto;
import uk.gov.hmcts.juror.api.moj.domain.ExcusalDecision;
import uk.gov.hmcts.juror.api.moj.domain.FormCode;
import uk.gov.hmcts.juror.api.moj.domain.IJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.Juror;
import uk.gov.hmcts.juror.api.moj.domain.JurorHistory;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.JurorStatus;
import uk.gov.hmcts.juror.api.moj.enumeration.CommunicationChannel;
import uk.gov.hmcts.juror.api.moj.enumeration.ExcusalCodeEnum;
import uk.gov.hmcts.juror.api.moj.enumeration.HistoryCodeMod;
import uk.gov.hmcts.juror.api.moj.enumeration.ReplyMethod;
import uk.gov.hmcts.juror.api.moj.exception.ExcusalResponseException;
import uk.gov.hmcts.juror.api.moj.repository.JurorHistoryRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorPoolRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorStatusRepository;
import uk.gov.hmcts.juror.api.moj.service.summonsmanagement.JurorResponseService;
import uk.gov.hmcts.juror.api.moj.utils.JurorPoolUtils;
import uk.gov.hmcts.juror.api.moj.utils.RepositoryUtils;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static uk.gov.hmcts.juror.api.config.FeatureFlagConfigurationProperties.DIGITAL_BY_DEFAULT_FEATURE_FLAG;

/**
 * Excusal Response service.
 */
@Slf4j
@Service
@RequiredArgsConstructor(onConstructor_ = {@Autowired})
public class ExcusalResponseServiceImpl implements ExcusalResponseService {

    private final ExcusalCodeRepository excusalCodeRepository;
    private final JurorRepository jurorRepository;
    private final JurorPoolRepository jurorPoolRepository;
    private final JurorStatusRepository jurorStatusRepository;
    private final JurorHistoryRepository jurorHistoryRepository;
    private final PrintDataService printDataService;
    private final JurorHistoryService jurorHistoryService;
    private final JurorPoolService jurorPoolService;
    private final JurorResponseService jurorResponseService;
    private final JurorRecordService jurorRecordService;
    private final EmailDataService emailDataService;
    private final FeatureFlagConfigurationProperties featureFlags;





    @Override
    @Transactional
    public void respondToExcusalRequest(BureauJwtPayload payload,
                                        ExcusalDecisionDto excusalDecisionDto,
                                        String jurorNumber) {

        final String login = payload.getLogin();
        final String owner = payload.getOwner();
        log.info("Processing excusal request for Juror {}, by user {}", jurorNumber, login);

        checkExcusalCodeIsValid(excusalDecisionDto.getExcusalReasonCode());
        JurorPool jurorPool = jurorPoolService.getJurorPoolFromUser(jurorNumber);
        JurorPoolUtils.checkOwnershipForCurrentUser(jurorPool, owner);

        if (Boolean.TRUE.equals(excusalDecisionDto.getUseSummonsAddress())) {
            jurorRecordService.updateJurorAddressFromResponse(jurorPool);
        }

        if (excusalDecisionDto.getExcusalDecision() == ExcusalDecision.GRANT) {
            jurorResponseService.setResponseProcessingStatusToClosed(jurorNumber);
            grantExcusalForJuror(payload, excusalDecisionDto, jurorPool);
            if (!ExcusalCodeEnum.D.getCode().equals(excusalDecisionDto.getExcusalReasonCode())
                && SecurityUtil.BUREAU_OWNER.equals(owner)) {
                sendExcusalLetter(jurorPool, jurorNumber);
            }
        } else {
            if (excusalDecisionDto.getReplyMethod() == ReplyMethod.DIGITAL) {
                jurorResponseService.applyPaperCommunicationFallback(jurorPool);
            }
            refuseExcusalForJuror(payload, excusalDecisionDto, jurorPool);
        }
    }

    public void checkExcusalCodeIsValid(String excusalCode) {
        log.info("Checking excusal code {} is valid", excusalCode);

        List<String> excusalCodes = new ArrayList<>();
        // Extract just the excusal code from the ExcusalCodeEntity objects stored in ExcusalCodeRepository
        RepositoryUtils.retrieveAllRecordsFromDatabase(excusalCodeRepository)
            .forEach(excusalCodeEntity -> excusalCodes.add(excusalCodeEntity.getCode()));

        if (excusalCodes.isEmpty()) {
            log.info("Unable to retrieve list of excusal codes from database");
            throw new ExcusalResponseException.UnableToRetrieveExcusalCodeList();
        }

        if (!excusalCodes.contains(excusalCode)) {
            log.info("Excusal code {} is invalid", excusalCode);
            throw new ExcusalResponseException.InvalidExcusalCode(excusalCode);
        }
    }




    private void grantExcusalForJuror(BureauJwtPayload payload, ExcusalDecisionDto excusalDecisionDto,
                                      JurorPool jurorPool) {
        Juror juror = jurorPool.getJuror();

        log.info("Processing officer decision to grant excusal for Juror {}", juror.getJurorNumber());

        juror.setResponded(true);
        juror.setExcusalDate(LocalDate.now());
        juror.setExcusalCode(excusalDecisionDto.getExcusalReasonCode());
        juror.setUserEdtq(payload.getLogin());
        jurorRepository.save(juror);

        jurorPool.setUserEdtq(payload.getLogin());
        jurorPool.setStatus(getPoolStatus(IJurorStatus.EXCUSED));
        jurorPool.setNextDate(null);
        jurorPoolRepository.save(jurorPool);

        JurorHistory jurorHistory = JurorHistory.builder()
            .jurorNumber(jurorPool.getJurorNumber())
            .dateCreated(LocalDateTime.now())
            .historyCode(HistoryCodeMod.EXCUSE_POOL_MEMBER)
            .createdBy(payload.getLogin())
            .poolNumber(jurorPool.getPoolNumber())
            .otherInformation("Add Excuse - " + excusalDecisionDto.getExcusalReasonCode())
            .build();

        jurorHistoryRepository.save(jurorHistory);
    }

    private void refuseExcusalForJuror(BureauJwtPayload payload, ExcusalDecisionDto excusalDecisionDto,
                                       JurorPool jurorPool) {
        Juror juror = jurorPool.getJuror();
        log.info("Processing officer decision to refuse excusal for Juror {}", juror.getJurorNumber());

        juror.setResponded(true);
        if (jurorPool.getStatus().getStatus() != IJurorStatus.EXCUSED) {
            juror.setExcusalCode(excusalDecisionDto.getExcusalReasonCode());
            juror.setExcusalDate(LocalDate.now());
        }
        juror.setUserEdtq(payload.getLogin());
        juror.setExcusalRejected("Y");
        jurorRepository.save(juror);

        if (juror.getDateOfBirth() == null) {
            // check if the juror has a response and set date of birth
            jurorResponseService.getCommonJurorResponseOptional(juror.getJurorNumber())
                .ifPresent(jurorResponse -> juror.setDateOfBirth(jurorResponse.getDateOfBirth()));
        }

        if (jurorPool.getNextDate() == null) {
            jurorPool.setNextDate(jurorPool.getPool().getReturnDate());
        }

        jurorPool.setUserEdtq(payload.getLogin());
        jurorPoolRepository.save(jurorPool);

        JurorHistory jurorHistory = JurorHistory.builder()
            .jurorNumber(jurorPool.getJurorNumber())
            .dateCreated(LocalDateTime.now())
            .historyCode(HistoryCodeMod.EXCUSE_POOL_MEMBER)
            .createdBy(payload.getLogin())
            .poolNumber(jurorPool.getPoolNumber())
            .otherInformation("Refuse Excuse")
            .build();

        jurorHistoryRepository.save(jurorHistory);

        jurorHistory = JurorHistory.builder()
            .jurorNumber(jurorPool.getJurorNumber())
            .dateCreated(LocalDateTime.now())
            .createdBy(payload.getLogin())
            .historyCode(HistoryCodeMod.RESPONDED_POSITIVELY)
            .poolNumber(jurorPool.getPoolNumber())
            .otherInformation(JurorHistory.RESPONDED)
            .build();

        jurorHistoryRepository.save(jurorHistory);

        if (SecurityUtil.isBureau()
            && featureFlags.isEnabled(DIGITAL_BY_DEFAULT_FEATURE_FLAG)
            && JurorPoolUtils.isEligibleForDigitalByDefaultEmail(jurorPool)) {
            emailDataService.emailExcusalDeniedLetter(jurorPool, "Refused Excusal");
        } else if (SecurityUtil.isBureau()) {
            // bureau only - queue letter for xerox
            printDataService.printExcusalDeniedLetter(jurorPool);

            jurorHistoryService.createNonExcusedLetterHistory(jurorPool, "Refused Excusal",
                                                              CommunicationChannel.LETTER);
        }

    }

    private void sendExcusalLetter(JurorPool jurorPool, String jurorNumber) {
        log.info("Preparing an excusal letter for Juror {}", jurorNumber);

        printDataService.removeQueuedLetterForJuror(
            jurorPool,
            List.of(FormCode.ENG_EXCUSAL, FormCode.BI_EXCUSAL)
        );

        if (featureFlags.isEnabled(DIGITAL_BY_DEFAULT_FEATURE_FLAG)
            && JurorPoolUtils.isEligibleForDigitalByDefaultEmail(jurorPool)) {
            emailDataService.emailExcusalGrantedLetter(jurorPool);
        } else {
            printDataService.printExcusalLetter(jurorPool);
            jurorHistoryService.createExcusedLetter(jurorPool, CommunicationChannel.LETTER);
        }

        log.info("Excusal letter enqueued for Juror {}", jurorNumber);
    }

    private JurorStatus getPoolStatus(int poolStatusId) {
        return RepositoryUtils.retrieveFromDatabase(poolStatusId, jurorStatusRepository);
    }
}
