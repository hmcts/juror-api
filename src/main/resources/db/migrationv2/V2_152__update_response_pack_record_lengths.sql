-- Include the nine-character barcode in the Xerox response pack file headers.
UPDATE juror_mod.t_form_attr
SET max_rec_len = 619
WHERE form_type = '6221';

UPDATE juror_mod.t_form_attr
SET max_rec_len = 882
WHERE form_type = '6221C';
