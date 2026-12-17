INSERT INTO juror_mod.pool
    (owner, pool_no, return_date, no_requested, pool_type, loc_code, new_request, nil_pool, total_no_required)
VALUES
    ('400', '415260101', current_date + 7, 10, 'CIV', '415', 'N', false, 10),
    ('400', '415260102', current_date + 7, 10, 'CIV', '415', 'N', false, 10),
    ('400', '415260103', current_date + 7, 10, 'CRO', '415', 'N', false, 10),
    ('400', '415260104', current_date + 7, 10, 'HGH', '415', 'N', false, 10),
    ('415', '415260201', current_date + 7, 10, 'CIV', '415', 'N', false, 10),
    ('415', '415260202', current_date + 7, 10, 'CIV', '415', 'N', false, 10),
    ('415', '415260203', current_date + 7, 10, 'CRO', '415', 'N', false, 10),
    ('415', '415260204', current_date + 7, 10, 'HGH', '415', 'N', false, 10);
