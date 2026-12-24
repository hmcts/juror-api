-- Preserve audit history even if a user or Local Authority is later removed.
CREATE TABLE IF NOT EXISTS juror_er.user_audit (
    audit_id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username varchar(200) NOT NULL,
    la_code varchar(3) NOT NULL,
    changed_by varchar(200) NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    action varchar(7) NOT NULL DEFAULT 'CREATED' CHECK (action IN ('CREATED', 'DELETED'))
);

-- Uploads retain their original uploader email after the LA membership is deleted.
-- The upload service checks the uploader's membership before recording an upload.
ALTER TABLE juror_er.file_uploads DROP CONSTRAINT IF EXISTS file_uploads_username_fk;
