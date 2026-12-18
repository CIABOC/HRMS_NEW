-- Roles and their permissions.
INSERT INTO app_role (code, name) VALUES
    ('SYSTEM_ADMIN', 'System Administrator'),
    ('ESTABLISHMENT_OFFICER', 'Establishment Officer'),
    ('SENIOR_ESTABLISHMENT_OFFICER', 'Senior Establishment Officer'),
    ('APPROVING_AUTHORITY', 'Approving Authority'),
    ('AUDITOR', 'Auditor (read-only)'),
    ('VIEWER', 'Report Viewer');

INSERT INTO app_role_permission (role_id, permission)
SELECT r.id, p.permission
FROM app_role r
JOIN (VALUES
    ('SYSTEM_ADMIN', 'USER_ADMIN'), ('SYSTEM_ADMIN', 'MASTER_EDIT'), ('SYSTEM_ADMIN', 'AUDIT_VIEW'), ('SYSTEM_ADMIN', 'ORG_VIEW'),
    ('ESTABLISHMENT_OFFICER', 'ORG_VIEW'), ('ESTABLISHMENT_OFFICER', 'ORG_EDIT'), ('ESTABLISHMENT_OFFICER', 'MASTER_EDIT'),
    ('ESTABLISHMENT_OFFICER', 'CADRE_EDIT'), ('ESTABLISHMENT_OFFICER', 'ESTABLISHMENT_EDIT'), ('ESTABLISHMENT_OFFICER', 'EXPORT'),
    ('SENIOR_ESTABLISHMENT_OFFICER', 'ORG_VIEW'), ('SENIOR_ESTABLISHMENT_OFFICER', 'ORG_EDIT'), ('SENIOR_ESTABLISHMENT_OFFICER', 'MASTER_EDIT'),
    ('SENIOR_ESTABLISHMENT_OFFICER', 'CADRE_EDIT'), ('SENIOR_ESTABLISHMENT_OFFICER', 'ESTABLISHMENT_EDIT'),
    ('SENIOR_ESTABLISHMENT_OFFICER', 'ESTABLISHMENT_EXCEPTION'), ('SENIOR_ESTABLISHMENT_OFFICER', 'EXPORT'),
    ('APPROVING_AUTHORITY', 'ORG_VIEW'), ('APPROVING_AUTHORITY', 'ORG_APPROVE'), ('APPROVING_AUTHORITY', 'CADRE_APPROVE'),
    ('APPROVING_AUTHORITY', 'CADRE_EXCEPTION_APPROVE'), ('APPROVING_AUTHORITY', 'EXPORT'),
    ('AUDITOR', 'ORG_VIEW'), ('AUDITOR', 'AUDIT_VIEW'), ('AUDITOR', 'EXPORT'),
    ('VIEWER', 'ORG_VIEW'), ('VIEWER', 'EXPORT')
) AS p (role_code, permission) ON p.role_code = r.code;

INSERT INTO org_unit_type (code, name_en, sort_order, rank, allows_nesting) VALUES
    ('COMMISSION', 'Commission', 1, 0, FALSE),
    ('DIVISION',   'Division',   2, 10, FALSE),
    ('DEPARTMENT', 'Department', 3, 20, FALSE),
    ('UNIT',       'Unit',       4, 30, TRUE);

-- The Commission and its 11 divisions, in force from the configured baseline date.
INSERT INTO org_unit (code, created_by) VALUES
    ('CIABOC', 'system'), ('INV', 'system'), ('CRT', 'system'), ('PPT', 'system'), ('IT', 'system'), ('IAD', 'system'),
    ('ALD', 'system'), ('ADM', 'system'), ('PRV', 'system'), ('FIN', 'system'), ('CMP', 'system'), ('LEG', 'system');

INSERT INTO org_unit_version (unit_id, name_en, type_id, parent_id, status, effective_from, created_by)
SELECT u.id, 'Commission to Investigate Allegations of Bribery or Corruption', t.id, NULL, 'ACTIVE', DATE '${baselineDate}', 'system'
FROM org_unit u, org_unit_type t WHERE u.code = 'CIABOC' AND t.code = 'COMMISSION';

INSERT INTO org_unit_version (unit_id, name_en, type_id, parent_id, status, effective_from, created_by)
SELECT u.id, d.name, t.id, root.id, 'ACTIVE', DATE '${baselineDate}', 'system'
FROM (VALUES
    ('INV', 'Investigation (Corruption) Division'),
    ('CRT', 'Court Affairs Division'),
    ('PPT', 'Policy, Planning and Training Division'),
    ('IT',  'IT Division'),
    ('IAD', 'Internal Audit Division'),
    ('ALD', 'Assets and Liabilities Declaration Division'),
    ('ADM', 'Administration Division'),
    ('PRV', 'Prevention Division'),
    ('FIN', 'Finance Division'),
    ('CMP', 'Complaint Management Division'),
    ('LEG', 'Legal Division')
) AS d (code, name)
JOIN org_unit u ON u.code = d.code
JOIN org_unit root ON root.code = 'CIABOC'
JOIN org_unit_type t ON t.code = 'DIVISION';

-- Position categories named in requirement 7.1. Administrators can add, nest, rename and close them.
INSERT INTO position_category (code, name_en, created_by) VALUES
    ('EXEC', 'Executive', 'system'), ('LEGAL', 'Legal', 'system'), ('INVEST', 'Investigation', 'system'),
    ('MA', 'Management Assistant', 'system'), ('SUPPORT', 'Support Staff', 'system');
INSERT INTO position_category_version (category_id, effective_from, created_by)
SELECT id, DATE '${baselineDate}', 'system' FROM position_category;

-- For designations that carry no grade.
INSERT INTO grade (code, name_en, sort_order) VALUES ('NG', 'Ungraded', 999);
