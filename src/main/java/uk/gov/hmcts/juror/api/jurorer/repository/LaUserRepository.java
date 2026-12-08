package uk.gov.hmcts.juror.api.jurorer.repository;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.querydsl.QuerydslPredicateExecutor;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import uk.gov.hmcts.juror.api.jurorer.domain.LaUser;
import uk.gov.hmcts.juror.api.jurorer.domain.LocalAuthority;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface LaUserRepository extends CrudRepository<LaUser, String>, QuerydslPredicateExecutor<LaUser> {

    List<LaUser> findByObjectIdIgnoreCase(String objectId);

    boolean existsByObjectIdIgnoreCase(String objectId);

    // there could be multiple users with the same email address but different local authorities
    List<LaUser> findByUsernameIgnoreCase(String username);

    // there should only be one user with the same email address and local authority
    Optional<LaUser> findByUsernameIgnoreCaseAndLocalAuthority(String username, LocalAuthority localAuthority);

    List<LaUser> findByLocalAuthority(LocalAuthority localAuthority);

    Optional<LaUser> findFirstByLocalAuthorityAndLastLoggedInNotNullOrderByLastLoggedInDesc(
                                                                                LocalAuthority localAuthority);

    @Query(value = """
        SELECT EXISTS (
            SELECT 1 FROM juror_er.allowed_email_domain
            WHERE :emailDomain = domain OR right(:emailDomain, length(domain) + 1) = '.' || domain
        )
        """, nativeQuery = true)
    boolean isEmailDomainAllowed(@Param("emailDomain") String emailDomain);

    boolean existsByUsernameIgnoreCaseAndLocalAuthority(String username, LocalAuthority localAuthority);

    // Serialize provisioning for the same normalized email across all authorities and API instances.
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:email, 0))", nativeQuery = true)
    int lockUserByEmail(@Param("email") String email);

    // Serialize membership changes for the same Entra identity, including email aliases.
    @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(lower(:objectId), 1))", nativeQuery = true)
    int lockUserByObjectId(@Param("objectId") String objectId);

    @Modifying
    @Query(value = """
        INSERT INTO juror_er.user_invitation (object_id, email, redeem_url)
        VALUES (lower(:objectId), :email, :redeemUrl)
        ON CONFLICT (object_id) DO UPDATE SET email = EXCLUDED.email, redeem_url = EXCLUDED.redeem_url
        """, nativeQuery = true)
    void saveInvitation(@Param("objectId") String objectId, @Param("email") String email,
                        @Param("redeemUrl") String redeemUrl);

    @Query(value = """
        SELECT redeem_url FROM juror_er.user_invitation
        WHERE object_id = lower(:objectId) AND upper(email) = upper(:email)
        """, nativeQuery = true)
    Optional<String> findInvitationLink(@Param("objectId") String objectId, @Param("email") String email);

    @Modifying
    @Query(value = "DELETE FROM juror_er.user_invitation WHERE object_id = lower(:objectId)", nativeQuery = true)
    void deleteInvitation(@Param("objectId") String objectId);

    @Modifying
    @Query(value = """
        UPDATE juror_er."user" SET object_id = :objectId, status = :status
        WHERE UPPER(username) = UPPER(:email) AND (object_id IS NULL OR TRIM(object_id) = '')
        """, nativeQuery = true)
    void assignMissingIdentities(@Param("email") String email, @Param("objectId") String objectId,
                                 @Param("status") String status);

    @Modifying
    @Query(value = """
        UPDATE juror_er."user"
        SET status = 'ACCEPTED',
            last_logged_in = CASE WHEN la_code = :laCode THEN :loggedIn ELSE last_logged_in END
        WHERE upper(object_id) = upper(:objectId) AND (status <> 'ACCEPTED' OR la_code = :laCode)
          AND EXISTS (
              SELECT 1 FROM juror_er."user" AS selected_membership
              WHERE upper(selected_membership.object_id) = upper(:objectId)
                AND selected_membership.la_code = :laCode AND selected_membership.active
          )
        """, nativeQuery = true)
    int recordSuccessfulLogin(@Param("objectId") String objectId, @Param("laCode") String laCode,
                               @Param("loggedIn") LocalDateTime loggedIn);

    @Modifying
    @Query(value = """
        WITH created_user AS (
            INSERT INTO juror_er."user" (username, la_code, active, object_id, status)
            SELECT :email, :laCode, true, :objectId, :status
            WHERE NOT EXISTS (
                SELECT 1 FROM juror_er."user"
                WHERE UPPER(username) = UPPER(:email) AND la_code = :laCode
            )
            ON CONFLICT DO NOTHING
            RETURNING username, la_code
        )
        INSERT INTO juror_er.user_audit (username, la_code, changed_by, action)
        SELECT username, la_code, :createdBy, 'CREATED' FROM created_user
        """, nativeQuery = true)
    int insertUserWithCreationAudit(
        @Param("email") String email,
        @Param("laCode") String laCode,
        @Param("createdBy") String createdBy,
        @Param("objectId") String objectId,
        @Param("status") String status
    );

    @Modifying
    @Query(value = """
        WITH deleted_user AS (
            DELETE FROM juror_er."user"
            WHERE UPPER(username) = UPPER(:email) AND la_code = :laCode
            RETURNING username, la_code
        )
        INSERT INTO juror_er.user_audit (username, la_code, changed_by, action)
        SELECT username, la_code, :deletedBy, 'DELETED' FROM deleted_user
        """, nativeQuery = true)
    int deleteUserWithAudit(
        @Param("email") String email,
        @Param("laCode") String laCode,
        @Param("deletedBy") String deletedBy
    );

}
