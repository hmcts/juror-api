-- create a pool record owned by 415

--add jurors
INSERT INTO juror_mod.juror (juror_number,poll_number,last_name,first_name,dob,address_line_1,address_line_2,postcode,responded,user_edtq,no_def_pos,notifications,notes) VALUES
	 ('123456789','21112','Lname','Fname','1984-07-24 00:00:00','4 Knutson Trail','Scotland','AB3 9RY','N',NULL,NULL,
	 0,NULL);

INSERT INTO juror_mod.pool (pool_no, owner, return_date, no_requested, pool_type, loc_code, new_request, total_no_required)
VALUES ('415220401', '415', current_date + 10, 1, 'CRO', '415', 'N', 1);

INSERT INTO juror_mod.juror_pool (juror_number, pool_number, owner, is_active, status)
VALUES ('123456789', '415220401', '415', true, 2);

UPDATE juror_mod.juror
SET sort_code = '445566', bank_acct_no = '87654321', bank_acct_name = 'Original Tester'
WHERE juror_number = '123456789';
