-- Protecting personal files (improvement plan, phase 0).
--
-- 1. Restricted documents: medical reports, adverse remarks and disciplinary or dismissal orders are seen only by
--    holders of PERSON_RESTRICTED. Others see that such a document is on file, but not its details or pages.
-- 2. Documents filed in a personal file are never deleted. A document filed by mistake is voided with a reason;
--    it and its pages stay in the database, and the database itself refuses to delete them.

-- ---- restricted documents --------------------------------------------------------------------------------------------

ALTER TABLE document_type ADD COLUMN restricted BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE document_type SET restricted = TRUE WHERE code IN (
    '06',   -- Medical Examination Report
    '21',   -- Letters of Appreciation and Letters of Adverse Remarks
    '25',   -- Disciplinary Orders
    '26.4', -- Dismissal Order
    '26.6'  -- Termination of service following disciplinary action
);

INSERT INTO app_role_permission (role_id, permission)
SELECT r.id, 'PERSON_RESTRICTED' FROM app_role r
WHERE r.code IN ('SENIOR_ESTABLISHMENT_OFFICER', 'APPROVING_AUTHORITY', 'AUDITOR')
ON CONFLICT DO NOTHING;

-- ---- documents are voided, never deleted -----------------------------------------------------------------------------

ALTER TABLE person_document ADD COLUMN voided_by   VARCHAR(80);
ALTER TABLE person_document ADD COLUMN voided_at   TIMESTAMPTZ;
ALTER TABLE person_document ADD COLUMN void_reason VARCHAR(1000);
ALTER TABLE person_document ADD CONSTRAINT person_document_void_complete
    CHECK ((voided_at IS NULL) = (voided_by IS NULL) AND (voided_at IS NULL) = (void_reason IS NULL));

CREATE FUNCTION personal_file_record_is_kept() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_TABLE_NAME = 'attachment' AND OLD.owner_type <> 'PERSON_DOCUMENT' THEN
        RETURN OLD;
    END IF;
    RAISE EXCEPTION 'personal file documents are kept: void them instead of deleting';
END $$;

CREATE TRIGGER trg_person_document_kept BEFORE DELETE ON person_document
    FOR EACH ROW EXECUTE FUNCTION personal_file_record_is_kept();
CREATE TRIGGER trg_person_document_files_kept BEFORE DELETE ON attachment
    FOR EACH ROW EXECUTE FUNCTION personal_file_record_is_kept();
