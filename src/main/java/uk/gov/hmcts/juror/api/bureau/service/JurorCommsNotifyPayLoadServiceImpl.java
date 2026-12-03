package uk.gov.hmcts.juror.api.bureau.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.juror.api.bureau.exception.JurorCommsNotificationServiceException;
import uk.gov.hmcts.juror.api.config.JurorPortalProperties;
import uk.gov.hmcts.juror.api.config.WelshDayMonthTranslationConfig;
import uk.gov.hmcts.juror.api.juror.domain.ApplicationSettings;
import uk.gov.hmcts.juror.api.juror.domain.WelshCourtLocation;
import uk.gov.hmcts.juror.api.juror.domain.WelshCourtLocationRepository;
import uk.gov.hmcts.juror.api.moj.domain.ICourtLocation;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.NotifyTemplateFieldMod;
import uk.gov.hmcts.juror.api.moj.domain.NotifyTemplateMapperMod;
import uk.gov.hmcts.juror.api.moj.domain.TemporaryCourtAddress;
import uk.gov.hmcts.juror.api.moj.domain.TemporaryCourtName;
import uk.gov.hmcts.juror.api.moj.domain.TemporaryCourtPhone;
import uk.gov.hmcts.juror.api.moj.repository.CourtEmailAttachmentRepository;
import uk.gov.hmcts.juror.api.moj.repository.NotifyTemplateFieldRepositoryMod;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorCommonResponseRepositoryMod;
import uk.gov.hmcts.juror.api.moj.service.ApplicationSettingService;
import uk.gov.hmcts.juror.api.moj.service.PoolRequestService;
import uk.gov.hmcts.juror.api.moj.utils.DateUtils;

import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Implementation class for {@link JurorCommsNotifyPayLoadService}.
 */
@Slf4j
@Service
@RequiredArgsConstructor(onConstructor_ = @Autowired)
@SuppressWarnings({"PMD.GodClass", "PMD.TooManyMethods", "PMD.ExcessiveImports", "PMD.CouplingBetweenObjects"})
public class JurorCommsNotifyPayLoadServiceImpl implements JurorCommsNotifyPayLoadService {

    private static final String SERVICE_START_DATE = "SERVICESTARTDATE";
    private static final String SERVICE_START_TIME = "SERVICESTARTTIME";
    private static final String DATE_FORMAT = "EEEE dd MMMM, yyyy";

    private static final DateTimeFormatter ENGLISH_DATE_TIME_FORMATTER =
        DateTimeFormatter.ofPattern(DATE_FORMAT);
    private static final DateTimeFormatter WELSH_DATE_TIME_FORMATTER =
        DateTimeFormatter.ofPattern(DATE_FORMAT, Locale.of("en", "GB"));
    private static final String TAUNTON_LOC_CODE = "459";

    private final NotifyTemplateFieldRepositoryMod notifyTemplateFieldRepositoryMod;
    private final JurorCommonResponseRepositoryMod commonResponseRepositoryMod;
    private final WelshDayMonthTranslationConfig welshDayMonthTranslationConfig;
    private final PoolRequestService poolRequestService;
    private final WelshCourtLocationRepository welshCourtLocationRepository;
    private final JurorPortalProperties jurorPortalProperties;
    private final CourtEmailAttachmentRepository courtFileAttachmentRepository;
    private final ApplicationSettingService applicationSettingService;

    /**
     * Establishes the mapping for the required fields required for the given templateId
     * and their corresponding values, obtained from the given detailData parameter (letter comms).
     *
     * @param templateId template for which the payload is to be assembled for.
     * @param detailData source of data.
     * @return Map pairing for each template placeholder:value.
     */
    @SuppressWarnings({"PMD.NcssCount", "PMD.CyclomaticComplexity", "PMD.CognitiveComplexity"})
    @Override
    public Map<String, String> generatePayLoadData(String templateId, String detailData, JurorPool juror) {

        SimpleDateFormat dateFormat = new SimpleDateFormat();
        log.info("Letter Comms getting payload details : "
                + "Template {},"
                + " juror {},"
                + " juror pool {},"
                + " Started - {}", templateId,
            juror.getJurorNumber(),
            juror.getPoolNumber(),
            dateFormat.format(new Date()));

        List<NotifyTemplateFieldMod> fields = getPayLoadFieldsForTemplate(templateId);
        NotifyTemplateMapperMod.Context context = NotifyTemplateMapperMod.Context.from(juror,"Temporary Court Name",
            "Temporary Court Address","Temporary Court Phone");

        context.setDetailData(detailData);

        setTemporaryCourtLocation(juror, context);

        context.setAbstractResponse(commonResponseRepositoryMod.findByJurorNumber(juror.getJurorNumber()));
        context.setActualCourtLocation(context.getCourtLocation());
        final WelshCourtLocation welshCourtLocation = getWelshCourtLocation(context.getCourtLocation().getLocCode());
        context.setWelshCourtLocation(welshCourtLocation);
        Boolean isWelshCourt = isWelshCourtAndComms(juror.getJuror().getWelsh(), welshCourtLocation);
        resolveAttachmentUrls(context, isWelshCourt);

        final Map<String, String> map = new ConcurrentHashMap<>();
        Object fieldValue = null;
        try {
            for (NotifyTemplateFieldMod field : fields) {
                NotifyTemplateMapperMod mapperObject = field.getMapperObject();
                log.trace("processing field: {} using mapper {}", field.getTemplateField(), mapperObject);
                context.setPositionFrom(field.getPositionFrom());
                context.setPositionTo(field.getPositionTo());
                context.setDetailData(detailData);
                if (SERVICE_START_DATE.equals(field.getTemplateField())) {
                    fieldValue = invokeGetter(context, mapperObject);
                    String formattedDate;

                    if (mapperObject == NotifyTemplateMapperMod.BULK_PRINT_DATA) {
                        formattedDate = fieldValue.toString();
                    } else {
                        formattedDate = ENGLISH_DATE_TIME_FORMATTER.format((LocalDate) fieldValue);
                        if (isWelshCourt) {
                            String formattedDateWelsh = WELSH_DATE_TIME_FORMATTER.format((LocalDate) fieldValue);
                            String str;
                            Map<String, String> myWelshTranslationMap;
                            myWelshTranslationMap = getTranslationMap();

                            for (Map.Entry<String, String> entry : myWelshTranslationMap.entrySet()) {
                                str = formattedDateWelsh.replace(entry.getKey(), entry.getValue());
                                formattedDateWelsh = str;
                            }


                            formattedDate = formattedDateWelsh;
                        }
                    }
                    map.put(field.getTemplateField(), formattedDate);
                } else if (SERVICE_START_TIME.equals(field.getTemplateField())) {
                    final String attendTime = getAttendTime(context.getJurorPool());
                    map.put(field.getTemplateField(), attendTime);
                } else if (mapperObject.getType() == NotifyTemplateMapperMod.Type.COURT) {
                    fieldValue = invokeGetter(context, mapperObject, "");
                    String value = String.valueOf(fieldValue);
                    if (!value.isEmpty() && mapperObject == NotifyTemplateMapperMod.COURT_LOC_ADDRESS) {
                        value = value.replace(",", "\r\n");
                    }
                    map.put(field.getTemplateField(), value);
                    fieldValue = value;
                } else {
                    fieldValue = invokeGetter(context, mapperObject);
                    map.put(field.getTemplateField(), fieldValue.toString());
                }
                log.trace("fieldValue: {} ", fieldValue);

            }


        } catch (StringIndexOutOfBoundsException stre) {
            log.error(
                "Failed to establish data needed for notify template fields to send comms (missing template fields "
                    + "data)", stre);
            throw stre;
        } catch (Exception e) {
            log.error(
                "Failed to establish data needed for notify template fields to send comms (missing template fields "
                    + "data)", e);
            throw new JurorCommsNotificationServiceException(e.getMessage(), e);
        }
        return map;
    }

    private static void setTemporaryCourtLocation(JurorPool juror, NotifyTemplateMapperMod.Context context) {
        if (juror.getCourt() != null && TAUNTON_LOC_CODE.equals(juror.getCourt().getLocCode())) {
            log.debug("Letter Comms for Taunton court, setting temporary court details");
            context.setTemporaryCourtName(TemporaryCourtName.TAUNTON.getTemporaryCourtName());
            context.setTemporaryCourtAddress(TemporaryCourtAddress.TAUNTON.getTemporaryCourtAddress());
            context.setTemporaryCourtPhone(TemporaryCourtPhone.TAUNTON.getTemporaryCourtPhone());
        }
    }

    /**
     * Establishes the mapping for the required fields required for the given templateId.
     *
     * @param templateId template for which the payload is to be assembled for.
     * @return Map pairing for each template placeholder:value.
     */
    @SuppressWarnings({"PMD.CyclomaticComplexity", "PMD.CognitiveComplexity", "PMD.AvoidDeeplyNestedIfStmts"})
    @Override
    public Map<String, String> generatePayLoadData(String templateId, JurorPool jurorPool) {

        List<NotifyTemplateFieldMod> fields = getPayLoadFields(templateId);
        log.trace("payloadService-reflection generating payloadMap. fields {}", fields.size());

        NotifyTemplateMapperMod.Context context = NotifyTemplateMapperMod.Context.from(jurorPool,"Temporary Court Name",
            "Temporary Court Address","Temporary Court Phone");

        setTemporaryCourtLocation(jurorPool, context);

        context.setAbstractResponse(commonResponseRepositoryMod.findByJurorNumber(jurorPool.getJurorNumber()));
        context.setActualCourtLocation(context.getCourtLocation());
        final WelshCourtLocation welshCourtLocation = getWelshCourtLocation(context.getCourtLocation().getLocCode());
        context.setWelshCourtLocation(welshCourtLocation);
        Boolean isWelshCourt = isWelshCourtAndComms(jurorPool.getJuror().getWelsh(), welshCourtLocation);
        resolveAttachmentUrls(context, isWelshCourt);

        final Map<String, String> map = new ConcurrentHashMap<>();
        try {
            Object fieldValue = null;
            String value;
            for (NotifyTemplateFieldMod field : fields) {
                NotifyTemplateMapperMod mapperObject = field.getMapperObject();
                log.trace("processing field: {}", mapperObject);
                if (mapperObject == NotifyTemplateMapperMod.POOL_ATTEND_TIME) {
                    final String attendTime = getAttendTime(context.getJurorPool());
                    map.put(field.getTemplateField(), attendTime);
                } else if (mapperObject.getType() == NotifyTemplateMapperMod.Type.JUROR) {
                    fieldValue = invokeGetter(context, mapperObject);

                    if (SERVICE_START_DATE.equalsIgnoreCase(field.getTemplateField())) {
                        String formattedDate = ENGLISH_DATE_TIME_FORMATTER.format((LocalDate) fieldValue);
                        String formattedDateWelsh = WELSH_DATE_TIME_FORMATTER.format((LocalDate) fieldValue);
                        String str;

                        if (isWelshCourt) {
                            Map<String, String> myWelshTranslationMap;
                            myWelshTranslationMap = getTranslationMap();

                            for (Map.Entry<String, String> entry : myWelshTranslationMap.entrySet()) {
                                str = formattedDateWelsh.replace(entry.getKey(), entry.getValue());
                                formattedDateWelsh = str;
                            }
                        }

                        if (isWelshCourt) {
                            formattedDate = formattedDateWelsh;
                        }
                        map.put(field.getTemplateField(), formattedDate);

                    } else {
                        map.put(field.getTemplateField(), String.valueOf(fieldValue));
                    }

                } else if (mapperObject.getType() == NotifyTemplateMapperMod.Type.COURT) {
                    fieldValue = getFieldValueForCourt(isWelshCourt, mapperObject, context);
                    value = fieldValue == null ? "" : fieldValue.toString();
                    if (!value.isEmpty() && mapperObject == NotifyTemplateMapperMod.COURT_LOC_ADDRESS) {
                        value = value.replace(",", "\r\n");
                    }
                    map.put(field.getTemplateField(), value);
                } else if (mapperObject.getType() == NotifyTemplateMapperMod.Type.RESPONSE) {
                    map.put(field.getTemplateField(), invokeGetter(context, mapperObject, "").toString());
                }
                log.trace("fieldValue: {} ", fieldValue);
            }

        } catch (Exception e) {
            log.error("Failed to generate the template field map.", e);
            throw new JurorCommsNotificationServiceException(e.getMessage(), e);
        }

        return map;
    }

    private static void setTemporaryCourtLocation(JurorPool juror, NotifyTemplateMapperMod.Context context) {
        if (juror.getCourt() != null && TAUNTON_LOC_CODE.equals(juror.getCourt().getLocCode())) {
            log.debug("Letter Comms for Taunton court, setting temporary court details");
            context.setTemporaryCourtName(TemporaryCourtName.TAUNTON.getTemporaryCourtName());
            context.setTemporaryCourtAddress(TemporaryCourtAddress.TAUNTON.getTemporaryCourtAddress());
            context.setTemporaryCourtPhone(TemporaryCourtPhone.TAUNTON.getTemporaryCourtPhone());
        }
    }

    @Override
    public Boolean isWelshCourtAndComms(Boolean welsh, WelshCourtLocation welshCourtLocation) {
        if (welshCourtLocation == null || welsh == null) {
            return false;
        } else {
            return welsh;
        }
    }

    @Override
    public WelshCourtLocation getWelshCourtLocation(String locationCode) {
        return welshCourtLocationRepository.findByLocCode(locationCode);
    }


    private Object getFieldValueForCourt(boolean isWelshCourt, NotifyTemplateMapperMod mapperMod,
                                         NotifyTemplateMapperMod.Context context) {
        final ICourtLocation actualCourtLocation = context.getActualCourtLocation();
        if (isWelshCourt
            && !Set.of(NotifyTemplateMapperMod.COURT_JURY_OFFICER_PHONE,
            NotifyTemplateMapperMod.COURT_LOC_POSTCODE).contains(mapperMod)) {
            context.setActualCourtLocation(context.getWelshCourtLocation());
        } else {
            context.setActualCourtLocation(context.getCourtLocation());
        }
        Object returnValue = invokeGetter(context, mapperMod);
        context.setActualCourtLocation(actualCourtLocation);
        return returnValue;
    }

    /**
     * Strip out unwanted template fields.
     * For LETTER_COMMS, only interested in data coming from juror.print_files.detail_rec
     *
     * @return List of required fields for template.
     */
    private List<NotifyTemplateFieldMod> getPayLoadFieldsForTemplate(String templateId) {
        return queryNotifyTemplateField(templateId);
    }

    /**
     * Strip out unwanted template fields.
     *
     * @return List of required fields for template.
     */
    private List<NotifyTemplateFieldMod> getPayLoadFields(String templateId) {
        List<NotifyTemplateFieldMod> payload = queryNotifyTemplateField(templateId);
        return payload
            .stream()
            .filter(f -> f.getMapperObject() != null)
            .collect(Collectors.toList());
    }

    private List<NotifyTemplateFieldMod> queryNotifyTemplateField(String templateId) {
        return notifyTemplateFieldRepositoryMod.findByTemplateId(templateId);
    }

    public List<String> getWelshMonthDays() {
        return welshDayMonthTranslationConfig.getWelshDaysMonths();
    }

    public List<String> getEnglishDaysWeek() {
        List<String> daysWeek = new ArrayList<>();
        for (String dayOfWeek : new DateFormatSymbols().getWeekdays()) {
            if (dayOfWeek != null && !dayOfWeek.isEmpty()) {
                daysWeek.add(dayOfWeek);
            }
        }
        return daysWeek;
    }

    public List<String> getEnglishMonths() {
        List<String> monthNames = new ArrayList<>();
        for (String nameOfMonth : new DateFormatSymbols().getMonths()) {
            if (nameOfMonth != null && !nameOfMonth.isEmpty()) {
                monthNames.add(nameOfMonth);
            }
        }
        return monthNames;
    }

    public List<String> getEnglishDaysMonth() {
        ArrayList<String> daysMonths = new ArrayList<>();
        daysMonths.addAll(getEnglishDaysWeek());
        daysMonths.addAll(getEnglishMonths());
        return daysMonths;
    }

    public Map<String, String> getTranslationMap() {
        Map<String, String> myWelshTranslationMap = new ConcurrentHashMap<>();
        for (int i = 0; i < getWelshMonthDays().size(); i++) {
            myWelshTranslationMap.put(getEnglishDaysMonth().get(i), getWelshMonthDays().get(i));
        }
        return myWelshTranslationMap;
    }

    private String resolveCourtMapUrl(String locCode, boolean isWelshCourt) {
        String baseUrl = jurorPortalProperties.getMapBaseUrl();
        if (StringUtils.isBlank(baseUrl)) {
            return "";
        }
        return courtFileAttachmentRepository.findById(locCode)
            .map(a -> isWelshCourt && a.getFileNameCy() != null ? a.getFileNameCy() : a.getFileNameEn())
            .map(filename -> buildUrl(baseUrl, filename))
            .orElse("");
    }

    private String resolveStaticDocUrl(ApplicationSettings.Setting enSetting,
                                       ApplicationSettings.Setting cySetting,
                                       boolean isWelshCourt) {
        String baseUrl = jurorPortalProperties.getDocumentBaseUrl();
        if (StringUtils.isBlank(baseUrl)) {
            return "";
        }
        ApplicationSettings.Setting setting = isWelshCourt ? cySetting : enSetting;
        return applicationSettingService.getAppSetting(setting)
            .map(ApplicationSettings::getValue)
            .map(filename -> buildUrl(baseUrl, filename))
            .orElse("");
    }

    private String buildUrl(String baseUrl, String filename) {
        String url = baseUrl.endsWith("/") ? baseUrl + filename : baseUrl + "/" + filename;
        return url.replace(" ", "%20");
    }

    private void resolveAttachmentUrls(NotifyTemplateMapperMod.Context context, boolean isWelshCourt) {
        context.setCourtMapUrl(resolveCourtMapUrl(context.getCourtLocation().getLocCode(), isWelshCourt));
        context.setAllowancesDocUrl(resolveStaticDocUrl(
            ApplicationSettings.Setting.EMAIL_ATTACHMENT_DOC_ALLOWANCES_EN,
            ApplicationSettings.Setting.EMAIL_ATTACHMENT_DOC_ALLOWANCES_CY,
            isWelshCourt));
        context.setLossOfEarningsDocUrl(resolveStaticDocUrl(
            ApplicationSettings.Setting.EMAIL_ATTACHMENT_DOC_LOSS_OF_EARNINGS_EN,
            ApplicationSettings.Setting.EMAIL_ATTACHMENT_DOC_LOSS_OF_EARNINGS_CY,
            isWelshCourt));
        context.setGuidanceEmployersDocUrl(resolveStaticDocUrl(
            ApplicationSettings.Setting.EMAIL_ATTACHMENT_DOC_GUIDANCE_EMPLOYERS_EN,
            ApplicationSettings.Setting.EMAIL_ATTACHMENT_DOC_GUIDANCE_EMPLOYERS_CY,
            isWelshCourt));
        context.setJuryGuideDocUrl(resolveStaticDocUrl(
            ApplicationSettings.Setting.EMAIL_ATTACHMENT_DOC_JURY_GUIDE_EN,
            ApplicationSettings.Setting.EMAIL_ATTACHMENT_DOC_JURY_GUIDE_CY,
            isWelshCourt));
    }


    /**
     * Gets the attendance time for a summons
     * If the attend time in JUROR.UNIQUE_POOL is populated, this value will be returned. Otherwise the 'default' attend
     * time for the court will be used.
     *
     * @param jurorDetails juror details to transform, not null
     * @return attendance time, nullable
     */
    private String getAttendTime(JurorPool jurorDetails) {
        LocalDateTime poolAttendTime = poolRequestService.getPoolAttendanceTime(jurorDetails.getPoolNumber());
        if (poolAttendTime != null) {
            if (log.isTraceEnabled()) {
                log.trace("Attend time is set in unique pool, using pool attend time of {}", poolAttendTime);
            }
            return DateUtils.TIME_FORMAT.format(poolAttendTime);

        } else {
            final String courtAttendTime = DateUtils.TIME_FORMAT.format(jurorDetails.getCourt().getCourtAttendTime());
            if (log.isTraceEnabled()) {
                log.trace("Attend time is not set in pool, using court attend time of {}", courtAttendTime);
            }
            return courtAttendTime;
        }
    }

    private Object invokeGetter(NotifyTemplateMapperMod.Context context, NotifyTemplateMapperMod mapperObject,
                                Object defaultValue) {
        return Optional.ofNullable(mapperObject.getMapper().apply(context)).orElse(defaultValue);
    }

    private Object invokeGetter(NotifyTemplateMapperMod.Context context, NotifyTemplateMapperMod mapperObject) {
        return invokeGetter(context, mapperObject, null);
    }
}
