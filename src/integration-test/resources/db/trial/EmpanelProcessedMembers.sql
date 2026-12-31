-- All jurors have pool status Panel, so only trial-specific state determines eligibility.
UPDATE juror_mod.juror_pool SET status = 3
WHERE juror_number BETWEEN '415000027' AND '415000033';

INSERT INTO juror_mod.juror_trial
    (loc_code, juror_number, trial_number, rand_number, date_selected, result, completed)
VALUES
    ('415', '415000027', 'T10000001', 1, current_timestamp, '', false),
    ('415', '415000028', 'T10000001', 2, current_timestamp, 'R', true),
    ('415', '415000029', 'T10000001', 3, current_timestamp, 'NU', true),
    ('415', '415000030', 'T10000001', 4, current_timestamp, 'CD', true),
    ('415', '415000031', 'T10000001', 5, current_timestamp, 'J', true),
    ('415', '415000032', 'T10000001', 6, current_timestamp, NULL, true),
    ('415', '415000033', 'T10000001', 7, current_timestamp, NULL, false);
