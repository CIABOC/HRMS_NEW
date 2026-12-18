-- A question can be shown only when another answer has one of some values, such as the married date only when the
-- marital status is Married. In a table, the other answer is in the same row. A hidden answer is not kept.
ALTER TABLE pds_field ADD COLUMN show_if_field VARCHAR(60);
ALTER TABLE pds_field ADD COLUMN show_if_values TEXT;
ALTER TABLE pds_field ADD CONSTRAINT pds_field_show_if CHECK ((show_if_field IS NULL) = (show_if_values IS NULL));

UPDATE pds_field f SET show_if_field = c.field, show_if_values = c.vals
FROM (VALUES
    ('married_date', 'marital_status', 'Married'),
    ('recruitment_method_other', 'recruitment_method', 'Other'),
    ('probation_ext_from', 'probation_extended', 'Yes'),
    ('probation_ext_to', 'probation_extended', 'Yes'),
    ('epf_no', 'epf_contributing', 'Yes')
) AS c (code, field, vals)
WHERE f.code = c.code AND f.core IS NULL;
