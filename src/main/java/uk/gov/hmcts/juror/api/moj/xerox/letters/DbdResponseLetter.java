package uk.gov.hmcts.juror.api.moj.xerox.letters;

import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.juror.domain.WelshCourtLocation;
import uk.gov.hmcts.juror.api.moj.domain.FormCode;
import uk.gov.hmcts.juror.api.moj.domain.Juror;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;

public class DbdResponseLetter extends AbstractDbdLetter {
    public DbdResponseLetter(JurorPool jurorPool,
                             CourtLocation courtLocation,
                             CourtLocation bureauLocation) {
        super(jurorPool, courtLocation, bureauLocation);
    }

    public DbdResponseLetter(JurorPool jurorPool,
                             CourtLocation courtLocation,
                             CourtLocation bureauLocation,
                             WelshCourtLocation welshCourtLocation) {
        super(jurorPool, courtLocation, bureauLocation, welshCourtLocation);
    }

    @Override
    protected void setup(Juror juror) {
        super.setup(juror);
        addData(LetterDataType.JUROR_NUMBER, 9); // Barcode
    }

    @Override
    protected FormCode welshFormCode() {
        return FormCode.BI_DBD_RESPONSE;
    }

    @Override
    protected FormCode englishFormCode() {
        return FormCode.ENG_DBD_RESPONSE;
    }
}
