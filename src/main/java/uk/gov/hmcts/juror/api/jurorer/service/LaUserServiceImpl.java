package uk.gov.hmcts.juror.api.jurorer.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.juror.api.jurorer.client.EntraInvitationClient;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.ExportLaEmailAddressResponseDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaJwtDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaUserCreationDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.LaUserDetailsDto;
import uk.gov.hmcts.juror.api.jurorer.domain.LaRoles;
import uk.gov.hmcts.juror.api.jurorer.domain.LaUser;
import uk.gov.hmcts.juror.api.jurorer.domain.LaUserStatus;
import uk.gov.hmcts.juror.api.jurorer.domain.LocalAuthority;
import uk.gov.hmcts.juror.api.jurorer.repository.LaUserRepository;
import uk.gov.hmcts.juror.api.jurorer.repository.LocalAuthorityRepository;
import uk.gov.hmcts.juror.api.moj.exception.MojException;
import uk.gov.hmcts.juror.api.moj.service.JwtService;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static uk.gov.hmcts.juror.api.moj.service.JwtServiceImpl.timeUnitToMilliseconds;
import static uk.gov.hmcts.juror.api.validation.LaCodeValidator.isValidLaCode;

@Slf4j
@Service
@RequiredArgsConstructor(onConstructor_ = {@Autowired})
public class LaUserServiceImpl implements LaUserService {

    private final LaUserRepository userRepository;
    private final LocalAuthorityRepository localAuthorityRepository;
    private final JwtService jwtService;
    private final EntraInvitationClient entraInvitationClient;
    private final LaNotificationService laNotificationService;

    @Value("${jwt.secret.er-portal}")
    private String erPortalSecret;

    @Value("${jwt.expiry.er-portal}")
    private String erPortalExpiry;

    @Override
    @Transactional(readOnly = true)
    public List<LocalAuthority> getLocalAuthorities(String objectId) {

        // Read the user by their Entra object ID and get their local authorities.
        List<LaUser> user = userRepository.findByObjectIdIgnoreCase(objectId);

        if (user.isEmpty()) {
            throw new MojException.NotFound("User not found", null);
        }

        return user.stream()
            .map(LaUser::getLocalAuthority)
            .filter(la -> Boolean.TRUE.equals(la.getActive()))
            .toList();

    }

    @Override
    @Transactional(readOnly = true)
    public String getObjectIdByEmail(String email) {
        return findObjectId(userRepository.findByUsernameIgnoreCase(email))
            .orElseThrow(() -> new MojException.NotFound("User object ID not found", null));
    }

    private Optional<String> findObjectId(List<LaUser> memberships) {
        List<String> objectIds = memberships.stream()
            .map(LaUser::getObjectId)
            .filter(id -> id != null && !id.isBlank())
            .map(id -> id.toLowerCase(Locale.ROOT))
            .distinct()
            .toList();

        if (objectIds.size() > 1) {
            throw new MojException.InternalServerError("User has inconsistent object IDs", null);
        }
        return objectIds.stream().findFirst();
    }

    @Override
    @Transactional
    public LaJwtDto createJwt(String objectId, String laCode) {
        final List<LaUser> userList = userRepository.findByObjectIdIgnoreCase(objectId);

        LaUser user = userList.stream()
            .filter(u -> u.getLocalAuthority().getLaCode().equals(laCode))
            .findFirst()
            .orElse(null);

        if (user == null) {
            throw new MojException.NotFound("User not found", null);
        }

        if (Boolean.FALSE.equals(user.isActive())) {
            throw new MojException.Forbidden("User is not active", null);
        }

        Map<String, Object> claims = new ConcurrentHashMap<>();

        final LocalAuthority localAuthority = user.getLocalAuthority();

        final List<String> userLaCodes = userList.stream()
            .map(u -> u.getLocalAuthority().getLaCode())
            .toList();

        claims.put("username", user.getUsername());
        claims.put("objectId", user.getObjectId());
        claims.put("laCode", localAuthority.getLaCode());
        claims.put("laName", localAuthority.getLaName());
        claims.put("role", List.of(LaRoles.LA_USER.toString()));
        claims.put("localAuthorities", userLaCodes);

        final String jwt = jwtService.generateJwtToken(user.getUsername(),
                                                 "juror-api",
                                                 null,
                                                 timeUnitToMilliseconds(erPortalExpiry),
                                                 jwtService.getSigningKey(erPortalSecret),
                                                 claims);

        userRepository.lockUserByEmail(user.getUsername().toLowerCase(Locale.ROOT));
        userRepository.lockUserByObjectId(user.getObjectId());
        if (userRepository.recordSuccessfulLogin(user.getObjectId(), laCode, LocalDateTime.now()) == 0) {
            throw new MojException.Forbidden("User no longer has access", null);
        }
        userRepository.deleteInvitation(user.getObjectId());
        return new LaJwtDto(jwt);
    }

    @Override
    public List<LaUser> findUserByUsername(String username) {
        return userRepository.findByUsernameIgnoreCase(username);

    }

    @Override
    @Transactional(readOnly = true)
    public LaUser findUserByUsernameAndLa(String username, String laCode) {
        LocalAuthority localAuthority = localAuthorityRepository.findByLaCode(laCode).orElseThrow(
            () -> new MojException.NotFound("Local Authority not found", null)
        );
        return userRepository.findByUsernameIgnoreCaseAndLocalAuthority(username, localAuthority).orElseThrow(
            () -> new MojException.NotFound("User not found", null)
        );
    }

    @Override
    @Transactional(readOnly = true)
    public LaUserDetailsDto getLaUserDetails(String laCode) {

        // check that the laCode matches the regex  "^\d{3}$"
        isValidLaCode(laCode);

        // check if user making request is authorised to view users for the laCode
        if (!laCode.equals(SecurityUtil.getActiveLaCode())) {
            throw new MojException.Forbidden("User does not have access", null);
        }

        LocalAuthority localAuthority = localAuthorityRepository.findByLaCode(laCode).orElseThrow(
            () -> new MojException.NotFound("Local Authority not found", null)
        );

        if (Boolean.FALSE == localAuthority.getActive()) {
            throw new MojException.Forbidden("Local Authority not active", null);
        }

        List<LaUser> users = userRepository.findByLocalAuthority(localAuthority);

        // build the user details dto using the list of users
        List<LaUserDetailsDto.LaUserDetails> userDetailsList = users.stream().map(user ->
            LaUserDetailsDto.LaUserDetails.builder()
            .username(user.getUsername())
            .laCode(localAuthority.getLaCode())
            .isActive(user.isActive())
            .status(user.getStatus())
            .lastSignIn(user.getLastLoggedIn())
            .build()
        ).toList();

        return new LaUserDetailsDto(userDetailsList);
    }

    @Override
    @Transactional
    public Optional<LaUserCreationDto> createLaUser(String email, String laCode) {
        LocalAuthority localAuthority = requireActiveLocalAuthority(laCode);
        String username = email.toLowerCase(Locale.ROOT);
        String emailDomain = username.substring(username.lastIndexOf('@') + 1);
        if (!userRepository.isEmailDomainAllowed(emailDomain)) {
            throw new MojException.Forbidden("The LA user email domain is not allowed", null);
        }

        userRepository.lockUserByEmail(username);
        if (userRepository.existsByUsernameIgnoreCaseAndLocalAuthority(username, localAuthority)) {
            return Optional.empty();
        }

        List<LaUser> memberships = userRepository.findByUsernameIgnoreCase(username);
        LaUserCreationDto user = findObjectId(memberships)
            .map(objectId -> new LaUserCreationDto(objectId, null))
            .orElseGet(() -> entraInvitationClient.invite(username));
        userRepository.lockUserByObjectId(user.getObjectId());
        String status = invitationStatus(user, memberships).name();
        if (userRepository.insertUserWithCreationAudit(
            username, laCode, SecurityUtil.getActiveLogin(), user.getObjectId(), status) == 0) {
            return Optional.empty();
        }
        userRepository.assignMissingIdentities(username, user.getObjectId(), status);
        if (user.getInviteRedeemUrl() != null) {
            userRepository.saveInvitation(user.getObjectId(), username, user.getInviteRedeemUrl().toString());
        }
        return Optional.of(user);
    }

    private LaUserStatus invitationStatus(LaUserCreationDto user, List<LaUser> memberships) {
        if (user.getInviteRedeemUrl() != null) {
            return LaUserStatus.PENDING_ACCEPTANCE;
        }

        List<LaUserStatus> statuses = memberships.stream()
            .filter(membership -> user.getObjectId().equalsIgnoreCase(membership.getObjectId()))
            .map(LaUser::getStatus)
            .toList();
        if (statuses.contains(LaUserStatus.ACCEPTED)) {
            return LaUserStatus.ACCEPTED;
        }
        if (statuses.contains(LaUserStatus.PENDING_ACCEPTANCE)) {
            return LaUserStatus.PENDING_ACCEPTANCE;
        }
        return LaUserStatus.UNKNOWN;
    }

    @Override
    @Transactional
    public boolean resendInvitation(String email, String laCode) {
        LocalAuthority localAuthority = requireActiveLocalAuthority(laCode);
        String username = email.toLowerCase(Locale.ROOT);
        userRepository.lockUserByEmail(username);
        LaUser membership = userRepository.findByUsernameIgnoreCaseAndLocalAuthority(username, localAuthority)
            .orElseThrow(() -> new MojException.NotFound("User not found", null));
        if (!membership.isActive()) {
            throw new MojException.Forbidden("User is not active", null);
        }

        String objectId = membership.getObjectId();
        if (membership.getStatus() != LaUserStatus.PENDING_ACCEPTANCE || objectId == null || objectId.isBlank()) {
            return false;
        }

        userRepository.lockUserByObjectId(objectId);
        Optional<String> redeemUrl = userRepository.findInvitationLink(objectId, username);
        if (redeemUrl.isEmpty()) {
            return false;
        }

        if (!laNotificationService.sendInvitation(username, URI.create(redeemUrl.get()), objectId)) {
            throw new MojException.RemoteGatewayException("Unable to resend invitation via GOV.UK Notify", null);
        }
        return true;
    }

    @Override
    @Transactional
    public void deleteLaUser(String email, String laCode) {
        LocalAuthority localAuthority = requireActiveLocalAuthority(laCode);
        String username = email.toLowerCase(Locale.ROOT);
        userRepository.lockUserByEmail(username);
        LaUser membership = userRepository.findByUsernameIgnoreCaseAndLocalAuthority(username, localAuthority)
            .orElseThrow(() -> new MojException.NotFound("User not found", null));
        String objectId = membership.getObjectId();
        boolean hasEntraIdentity = objectId != null && !objectId.isBlank();
        if (hasEntraIdentity) {
            userRepository.lockUserByObjectId(objectId);
        }

        if (userRepository.deleteUserWithAudit(username, laCode, SecurityUtil.getActiveLogin()) == 0) {
            throw new MojException.NotFound("User not found", null);
        }

        if (hasEntraIdentity && !userRepository.existsByObjectIdIgnoreCase(objectId)) {
            entraInvitationClient.deleteUser(objectId);
            userRepository.deleteInvitation(objectId);
        }
    }

    private LocalAuthority requireActiveLocalAuthority(String laCode) {
        LocalAuthority localAuthority = localAuthorityRepository.findByLaCode(laCode)
            .orElseThrow(() -> new MojException.NotFound("Local Authority not found", null));
        if (!Boolean.TRUE.equals(localAuthority.getActive())) {
            throw new MojException.Forbidden("Local Authority not active", null);
        }
        return localAuthority;
    }

    @Override
    public List<LaUser> findUsersByLaCode(String laCode) {
        LocalAuthority localAuthority = localAuthorityRepository.findByLaCode(laCode).orElseThrow(
            () -> new MojException.NotFound("Local Authority not found", null)
        );

        return userRepository.findByLocalAuthority(localAuthority);
    }

    @Override
    public void saveLaUser(LaUser laUser) {
        userRepository.save(laUser);
    }

    @Override
    public Optional<LaUser> findLastLoggedInUserByLaCode(String laCode) {
        LocalAuthority localAuthority = localAuthorityRepository.findByLaCode(laCode).orElseThrow(
            () -> new MojException.NotFound("Local Authority not found", null)
        );

        return userRepository.findFirstByLocalAuthorityAndLastLoggedInNotNullOrderByLastLoggedInDesc(localAuthority);
    }

    @Override
    @Transactional(readOnly = true)
    public ExportLaEmailAddressResponseDto getAllLaEmailAddresses(boolean activeOnly) {
        log.info("Exporting all LA email addresses (activeOnly: {})", activeOnly);

        // Get all Local Authorities and sort by name
        List<LocalAuthority> allLocalAuthorities = new ArrayList<>();
        localAuthorityRepository.findAll().forEach(allLocalAuthorities::add);

        allLocalAuthorities.sort(Comparator.comparing(LocalAuthority::getLaName));

        List<ExportLaEmailAddressResponseDto.LocalAuthorityEmailsDto> localAuthorityEmailsList =
            allLocalAuthorities.stream()
                .map(la -> {
                    // Get all users for this LA
                    List<LaUser> users = userRepository.findByLocalAuthority(la);

                    // Filter users based on activeOnly parameter
                    List<ExportLaEmailAddressResponseDto.EmailAddressDto> emailAddresses;

                    if (activeOnly) {
                        // Only include active users
                        emailAddresses = users.stream()
                            .filter(LaUser::isActive)  // Filter to active users only
                            .map(user -> ExportLaEmailAddressResponseDto.EmailAddressDto.builder()
                                .username(user.getUsername())
                                .active(user.isActive())
                                .build())
                            .sorted(Comparator.comparing(ExportLaEmailAddressResponseDto.EmailAddressDto::getUsername))
                            .collect(Collectors.toList());
                    } else {
                        // Include all users (active and inactive)
                        emailAddresses = users.stream()
                            .map(user -> ExportLaEmailAddressResponseDto.EmailAddressDto.builder()
                                .username(user.getUsername())
                                .active(user.isActive())
                                .build())
                            .sorted(Comparator.comparing(ExportLaEmailAddressResponseDto.EmailAddressDto::getUsername))
                            .collect(Collectors.toList());
                    }

                    return ExportLaEmailAddressResponseDto.LocalAuthorityEmailsDto.builder()
                        .laCode(la.getLaCode())
                        .laName(la.getLaName())
                        .isActive(la.getActive())
                        .emailAddresses(emailAddresses)
                        .build();
                })
                .collect(Collectors.toList());

        log.info("Exported {} Local Authorities with email addresses (activeOnly: {})",
                 localAuthorityEmailsList.size(), activeOnly);

        return ExportLaEmailAddressResponseDto.builder()
            .localAuthorities(localAuthorityEmailsList)
            .build();
    }
}
