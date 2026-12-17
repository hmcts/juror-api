package uk.gov.hmcts.juror.api.moj.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.juror.api.JurorDigitalApplication;
import uk.gov.hmcts.juror.api.config.FeatureFlagConfigurationProperties;
import uk.gov.hmcts.juror.api.config.bureau.BureauJwtPayload;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.juror.domain.WelshCourtLocationRepository;
import uk.gov.hmcts.juror.api.moj.controller.request.CoronerPoolAddCitizenRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.request.CoronerPoolRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.request.NilPoolRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolAdditionalSummonsDto;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolCreateRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolMemberFilterRequestQuery;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.request.SummonsFormRequestDto;
import uk.gov.hmcts.juror.api.moj.controller.response.CoronerPoolItemDto;
import uk.gov.hmcts.juror.api.moj.controller.response.NilPoolResponseDto;
import uk.gov.hmcts.juror.api.moj.controller.response.PoolRequestItemDto;
import uk.gov.hmcts.juror.api.moj.controller.response.SummonsFormResponseDto;
import uk.gov.hmcts.juror.api.moj.domain.CoronerPool;
import uk.gov.hmcts.juror.api.moj.domain.CoronerPoolDetail;
import uk.gov.hmcts.juror.api.moj.domain.FilterPoolMember;
import uk.gov.hmcts.juror.api.moj.domain.HistoryCode;
import uk.gov.hmcts.juror.api.moj.domain.IJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.Juror;
import uk.gov.hmcts.juror.api.moj.domain.JurorHistory;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.JurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.PaginatedList;
import uk.gov.hmcts.juror.api.moj.domain.PoolHistory;
import uk.gov.hmcts.juror.api.moj.domain.PoolRequest;
import uk.gov.hmcts.juror.api.moj.domain.PoolType;
import uk.gov.hmcts.juror.api.moj.domain.QAppearance;
import uk.gov.hmcts.juror.api.moj.domain.QJurorPool;
import uk.gov.hmcts.juror.api.moj.domain.QJurorStatus;
import uk.gov.hmcts.juror.api.moj.domain.SortMethod;
import uk.gov.hmcts.juror.api.moj.domain.Voters;
import uk.gov.hmcts.juror.api.moj.domain.VotersLocPostcodeTotals;
import uk.gov.hmcts.juror.api.moj.enumeration.HistoryCodeMod;
import uk.gov.hmcts.juror.api.moj.enumeration.ReplyMethod;
import uk.gov.hmcts.juror.api.moj.exception.MojException;
import uk.gov.hmcts.juror.api.moj.exception.PoolCreateException;
import uk.gov.hmcts.juror.api.moj.repository.CoronerPoolDetailRepository;
import uk.gov.hmcts.juror.api.moj.repository.CoronerPoolRepository;
import uk.gov.hmcts.juror.api.moj.repository.CourtLocationRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorHistoryRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorPoolRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorRepository;
import uk.gov.hmcts.juror.api.moj.repository.JurorStatusRepository;
import uk.gov.hmcts.juror.api.moj.repository.PoolHistoryRepository;
import uk.gov.hmcts.juror.api.moj.repository.PoolRequestRepository;
import uk.gov.hmcts.juror.api.moj.repository.PoolTypeRepository;
import uk.gov.hmcts.juror.api.moj.service.deferralmaintenance.ManageDeferralsService;
import uk.gov.hmcts.juror.api.moj.utils.PaginationUtil;
import uk.gov.hmcts.juror.api.moj.utils.RepositoryUtils;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;
import uk.gov.hmcts.juror.api.validation.ValidationConstants;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import static uk.gov.hmcts.juror.api.config.FeatureFlagConfigurationProperties.DIGITAL_BY_DEFAULT_FEATURE_FLAG;

@Service
@Slf4j
@RequiredArgsConstructor(onConstructor_ = {@Autowired})
@SuppressWarnings({"PMD.TooManyMethods",
    "PMD.GodClass",
    "PMD.ExcessiveImports",
    "PMD.CyclomaticComplexity",
    "PMD.CouplingBetweenObjects",
    "PMD.CognitiveComplexity"})
public class PoolCreateServiceImpl implements PoolCreateService {

    private static final String AGE_DISQ_CODE = "A";

    private static final int LOWER_REQUEST_LIMIT = 30;

    private static final int UPPER_REQUEST_LIMIT = 250;

    private final PoolRequestRepository poolRequestRepository;
    private final VotersLocPostcodeTotalsService votersLocPostcodeTotalsService;
    private final ManageDeferralsService manageDeferralsService;
    private final JurorPoolRepository jurorPoolRepository;
    private final JurorRepository jurorRepository;
    private final CourtLocationService courtLocationService;
    private final PrintDataService printDataService;
    private final VotersService votersService;
    private final PoolHistoryRepository poolHistoryRepository;
    private final JurorHistoryRepository jurorHistoryRepository;
    private final JurorStatusRepository jurorStatusRepository;
    private final PoolMemberSequenceService poolMemberSequenceService;
    private final GeneratePoolNumberService generatePoolNumberService;
    private final PoolTypeRepository poolTypeRepository;
    private final CourtLocationRepository courtLocationRepository;
    private final GenerateCoronerPoolNumberService generateCoronerPoolNumberService;
    private final CoronerPoolDetailRepository coronerPoolDetailRepository;
    private final CoronerPoolRepository coronerPoolRepository;
    private final FeatureFlagConfigurationProperties featureFlags;
    private final WelshCourtLocationRepository welshCourtLocationRepository;

    @Override
    @Transactional
    public PoolRequestItemDto getPoolRequest(String poolNumber, String owner) {


        Optional<PoolRequest> poolRequestOpt = poolRequestRepository.findById(poolNumber);

        if (poolRequestOpt.isEmpty()) {
            log.error("Unable to find a Pool Request record with supplied parameters");
            return null;
        }

        PoolRequest poolRequest = poolRequestOpt.get();

        // find the number of court deferrals used at this stage by querying the Pool members table for members that
        // were deferred
        List<JurorPool> deferredJurors = jurorPoolRepository.findByPoolPoolNumberAndWasDeferredAndIsActive(
            poolRequest.getPoolNumber(), true, true);

        // The court deferrals will have owner not equal to 400
        int deferralsUsed = 0;
        for (JurorPool jurorPool : deferredJurors) {
            if (!SecurityUtil.BUREAU_OWNER.equals(jurorPool.getOwner())) {
                deferralsUsed++;
            }
        }

        PoolRequestItemDto poolRequestItemDto = new PoolRequestItemDto();
        poolRequestItemDto.initPoolRequestItemDto(poolRequest);
        poolRequestItemDto.setCourtSupplied(deferralsUsed);

        return poolRequestItemDto;
    }

    @Override
    @Transactional
    public SummonsFormResponseDto summonsForm(SummonsFormRequestDto summonsFormRequestDto) {

        // the number of bureau deferrals from the currently deferred view
        int bureauDeferrals = getBureauDeferrals(summonsFormRequestDto.getCatchmentArea(),
            summonsFormRequestDto.getNextDate());

        // calculate the number required = number requested - number of bureau deferrals
        int noRequired = summonsFormRequestDto.getNoRequested() - bureauDeferrals;

        //retrieve the summary of postcodes and totals within, for non coroners pools
        List<VotersLocPostcodeTotals.CourtCatchmentSummaryItem> courtCatchmentSummaryItems =
            votersLocPostcodeTotalsService
                .getCourtCatchmentSummaryItems(summonsFormRequestDto.getCatchmentArea(), false);

        return new SummonsFormResponseDto(bureauDeferrals, noRequired, courtCatchmentSummaryItems);
    }

    /**
     * Retrieve a count of bureau owned deferrals for a given court location and a given "deferred to" date.
     *
     * @param locationCode 3-digit numeric string unique identifier for court locations
     * @param deferredTo   the date the pool is being requested for to check if there are any jurors who have
     *                     deferred to this date
     * @return a count of deferral records matching the predicate criteria
     */
    @Override
    @Transactional
    public int getBureauDeferrals(String locationCode, LocalDate deferredTo) {
        return (int) manageDeferralsService.getDeferralsCount(SecurityUtil.BUREAU_OWNER, locationCode, deferredTo);
    }

    /**
     * The create a Pool function needs to do the following (can be broken down into sub functions).
     * - Check that the user has relevant permission to create a pool
     * - verify the yield calculation is within limits - validate the request
     * - Check the lock in the court location table - voters_lock - when creating a pool, there should be only one
     * operation
     * at a time on a particular location
     * - Select the voters from the database using the get_voters function
     * - Mark the selected voters as selected in the Voters table
     * - Add the selected voters into the Pool table
     * - Update the Pool History table with selected voters
     * - Update the Juror History table with selected voters
     * - Update the Bulk Print Data table for summons letters for selected voters
     * - Process deferred jurors - update the Pool History, Juror History, confirm Lett etc
     *
     * @param poolCreateRequestDto Request DT Object from front end
     * @param payload              Authentication payload to indicate user type/level
     */
    @Transactional
    @Override
    public void lockVotersAndCreatePool(BureauJwtPayload payload, PoolCreateRequestDto poolCreateRequestDto) {
        log.info("Processing pool creation for pool number {}", poolCreateRequestDto.getPoolNumber());

        validateCreatePoolRequest(poolCreateRequestDto);
        String locCode = poolCreateRequestDto.getCatchmentArea();

        lockVoters(locCode);

        try {
            createPool(payload, poolCreateRequestDto);
        } finally {
            unlockVoters(locCode);
        }
    }


    private void lockVoters(String locCode) {
        if (courtLocationService.getVotersLock(locCode)) {
            log.info("Voters lock has been obtained for location {}", locCode);
        } else {
            log.info("Failed to obtain voters lock for location {}", locCode);
            throw new PoolCreateException.UnableToObtainVotersLock();
        }
    }

    private void unlockVoters(String locCode) {
        if (courtLocationService.releaseVotersLock(locCode)) {
            log.info("Voters lock has been released for location {}", locCode);
        }
    }


    /**
     * The additional Summons function needs to do the following (can be broken down into sub functions).
     * - Check that the user has relevant permission to summon additional citizens to a pool
     * - verify the yield calculation is within limits - validate the request
     * - Check the lock in the court location table - voters_lock - when creating a pool, there should be only one
     * operation.
     * at a time on a particular location
     * - Select the voters from the database using the get_voters function
     * - Mark the selected voters as selected in the Voters table
     * - Add the selected voters into the Pool table
     * - Update the Pool History table with selected voters - add pool members
     * - Update the Juror History table with selected voters
     * - Update the Bulk Print Data table for summons letters for selected voters
     */
    @Override
    @Transactional
    public void lockVotersAndSummonAdditionalCitizens(BureauJwtPayload payload,
                                                      PoolAdditionalSummonsDto poolAdditionalSummonsDto) {

        log.info("Processing additional summons for pool number {}", poolAdditionalSummonsDto.getPoolNumber());

        String locCode = poolAdditionalSummonsDto.getCatchmentArea();

        //validate the yield calculation
        checkYield(locCode, poolAdditionalSummonsDto.getNoRequested(), poolAdditionalSummonsDto.getCitizensToSummon(),
            poolAdditionalSummonsDto.getCitizensSummoned());

        lockVoters(locCode);

        try {
            summonAdditionalCitizens(payload, poolAdditionalSummonsDto);
        } finally {
            unlockVoters(locCode);
        }
    }

    @Transactional
    @Override
    public void createPool(BureauJwtPayload payload, PoolCreateRequestDto poolCreateRequestDto) {

        final boolean isDigitalByDefault = isIsDigitalByDefault(poolCreateRequestDto.getPoolNumber());

        // Get a list of Pool members from voters table
        List<JurorPool> jurorPools =
            getJurorPools(payload.getLogin(), payload.getOwner(), poolCreateRequestDto, isDigitalByDefault);

        // find the actual number of jurors added and pass to pool history (minus the disq. on selection)
        int numSelected = jurorPools
            .stream()
            .mapToInt(jurorPool -> jurorPool.getStatus().getStatus() == IJurorStatus.DISQUALIFIED ? 0 : 1)
            .sum();

        String userId = payload.getLogin();
        updatePoolHistory(poolCreateRequestDto.getPoolNumber(), userId, numSelected,
            PoolHistory.NEW_POOL_REQUEST_SUFFIX, HistoryCode.PHSI);

        updateJurorHistory(userId, jurorPools, isDigitalByDefault);
        processBureauDeferrals(poolCreateRequestDto, userId, true);
    }

    @Transactional
    public void summonAdditionalCitizens(BureauJwtPayload payload, PoolAdditionalSummonsDto poolAdditionalSummonsDto) {

        final boolean isDigitalByDefault = isIsDigitalByDefault(poolAdditionalSummonsDto.getPoolNumber());

        //populate the PoolCreateRequestDto object from poolAdditionalSummonsDto
        PoolCreateRequestDto poolCreateRequestDto = setupPoolRequestDto(poolAdditionalSummonsDto);

        // Get a list of Pool members from voters table
        List<JurorPool> jurorPools = getJurorPools(payload.getLogin(), payload.getOwner(), poolCreateRequestDto,
                                                   isDigitalByDefault);
        // find the actual number of jurors added and pass to pool history (minus the disq. on selection)
        int numSelected = jurorPools.stream()
            .mapToInt(member -> member.getStatus().getStatus() == IJurorStatus.DISQUALIFIED ? 0 : 1)
            .sum();

        String userId = payload.getLogin();

        updatePoolHistory(poolCreateRequestDto.getPoolNumber(), userId, numSelected,
            PoolHistory.ADD_POOL_MEMBERS_SUFFIX, HistoryCode.PHSI);
        updateJurorHistory(userId, jurorPools, isDigitalByDefault);
        processBureauDeferrals(poolCreateRequestDto, userId, false);
    }

    private boolean isIsDigitalByDefault(String poolNumber) {
        PoolRequest poolRequest = RepositoryUtils.retrieveFromDatabase(poolNumber, poolRequestRepository);
        final String locCode = poolRequest.getCourtLocation().getLocCode();

        CourtLocation courtLocation = courtLocationRepository.findByLocCode(locCode)
            .orElseThrow(() -> new MojException.BusinessRuleViolation(
                "Court location not found for locCode: " + locCode,
                MojException.BusinessRuleViolation.ErrorCode.INVALID_COURT_LOCATION));

        return featureFlags.isEnabled(DIGITAL_BY_DEFAULT_FEATURE_FLAG)
            && courtLocation.isDigitalByDefault();

    }

    private PoolCreateRequestDto setupPoolRequestDto(PoolAdditionalSummonsDto poolAdditionalSummonsDto) {

        String poolNumber = poolAdditionalSummonsDto.getPoolNumber();
        PoolRequest poolRequest = RepositoryUtils.retrieveFromDatabase(poolNumber, poolRequestRepository);

        PoolCreateRequestDto poolCreateRequestDto = new PoolCreateRequestDto();

        poolCreateRequestDto.setPoolNumber(poolAdditionalSummonsDto.getPoolNumber());
        poolCreateRequestDto.setNoRequested(poolAdditionalSummonsDto.getNoRequested());
        poolCreateRequestDto.setCatchmentArea(poolAdditionalSummonsDto.getCatchmentArea());
        poolCreateRequestDto.setPostcodes(poolAdditionalSummonsDto.getPostcodes());
        poolCreateRequestDto.setCitizensToSummon(poolAdditionalSummonsDto.getCitizensToSummon());

        //set values from existing pool request
        poolCreateRequestDto.setStartDate(poolRequest.getReturnDate());
        poolCreateRequestDto.setAttendTime(poolRequest.getAttendTime());

        poolCreateRequestDto.setBureauDeferrals(poolAdditionalSummonsDto.getBureauDeferrals());
        poolCreateRequestDto.setPreviousJurorCount(poolAdditionalSummonsDto.getPreviousJurorCount());

        return poolCreateRequestDto;
    }

    private void updatePoolHistory(String poolNumber, String userId, int numSelected,
                                   String suffix, HistoryCode historyCode) {
        log.debug("Update Pool History table for Pool : {}", poolNumber);
        poolHistoryRepository.save(new PoolHistory(poolNumber, LocalDateTime.now(), historyCode, userId,
            numSelected + suffix));
    }

    private void updatePoolHistory(String poolNumber, String login, String otherInformation) {
        poolHistoryRepository.save(new PoolHistory(poolNumber, LocalDateTime.now(), HistoryCode.PREQ, login,
            otherInformation));
    }

    private void updateJurorHistory(String userId, List<JurorPool> jurorPools, boolean isDigitalByDefault) {

        List<JurorHistory> historyList = new ArrayList<>();
        jurorPools.forEach(jurorPool -> {
            Juror juror = jurorPool.getJuror();
            log.trace(
                "Update Participant History table for newly summoned juror: {}",
                juror.getJurorNumber()
            );

            JurorHistory.JurorHistoryBuilder jurorHistBuilder = JurorHistory.builder()
                .jurorNumber(juror.getJurorNumber())
                .poolNumber(jurorPool.getPoolNumber())
                .createdBy(userId);

            // check if pool member is disqualified on selection
            if (Objects.equals(jurorPool.getStatus().getStatus(), IJurorStatus.DISQUALIFIED)) {
                jurorHistBuilder.historyCode(HistoryCodeMod.DISQUALIFY_POOL_MEMBER);
                jurorHistBuilder.otherInformationRef(HistoryCodeMod.DISQUALIFY_POOL_MEMBER.getCode());
                historyList.add(jurorHistBuilder.build());
            } else {
                jurorHistBuilder.historyCode(HistoryCodeMod.PRINT_SUMMONS);
                String otherInfo = isDigitalByDefault ? "DBD Summons letter" : null;
                if (juror.isWelsh()
                    && welshCourtLocationRepository.findByLocCode(jurorPool.getCourt().getLocCode()) != null) {
                    otherInfo = isDigitalByDefault ? "DBD Summons letter (Welsh)" : "Summons letter (Welsh)";
                }
                jurorHistBuilder.otherInformation(otherInfo);
                historyList.add(jurorHistBuilder.build());
            }
        });
        jurorHistoryRepository.saveAll(historyList);
    }

    @SuppressWarnings("PMD.ExceptionAsFlowControl")
    private List<JurorPool> getJurorPools(String login, String owner, PoolCreateRequestDto poolCreateRequestDto,
                                          boolean isDigitalByDefault) {

        List<JurorPool> jurorPools = new ArrayList<>();
        final Date attendanceDate = Date.valueOf(poolCreateRequestDto.getStartDate());
        final String poolNumber = poolCreateRequestDto.getPoolNumber();

        final String locCode = poolCreateRequestDto.getCatchmentArea();
        try {
            // Randomly select a number of voters from Voters table
            List<Voters> voters = votersService.getVoters(poolCreateRequestDto);
            final int size = voters.size();

            // throw an exception if we couldn't find the required number of voters
            if (size < poolCreateRequestDto.getCitizensToSummon()) {
                throw new MojException.BusinessRuleViolation(
                    "Not enough voters found to create a pool",
                    MojException.BusinessRuleViolation.ErrorCode.COULD_NOT_FIND_ENOUGH_VOTERS);
            }

            int sequenceNumber =
                poolMemberSequenceService.getPoolMemberSequenceNumber(poolCreateRequestDto.getPoolNumber());
            PoolRequest poolRequest = RepositoryUtils.retrieveFromDatabase(poolNumber, poolRequestRepository);

            if (poolRequest.getJurorPools().size() != poolCreateRequestDto.getPreviousJurorCount()) {
                throw new MojException.BusinessRuleViolation(
                    "Total number of jurors in this pool has been updated since you last viewed this record.",
                    MojException.BusinessRuleViolation.ErrorCode.DATA_IS_OUT_OF_DATE);
            }

            int jurorsFound = 0;
            List<Voters> selectedVoters = new ArrayList<>(voters.size());
            for (Voters voter : voters) {
                if (voter.getFlags() == null || !voter.getFlags().toUpperCase().contains("X")) {
                    jurorsFound++;
                }
                selectedVoters.add(voter);
                String paddedSequenceNumber = poolMemberSequenceService.leftPadInteger(sequenceNumber);
                JurorPool jurorPool = createJurorPool(login, owner, voter, poolCreateRequestDto,
                    isDigitalByDefault,
                    paddedSequenceNumber, poolRequest
                );
                jurorPools.add(jurorPool);

                // Increment the previous sequence number by one to get the new sequence number
                sequenceNumber++;

                if (jurorsFound == poolCreateRequestDto.getCitizensToSummon()) {
                    break;  // we've found the number of jurors required, no need to process any further.
                }
            }
            votersService.markVotersAsSelected(selectedVoters, attendanceDate);

            if (jurorsFound < poolCreateRequestDto.getCitizensToSummon()) {
                throw new MojException.BusinessRuleViolation(
                    "Not enough eligible voters found to create a pool",
                    MojException.BusinessRuleViolation.ErrorCode.COULD_NOT_FIND_ENOUGH_ELIGIBLE_VOTERS);
            }

            // this prevents overwriting existing juror records, not duplicate juror records. The duplicate is already
            // blocked by the primary key; the actual risk was saveAll merging into an existing row.
            List<Juror> alreadyExistingJurors = jurorRepository.findByJurorNumberIn(
                                                        jurorPools.stream().map(JurorPool::getJurorNumber).toList());

            if (!alreadyExistingJurors.isEmpty()) {
                log.info("Juror record already exists with same juror number");
                throw new PoolCreateException.UnableToCreatePool();
            }

            // Saving records (bulk)
            List<Juror> savedJurors = jurorRepository.saveAll(jurorPools.stream().map(JurorPool::getJuror).toList());

            Map<String, Juror> jurorByNumber = savedJurors.stream()
                .collect(Collectors.toMap(Juror::getJurorNumber, Function.identity()));

            for (JurorPool pool : jurorPools) {
                // need to set the juror that refers to the same juror number in the jurorPool
                pool.setJuror(jurorByNumber.get(pool.getJuror().getJurorNumber()));
            }

            jurorPools = jurorPoolRepository.saveAll(jurorPools);


            // create a summons letter for juror
            List<JurorPool> summonedJurors = jurorPools.stream()
                .filter(jurorPool -> !Objects.equals(jurorPool.getStatus().getStatus(), IJurorStatus.DISQUALIFIED))
                .toList();

            if (!summonedJurors.isEmpty()) {
                if (isDigitalByDefault) {
                    printDataService.bulkPrintDbdSummonsLetter(summonedJurors);
                } else {
                    printDataService.bulkPrintSummonsLetter(summonedJurors);
                }
            }

            // increment the pool total by the number of new pool members
            poolRequest.setNewRequest('N');
            poolRequestRepository.save(poolRequest);

        } catch (MojException.BusinessRuleViolation businessRuleViolation) {
            throw businessRuleViolation;
        } catch (Exception e) {
            log.error("Exception occurred when adding members to pool - {}", e.getMessage());
            throw new PoolCreateException.UnableToCreatePool(e);
        } finally {
            //make sure to unlock the voters lock
            unlockVoters(locCode);
        }

        return jurorPools;
    }

    private JurorPool createJurorPool(String login, String owner, Voters voter,
                                      PoolCreateRequestDto poolCreateRequestDto,
                                      boolean isDigitalByDefault,
                                      String sequenceNumber, PoolRequest poolRequest) {

        if (poolRequest == null) {
            log.error(
                "Could not find a matching Pool request for pool number {}",
                poolCreateRequestDto.getPoolNumber()
            );
            throw new PoolCreateException.UnableToCreatePool();
        }

        Juror juror = new Juror();
        JurorPool jurorPool = new JurorPool();

        jurorPool.setNextDate(poolCreateRequestDto.getStartDate());
        Optional<JurorStatus> jurorStatusOpt = jurorStatusRepository.findById(IJurorStatus.SUMMONED);

        if (voter.getFlags() != null) {
            if (voter.getFlags().toUpperCase().contains("X")) {
                // we need to disqualify the juror on selection
                jurorStatusOpt = jurorStatusRepository.findById(IJurorStatus.DISQUALIFIED);
                juror.setSummonsFile(DISQUALIFIED_ON_SELECTION);
                juror.setDisqualifyCode(AGE_DISQ_CODE);
                juror.setDisqualifyDate(LocalDate.now());
                // leave next date as null
                jurorPool.setNextDate(null);
            }

            if (voter.getFlags().toUpperCase().contains("F")) {
                juror.setLivingOverseas(true);
            }
        }

        JurorStatus jurorStatus = jurorStatusOpt.orElseThrow(PoolCreateException.InvalidPoolStatus::new);
        jurorPool.setStatus(jurorStatus);

        jurorPool.setOwner(owner);
        jurorPool.setPool(poolRequest);

        // read the next juror sequence number and assign to the juror
        Long jurorNumber = jurorRepository.getJurorSequenceNumber();
        juror.setJurorNumber("%09d".formatted(jurorNumber));

        juror.setPollNumber(voter.getPollNumber());
        juror.setTitle(voter.getTitle());
        juror.setFirstName(voter.getFirstName());
        juror.setLastName(voter.getLastName());
        juror.setAddressLine1(voter.getAddress());
        juror.setAddressLine2(voter.getAddress2());
        juror.setAddressLine3(voter.getAddress3());

        // need to ensure address line 4 is not null
        setAddress4(voter, juror);

        juror.setAddressLine5(voter.getAddress5());
        juror.setPostcode(voter.getPostcode());
        juror.setDateOfBirth(voter.getDateOfBirth());
        juror.setResponded(false);
        juror.setDigitalByDefault(isDigitalByDefault);

        if (isDigitalByDefault) {
            juror.setDbdPreference(ReplyMethod.DIGITAL.getDescription());
        } else {
            juror.setContactPreference(null);
        }

        // add the hash id and date created for the juror record, this combination should be unique for
        // each juror and prevent duplicate juror records being created for the same voter on the same day
        juror.setHashId(voter.getHashId());
        juror.setSummonedDate(LocalDate.now());

        juror.setDateCreated(LocalDateTime.now());

        jurorPool.setIsActive(true);

        // pool sequence
        jurorPool.setPoolSequence(sequenceNumber);

        jurorPool.setUserEdtq(login);
        jurorPool.setLastUpdate(LocalDateTime.now());

        jurorPool.setJuror(juror);
        log.info("Pool member {} added to the Pool Member table", juror.getJurorNumber());

        return jurorPool;
    }

    private void setAddress4(Voters voter, Juror juror) {
        if (voter.getAddress4() == null || voter.getAddress4().isBlank()) {
            // need to ensure address line 4 does not begin with a number
            if (juror.getAddressLine3() != null && !juror.getAddressLine3().isBlank()
                && juror.getAddressLine3().matches("^\\D.*")) {
                // move address line 3 to address line 4
                juror.setAddressLine4(juror.getAddressLine3());
                juror.setAddressLine3(null);
            } else if (juror.getAddressLine2() != null && !juror.getAddressLine2().isBlank()
                && juror.getAddressLine2().matches("^\\D.*")) {
                // move address line 2 to address line 4
                juror.setAddressLine4(juror.getAddressLine2());
                juror.setAddressLine2(null);
            }
        } else {
            juror.setAddressLine4(voter.getAddress4());
        }
    }

    private void validateCreatePoolRequest(PoolCreateRequestDto poolCreateRequestDto) {

        if (poolCreateRequestDto.getNoRequested() <= 0) {
            //invalid no of citizens to summon, raise an exception
            throw new PoolCreateException.InvalidNoOfCitizensToSummon();
        }

        // validate the Yield
        checkYield(
            poolCreateRequestDto.getCatchmentArea(),
            poolCreateRequestDto.getNoRequested(),
            poolCreateRequestDto.getCitizensToSummon()
        );
    }

    private void checkYield(String catchmentArea, int noRequested, int citizensToSummon) {
        checkYield(catchmentArea, noRequested, citizensToSummon, 0);
    }

    private void checkYield(String catchmentArea, int noRequested, int citizensToSummon, int citizensSummoned) {
        // obtain the yield value
        BigDecimal yield = courtLocationService.getYieldForCourtLocation(catchmentArea);
        BigDecimal maxVoters = yield.multiply(BigDecimal.valueOf(noRequested));

        if ((citizensToSummon + citizensSummoned) > maxVoters.intValue()) {
            //summoned too many citizens, raise an exception
            throw new PoolCreateException.InvalidNoOfCitizensToSummonForYield();
        }
    }

    @Override
    @Transactional
    public PaginatedList<FilterPoolMember> getJurorPoolsList(BureauJwtPayload payload,
                                                             PoolMemberFilterRequestQuery search) {
        return PaginationUtil.toPaginatedList(
            jurorPoolRepository.fetchFilteredPoolMembers(search, payload.getOwner()),
            search,
            PoolMemberFilterRequestQuery.SortField.JUROR_NUMBER,
            SortMethod.ASC,
            tuple -> {
                FilterPoolMember.FilterPoolMemberBuilder builder = FilterPoolMember.builder()
                    .jurorNumber(tuple.get(QJurorPool.jurorPool.juror.jurorNumber))
                    .firstName(tuple.get(QJurorPool.jurorPool.juror.firstName))
                    .lastName(tuple.get(QJurorPool.jurorPool.juror.lastName))
                    .status(tuple.get(QJurorStatus.jurorStatus.statusDesc));

                if (SecurityUtil.BUREAU_OWNER.equals(payload.getOwner())) {
                    builder.postcode(tuple.get(QJurorPool.jurorPool.juror.postcode));
                } else {
                    builder.attendance(tuple.get(jurorPoolRepository.ATTENDANCE))
                        .checkedInToday(tuple.get(jurorPoolRepository.CHECKED_IN_TODAY))
                        .checkedIn(tuple.get(QAppearance.appearance.timeIn))
                        .nextDate(tuple.get(QJurorPool.jurorPool.nextDate));
                }

                return builder.build();
            },
            ValidationConstants.MAX_ITEMS
        );
    }

    @Override
    @Transactional
    public List<String> getThinJurorPoolsList(String poolNumber, String owner) {
        return jurorPoolRepository.fetchThinPoolMembers(poolNumber, owner);
    }

    @Override
    @Transactional
    public List<VotersLocPostcodeTotals.CourtCatchmentSummaryItem> getAvailableVotersByLocation(String areaCode,
                                                                                                boolean isCoronerPool) {

        Optional<CourtLocation> courtLocation = courtLocationRepository.findByLocCode(areaCode);
        if (courtLocation.isEmpty()) {
            throw new PoolCreateException.CourtLocationNotFound();
        }

        return votersLocPostcodeTotalsService.getCourtCatchmentSummaryItems(areaCode, isCoronerPool);
    }

    private void processBureauDeferrals(PoolCreateRequestDto poolCreateRequestDto, String userId, boolean isNewPool) {
        int bureauDeferrals = poolCreateRequestDto.getBureauDeferrals();
        if (bureauDeferrals > 0) {
            String poolNumber = poolCreateRequestDto.getPoolNumber();
            PoolRequest poolRequest = RepositoryUtils.retrieveFromDatabase(poolNumber, poolRequestRepository);
            manageDeferralsService.useBureauDeferrals(poolRequest, bureauDeferrals, userId, isNewPool);
        }
    }

    private void processCourtDeferrals(PoolRequest poolRequest, int courtDeferrals, String userId) {
        if (courtDeferrals > 0) {
            manageDeferralsService.useCourtDeferrals(poolRequest, courtDeferrals, userId);
        }
    }

    @Override
    @Transactional
    public NilPoolResponseDto checkForDeferrals(String owner, NilPoolRequestDto nilPoolRequestDto) {

        // validate court location
        CourtLocation location = getLocation(nilPoolRequestDto);
        if (location == null) {
            return null;
        }

        String locationCode = location.getLocCode();
        NilPoolResponseDto nilPoolResponseDto = new NilPoolResponseDto();
        nilPoolResponseDto.setLocationCode(locationCode);
        nilPoolResponseDto.setLocationName(location.getName());
        LocalDate attendanceDate = nilPoolRequestDto.getAttendanceDate();

        long deferralsCount = manageDeferralsService.getDeferralsCount(owner, locationCode, attendanceDate);

        nilPoolResponseDto.setDeferrals((int) deferralsCount);

        if (deferralsCount == 0) {
            String poolNumber = generatePoolNumberService.generatePoolNumber(locationCode, attendanceDate);
            nilPoolResponseDto.setPoolNumber(poolNumber);
            log.debug("No deferrals found for location {} and date {}, new pool number {}", locationCode,
                attendanceDate, poolNumber);
        } else {
            log.debug("{} deferrals found for location {} and date {}", deferralsCount, locationCode, attendanceDate);
        }

        return nilPoolResponseDto;
    }

    private CourtLocation getLocation(NilPoolRequestDto nilPoolRequestDto) {

        String locationCode = nilPoolRequestDto.getLocationCode();
        if (locationCode == null || locationCode.isEmpty()) {

            String locName = nilPoolRequestDto.getLocationName();

            if (locName == null || locName.isEmpty()) {
                //we have a problem, can't determine deferrals with neither court location nor name
                //send back an error response
                log.error("Location code and name are both blank for Nil Pool check for date {}",
                    nilPoolRequestDto.getAttendanceDate());
                return null;
            }
            return courtLocationService.getCourtLocationByName(locName);
        } else {
            return courtLocationService.getCourtLocation(locationCode);
        }

    }

    @Override
    @Transactional
    public void createNilPool(String owner, NilPoolRequestDto nilPoolRequestDto) {
        // validate court location
        CourtLocation courtLocation = getLocation(nilPoolRequestDto);
        if (courtLocation == null) {
            throw new PoolCreateException.UnableToCreatePool();
        }

        if (!JurorDigitalApplication.JUROR_OWNER.equals(owner)
            && !SecurityUtil.getCourts().contains(courtLocation.getLocCode())) {
            throw new MojException.Forbidden("User does not have access to this court location", null);
        }

        final String poolNumber = nilPoolRequestDto.getPoolNumber();
        final LocalDate attendanceDate = nilPoolRequestDto.getAttendanceDate();
        final LocalTime attendanceTime = nilPoolRequestDto.getAttendanceTime();
        final String poolTypeStr = nilPoolRequestDto.getPoolType();


        String courtLocationCode = courtLocation.getLocCode();

        log.debug("Creating a Nil Pool for court {}, attendance date {} and pool number {} ", courtLocationCode,
            attendanceDate, poolNumber);

        // Setting the newRequest flag to N as this is not a 'normal' pool
        Character newRequest = 'N';

        PoolRequest poolRequest = new PoolRequest();
        poolRequest.setNilPool(true);
        poolRequest.setPoolNumber(poolNumber);
        // immediately transfer ownership to the bureau for positive confirmation
        poolRequest.setOwner(JurorDigitalApplication.JUROR_OWNER);
        poolRequest.setNewRequest(newRequest);
        poolRequest.setReturnDate(attendanceDate);
        poolRequest.setAttendTime(LocalDateTime.of(attendanceDate, attendanceTime));
        poolRequest.setNumberRequested(0); // As this is a nil pool...


        log.debug("Retrieve the Court Location object from the database for: " + courtLocationCode);
        poolRequest.setCourtLocation(courtLocationService.getCourtLocation(courtLocationCode));

        log.debug("Retrieve the Pool Type object from the database for: " + poolTypeStr);
        Optional<PoolType> poolType = poolTypeRepository.findById(poolTypeStr);
        poolRequest.setPoolType(poolType.orElse(null));

        poolRequestRepository.save(poolRequest);
    }

    @Transactional
    @Override
    public void convertNilPool(PoolRequestDto poolRequestDto, BureauJwtPayload payload) {

        final String poolNumber = poolRequestDto.getPoolNumber();
        log.debug("Converting Nil Pool record {}", poolNumber);

        PoolRequest poolRequest = RepositoryUtils.retrieveFromDatabase(poolNumber, poolRequestRepository);

        int totalJurorsRequired = updateNilPoolRequest(poolRequestDto, poolRequest);

        // save the total jurors requested for this pool
        poolRequest.setTotalNoRequired(totalJurorsRequired);
        poolRequestRepository.saveAndFlush(poolRequest);

        String otherInformation = "%s (Pool Total Update)".formatted(totalJurorsRequired);
        updatePoolHistory(poolNumber, payload.getLogin(), otherInformation);

        processCourtDeferrals(poolRequest, poolRequestDto.getDeferralsUsed(), payload.getLogin());

        log.debug("Finished converting Nil Pool record {}", poolNumber);
    }


    private int updateNilPoolRequest(PoolRequestDto poolRequestDto, PoolRequest poolRequest) {
        Optional<PoolType> poolType = poolTypeRepository.findById(poolRequestDto.getPoolType());
        poolRequest.setPoolType(poolType.orElse(null));

        int deferralsUsed = poolRequestDto.getDeferralsUsed();

        int totalJurorsRequired = poolRequestDto.getNumberRequested();
        int jurorsRequested = totalJurorsRequired - deferralsUsed;

        poolRequest.setNumberRequested(jurorsRequested);
        poolRequest.setNilPool(false);

        poolRequestRepository.saveAndFlush(poolRequest);
        return totalJurorsRequired;
    }

    @Transactional(readOnly = true)
    @Override
    public CoronerPoolItemDto getCoronerPool(String poolNumber) {
        log.debug("Entered get coroner pool function");

        CoronerPool coronerPool = getCoronerPoolRecord(poolNumber);

        CoronerPoolItemDto coronerPoolItemDto = new CoronerPoolItemDto();
        setUpCoronerPoolItemDto(coronerPoolItemDto, coronerPool);

        // Get list of all citizens selected in this pool
        List<CoronerPoolDetail> coronerPoolDetails = coronerPoolDetailRepository.findAllByPoolNumber(poolNumber);

        final int coronerDetailsSize = coronerPoolDetails.size();

        coronerPoolItemDto.setTotalAdded(coronerDetailsSize);
        List<CoronerPoolItemDto.CoronerDetails> coronerPoolDetailList = new ArrayList<>();

        if (coronerDetailsSize > 0) {
            coronerPoolDetails.forEach(detail -> {
                CoronerPoolItemDto.CoronerDetails coronerDetails = CoronerPoolItemDto.CoronerDetails.builder()
                    .jurorNumber(detail.getJurorNumber())
                    .firstName(detail.getFirstName())
                    .title(detail.getTitle())
                    .lastName(detail.getLastName())
                    .addressLineOne(detail.getAddressLine1())
                    .addressLineTwo(detail.getAddressLine2())
                    .addressLineThree(detail.getAddressLine3())
                    .addressLineFour(detail.getAddressLine4())
                    .addressLineFive(detail.getAddressLine5())
                    .postcode(detail.getPostcode())
                    .build();
                coronerPoolDetailList.add(coronerDetails);
            });
        }

        coronerPoolItemDto.setCoronerDetailsList(coronerPoolDetailList);
        log.debug("finished get coroner pool function");
        return coronerPoolItemDto;
    }

    private CoronerPool getCoronerPoolRecord(String poolNumber) {
        Optional<CoronerPool> coronerPoolOpt = coronerPoolRepository.findById(poolNumber);

        if (coronerPoolOpt.isEmpty()) {
            log.debug("Unable to find a coroner pool with number {}", poolNumber);
            throw new PoolCreateException.CoronerPoolNotFound(poolNumber);
        }

        return coronerPoolOpt.get();
    }

    private void setUpCoronerPoolItemDto(CoronerPoolItemDto coronerPoolItemDto, CoronerPool coronerPool) {

        coronerPoolItemDto.setPoolNumber(coronerPool.getPoolNumber());
        coronerPoolItemDto.setLocCode(coronerPool.getCourtLocation().getLocCode());
        coronerPoolItemDto.setCourtName(coronerPool.getCourtLocation().getName());
        coronerPoolItemDto.setNoRequested(coronerPool.getNumberRequested());
        coronerPoolItemDto.setName(coronerPool.getName());
        coronerPoolItemDto.setDateRequested(coronerPool.getRequestDate());
        coronerPoolItemDto.setEmailAddress(coronerPool.getEmail());
        coronerPoolItemDto.setPhone(coronerPool.getPhoneNumber());
    }

    @Transactional
    @Override
    public String createCoronerPool(String owner, CoronerPoolRequestDto coronerPoolRequestDto) {
        log.debug("Entered create coroner pool function");

        validateCoronerPoolRequest(coronerPoolRequestDto);

        final String newPoolNumber = generateCoronerPoolNumberService.generateCoronerPoolNumber();

        CoronerPool coronerPool = new CoronerPool();

        coronerPool.setPoolNumber(newPoolNumber);
        CourtLocation courtLocation = courtLocationService.getCourtLocation(coronerPoolRequestDto.getLocationCode());
        coronerPool.setCourtLocation(courtLocation);
        coronerPool.setNumberRequested(coronerPoolRequestDto.getNoRequested());
        coronerPool.setRequestDate(coronerPoolRequestDto.getRequestDate());
        coronerPool.setServiceDate(coronerPoolRequestDto.getRequestDate());
        coronerPool.setName(coronerPoolRequestDto.getName());
        coronerPool.setEmail(coronerPoolRequestDto.getEmailAddress());
        coronerPool.setPhoneNumber(coronerPoolRequestDto.getPhone());

        coronerPoolRepository.save(coronerPool);

        log.debug("Finished create coroner pool function");

        return newPoolNumber;
    }

    private void validateCoronerPoolRequest(CoronerPoolRequestDto coronerPoolRequestDto) {
        final int noRequested = coronerPoolRequestDto.getNoRequested();

        if (noRequested < LOWER_REQUEST_LIMIT || noRequested > UPPER_REQUEST_LIMIT) {
            throw new PoolCreateException.InvalidNoOfJurorsRequested(LOWER_REQUEST_LIMIT, UPPER_REQUEST_LIMIT);
        }
    }

    @Transactional
    @Override
    public void addCitizensToCoronerPool(String owner,
                                         CoronerPoolAddCitizenRequestDto coronerPoolAddCitizenRequestDto) {
        log.debug("Entered add citizens to coroner pool function");

        final String poolNumber = coronerPoolAddCitizenRequestDto.getPoolNumber();

        List<CoronerPoolAddCitizenRequestDto.PostCodeAndNumbers> postCodesAndNumbers = getPostCodesAndNumbers(
            coronerPoolAddCitizenRequestDto, poolNumber);

        validateNumberOfCitizensToAdd(poolNumber, postCodesAndNumbers);

        final String locCode = coronerPoolAddCitizenRequestDto.getLocCode();

        postCodesAndNumbers.forEach(item -> {

            try {
                lockVoters(locCode);
                // Randomly select a number of voters from Voters table
                List<Voters> voters = votersService.getVotersForCoronerPool(
                    item.getPostcode(),
                    item.getNumberToAdd(),
                    locCode);
                final int size = voters.size();
                final int requiredMembers = item.getNumberToAdd();

                // throw an exception if we couldn't find the required number of voters
                if (size < requiredMembers) {
                    throw new MojException.BusinessRuleViolation("Not enough voters found to create a pool",
                        MojException.BusinessRuleViolation.ErrorCode.COULD_NOT_FIND_ENOUGH_VOTERS);
                }

                List<Voters> selectedVoters = new ArrayList<>(requiredMembers);
                for (int index = 0; index < requiredMembers; index++) {
                    Voters voter = voters.get(index);
                    selectedVoters.add(voter);
                    createCoronerJurorPool(poolNumber, voter);
                }
                votersService.markVotersAsSelected(selectedVoters, Date.valueOf(LocalDate.now()));
            } catch (MojException.BusinessRuleViolation businessRuleViolation) {
                throw businessRuleViolation;
            } catch (Exception e) {
                log.error("Exception occurred when adding members to coroner pool - {}", e.getMessage());
                throw new PoolCreateException.UnableToCreatePool(e);
            } finally {
                //make sure to unlock the voters lock
                unlockVoters(locCode);
            }
        });

        log.debug("Completed add citizens to coroner pool function");
    }

    private void validateNumberOfCitizensToAdd(
        String poolNumber,
        List<CoronerPoolAddCitizenRequestDto.PostCodeAndNumbers> postCodesAndNumbers) {
        // determine if adding all the values will go over the limit of total allowed
        int sum = postCodesAndNumbers.stream()
            .mapToInt(CoronerPoolAddCitizenRequestDto.PostCodeAndNumbers::getNumberToAdd).sum();
        int currentTotal = coronerPoolDetailRepository.countByPoolNumber(poolNumber);

        if ((sum + currentTotal) > UPPER_REQUEST_LIMIT) {
            log.debug("Excessive number of citizens to be added to Coroner pool {}", poolNumber);
            throw new PoolCreateException.InvalidAddCitizensToCoronersPool(poolNumber);
        }
    }

    private static List<CoronerPoolAddCitizenRequestDto.PostCodeAndNumbers> getPostCodesAndNumbers(
        CoronerPoolAddCitizenRequestDto coronerPoolAddCitizenRequestDto, String poolNumber) {

        List<CoronerPoolAddCitizenRequestDto.PostCodeAndNumbers> postCodeAndNumbersList =
            coronerPoolAddCitizenRequestDto.getPostcodeAndNumbers();

        if (postCodeAndNumbersList.isEmpty()) {
            // invalid map supplied
            log.debug("Invalid Postcodes and numbers map supplied for pool {}", poolNumber);
            throw new PoolCreateException.InvalidAddCitizensToCoronersPool(poolNumber);
        }
        return postCodeAndNumbersList;
    }

    private void createCoronerJurorPool(String poolNumber, Voters voter) {
        CoronerPoolDetail coronerPoolDetail = new CoronerPoolDetail();
        coronerPoolDetail.setPoolNumber(poolNumber);

        // read the next juror sequence number and assign to the juror
        Long jurorNumber = jurorRepository.getJurorSequenceNumber();
        coronerPoolDetail.setJurorNumber("%09d".formatted(jurorNumber));

        coronerPoolDetail.setTitle(voter.getTitle());
        coronerPoolDetail.setFirstName(voter.getFirstName());
        coronerPoolDetail.setLastName(voter.getLastName());
        coronerPoolDetail.setAddressLine1(voter.getAddress());
        coronerPoolDetail.setAddressLine2(voter.getAddress2());
        coronerPoolDetail.setAddressLine3(voter.getAddress3());
        coronerPoolDetail.setAddressLine4(voter.getAddress4());
        coronerPoolDetail.setAddressLine5(voter.getAddress5());
        coronerPoolDetail.setPostcode(voter.getPostcode());

        coronerPoolDetailRepository.save(coronerPoolDetail);
    }

}
