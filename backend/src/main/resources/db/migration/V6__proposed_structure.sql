-- The proposed organizational structure of CIABOC: the Director General's office, the directorates above the
-- 11 divisions, and the units in the chart that are not divisions. After this, everything is changed on the
-- organization chart through structure drafts and approval, by dragging or with the forms.

-- Left-to-right order of the units beside each other on the chart. New units go last.
ALTER TABLE org_unit ADD COLUMN sort_order INT NOT NULL DEFAULT 1000;

-- Two levels between the Commission and the divisions. A directorate may sit under another directorate,
-- as the Senior DDG (Law Enforcement) sits under the Additional DG.
INSERT INTO org_unit_type (code, name_en, sort_order, rank, allows_nesting) VALUES
    ('OFFICE', 'Office', 2, 2, FALSE),
    ('DIRECTORATE', 'Directorate', 3, 5, TRUE)
ON CONFLICT (code) DO NOTHING;
UPDATE org_unit_type SET sort_order = CASE code
    WHEN 'COMMISSION' THEN 1 WHEN 'OFFICE' THEN 2 WHEN 'DIRECTORATE' THEN 3
    WHEN 'DIVISION' THEN 4 WHEN 'DEPARTMENT' THEN 5 WHEN 'UNIT' THEN 6 ELSE sort_order END;

-- Laid out only over the structure as first recorded. Once a structure change has been approved, the structure
-- belongs to the Commission's own decisions and is left as it is.
DO $$
DECLARE
    base DATE;
BEGIN
    IF EXISTS (SELECT 1 FROM org_unit WHERE code = 'DG')
       OR EXISTS (SELECT 1 FROM structure_change_set WHERE status = 'APPROVED') THEN
        RAISE NOTICE 'The organization structure has already been changed; the proposed structure was not laid out.';
        RETURN;
    END IF;

    SELECT v.effective_from INTO base
    FROM org_unit_version v JOIN org_unit u ON u.id = v.unit_id
    WHERE u.code = 'CIABOC' ORDER BY v.effective_from LIMIT 1;
    IF base IS NULL THEN RETURN; END IF;

    -- The new units, in the order they are created, so that each parent exists before its children.
    CREATE TEMP TABLE proposed (code TEXT, name TEXT, type_code TEXT, parent_code TEXT, sort INT, seq INT) ON COMMIT DROP;
    INSERT INTO proposed VALUES
        ('DG',     'Office of the Director General',                    'OFFICE',      'CIABOC', 10, 1),
        ('SPU',    'Special Unit',                                      'UNIT',        'DG',     10, 2),
        ('ADDLDG', 'Office of the Additional Director General',         'DIRECTORATE', 'DG',     30, 3),
        ('REG',    'Regional Office Network',                           'UNIT',        'ADDLDG', 10, 4),
        ('LAW',    'Law Enforcement (Senior DDG)',                      'DIRECTORATE', 'ADDLDG', 20, 5),
        ('PRVAL',  'Prevention and Assets & Liabilities (Senior Director)', 'DIRECTORATE', 'DG', 50, 6),
        ('CORP',   'Corporate Affairs (Senior Director)',               'DIRECTORATE', 'DG',     60, 7),
        ('INTEL',  'Intelligence Unit',                                 'UNIT',        'DG',     70, 8);

    INSERT INTO org_unit (code, created_by, sort_order)
    SELECT code, 'system', sort FROM proposed ORDER BY seq;

    INSERT INTO org_unit_version (unit_id, name_en, type_id, parent_id, status, effective_from, created_by)
    SELECT u.id, p.name, t.id, parent.id, 'ACTIVE', base, 'system'
    FROM proposed p
    JOIN org_unit u ON u.code = p.code
    JOIN org_unit parent ON parent.code = p.parent_code
    JOIN org_unit_type t ON t.code = p.type_code
    ORDER BY p.seq;

    -- The 11 divisions move under the office and directorates that lead them, from the same first day.
    CREATE TEMP TABLE placed (code TEXT, parent_code TEXT, sort INT) ON COMMIT DROP;
    INSERT INTO placed VALUES
        ('INV', 'DG', 20),     -- Director (Investigation)
        ('CMP', 'DG', 40),     -- Director (Complaint Management)
        ('IAD', 'DG', 80),     -- Chief Internal Auditor
        ('LEG', 'LAW', 10), ('CRT', 'LAW', 20),
        ('PRV', 'PRVAL', 10), ('ALD', 'PRVAL', 20),
        ('ADM', 'CORP', 10), ('FIN', 'CORP', 20), ('PPT', 'CORP', 30), ('IT', 'CORP', 40);

    UPDATE org_unit u SET sort_order = p.sort FROM placed p WHERE u.code = p.code;

    UPDATE org_unit_version v SET parent_id = parent.id
    FROM placed p
    JOIN org_unit u ON u.code = p.code
    JOIN org_unit parent ON parent.code = p.parent_code
    WHERE v.unit_id = u.id AND v.effective_to IS NULL AND v.change_set_id IS NULL;
END $$;
