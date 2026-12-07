package uk.gov.hmcts.juror.api.jurorer.repository;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.querydsl.QuerydslPredicateExecutor;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import uk.gov.hmcts.juror.api.jurorer.domain.LaUser;
import uk.gov.hmcts.juror.api.jurorer.domain.LocalAuthority;

import java.util.List;
import java.util.Optional;

@Repository
public interface LaUserRepository extends CrudRepository<LaUser, String>, QuerydslPredicateExecutor<LaUser> {

    List<LaUser> findByObjectIdIgnoreCase(String objectId);

    // there could be multiple users with the same email address but different local authorities
    List<LaUser> findByUsernameIgnoreCase(String username);

    // there should only be one user with the same email address and local authority
    Optional<LaUser> findByUsernameIgnoreCaseAndLocalAuthority(String username, LocalAuthority localAuthority);

    List<LaUser> findByLocalAuthority(LocalAuthority localAuthority);

    Optional<LaUser> findFirstByLocalAuthorityAndLastLoggedInNotNullOrderByLastLoggedInDesc(
                                                                                LocalAuthority localAuthority);

    @Modifying
    @Query(value = """
        WITH created_user AS (
            INSERT INTO juror_er."user" (username, la_code, active, object_id)
            SELECT :email, :laCode, true, :objectId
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
        @Param("objectId") String objectId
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
