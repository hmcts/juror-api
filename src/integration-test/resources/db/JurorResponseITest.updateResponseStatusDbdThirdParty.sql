UPDATE juror_mod.court_location
SET digital_by_default = true
WHERE loc_code = '415';

UPDATE juror_mod.juror
SET digital_by_default = true,
    dbd_preference = 'Digital',
    h_email = NULL,
    responded = false
WHERE juror_number = '644892530';

UPDATE juror_mod.juror_pool
SET status = 1
WHERE juror_number = '644892530'
  AND is_active = true;

UPDATE juror_mod.juror_response
SET thirdparty_reason = 'other',
    thirdparty_fname = 'Third',
    thirdparty_lname = 'Party',
    relationship = 'Friend',
    thirdparty_other_reason = 'Helping with reponse',
    email_address = 'third-party@example.com',
    email = 'third-party@example.com',
    juror_email_details = 'false',
    deferral = false,
    deferral_reason = NULL,
    deferral_date = NULL,
    excusal = false,
    excusal_reason = NULL
WHERE juror_number = '644892530' AND reply_type = 'Digital';