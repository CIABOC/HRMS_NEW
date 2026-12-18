-- The designations of the proposed CIABOC cadre ("Cadre details of proposed structure of CIABOC, division-wise").
-- Only the designations are recorded here. Approved posts for each division are added through cadre requests,
-- which need approval, and each designation is placed in a position category through a structure draft.
-- A code that is already in use is left as it is.
INSERT INTO designation (code, name_en, sort_order) VALUES
    ('ADDL-DG', 'Additional Director General', 1),
    ('SDDG',    'Senior Deputy Director General', 2),
    ('SDIR',    'Senior Director', 3),
    ('DDG',     'Deputy Director General', 4),
    ('DIR',     'Director', 5),
    ('CIA',     'Chief Internal Auditor', 6),
    ('SADG',    'Senior Assistant Director General', 7),
    ('ADG',     'Assistant Director General', 8),
    ('DD',      'Deputy Director / Assistant Director', 9),
    ('RO',      'Research Officer', 10),
    ('IA',      'Internal Auditor', 11),
    ('SIO',     'Senior Investigation Officer', 12),
    ('SPO',     'Senior Prevention Officer', 13),
    ('AO',      'Administrative Officer', 14),
    ('ITO',     'IT Officer', 15),
    ('TO',      'Transport Officer / Technical Officer', 16),
    ('TI',      'Translator cum Interpreter', 17),
    ('LIB',     'Librarian', 18),
    ('LA',      'Legal Assistant (dying cadre)', 19),
    ('IO',      'Investigation Officer', 20),
    ('PO',      'Prevention Officer', 21),
    ('ICTA',    'ICT Assistant', 22),
    ('ALIB',    'Assistant Librarian', 23),
    ('ACMO',    'Anti-Corruption Management Officer', 24),
    ('STENO',   'Typist cum Stenographer', 25),
    ('CA',      'Communication Assistant', 26),
    ('DRV',     'Driver', 27),
    ('OA',      'Office Assistant', 28)
ON CONFLICT (code) DO NOTHING;
