package uk.gov.hmcts.juror.api.moj.controller.request;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.juror.api.moj.domain.QPoolRequest;

import static org.assertj.core.api.Assertions.assertThat;

class ActivePoolFilterQueryTest {

    @Test
    void poolTypeSortFieldUsesDescription() {
        assertThat(ActivePoolFilterQuery.SortField.POOL_TYPE.getComparableExpression())
            .isEqualTo(QPoolRequest.poolRequest.poolType.description);
    }
}
