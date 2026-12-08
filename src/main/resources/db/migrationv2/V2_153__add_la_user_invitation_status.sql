ALTER TABLE juror_er."user"
    ADD COLUMN IF NOT EXISTS status varchar(18) NOT NULL DEFAULT 'UNKNOWN'
        CHECK (status IN ('UNKNOWN', 'PENDING_ACCEPTANCE', 'ACCEPTED'));

-- A prior sign-in is evidence of acceptance across memberships for the same identity.
UPDATE juror_er."user" AS membership
SET status = 'ACCEPTED'
WHERE membership.status = 'UNKNOWN'
  AND (membership.last_logged_in IS NOT NULL
       OR EXISTS (
           SELECT 1
           FROM juror_er."user" AS signed_in
           WHERE upper(signed_in.object_id) = upper(membership.object_id)
             AND signed_in.last_logged_in IS NOT NULL
       ));

INSERT INTO juror_mod.app_setting (setting, value)
VALUES ('NOTIFY_ER_INVITE', 'b0e9d392-b953-44b8-88ca-0875eab2b4e5')
ON CONFLICT (setting) DO NOTHING;

CREATE TABLE IF NOT EXISTS juror_er.user_invitation (
    object_id varchar(36) PRIMARY KEY,
    email varchar(200) NOT NULL,
    redeem_url text NOT NULL
);

CREATE TABLE IF NOT EXISTS juror_er.allowed_email_domain (
    domain varchar(253) PRIMARY KEY CHECK (domain <> '' AND domain = lower(domain))
);

INSERT INTO juror_er.allowed_email_domain (domain)
VALUES ('gov.uk')
ON CONFLICT (domain) DO NOTHING;
