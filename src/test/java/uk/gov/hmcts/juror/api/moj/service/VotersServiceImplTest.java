package uk.gov.hmcts.juror.api.moj.service;

import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.jpa.JPQLTemplates;
import com.querydsl.jpa.impl.JPAQuery;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import uk.gov.hmcts.juror.api.bureau.domain.SystemParameter;
import uk.gov.hmcts.juror.api.bureau.domain.SystemParameterRepository;
import uk.gov.hmcts.juror.api.juror.service.JurorService;
import uk.gov.hmcts.juror.api.moj.controller.request.PoolCreateRequestDto;
import uk.gov.hmcts.juror.api.moj.domain.DeceasedJuror;
import uk.gov.hmcts.juror.api.moj.domain.ExcludedVoters;
import uk.gov.hmcts.juror.api.moj.domain.QExcludedVoters;
import uk.gov.hmcts.juror.api.moj.domain.QVoters;
import uk.gov.hmcts.juror.api.moj.domain.Voters;
import uk.gov.hmcts.juror.api.moj.repository.VotersRepository;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.ExcessiveImports")
class VotersServiceImplTest {

    private static final String POSTCODE = "ZZ1 1ZZ";
    private static final String CATCHMENT = "ZZ1";
    private static final LocalDate ATTENDANCE = LocalDate.of(2026, 4, 1);

    @Mock
    private VotersRepository repository;
    @Mock
    private SystemParameterRepository parameters;
    @Mock
    private JurorService jurorService;
    @Mock
    private EntityManager entityManager;
    @Mock
    private Query voterResults;
    @Mock
    private Query excludedResults;
    @InjectMocks
    private VotersServiceImpl service;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "jurorService", jurorService);
    }

    @Test
    void filtersKnownDeceasedAndExcludedVotersUsingNormalisedIdentity() {
        DeceasedJuror deceased = new DeceasedJuror("sample", " FIRST ", "1 example street", "zz1 1zz");
        when(jurorService.getDeceasedJurors(List.of(POSTCODE))).thenReturn(List.of(deceased));

        ExcludedVoters excluded = new ExcludedVoters();
        excluded.setFirstName("other");
        excluded.setLastName("sample");
        excluded.setAddress1(" ");
        excluded.setPostcode(POSTCODE);

        when(parameters.findById(VotersServiceImpl.AGE_LOWER_SP_ID)).thenReturn(Optional.of(ageParameter("20")));
        when(parameters.findById(VotersServiceImpl.AGE_UPPER_SP_ID)).thenReturn(Optional.of(ageParameter("invalid")));

        JPAQuery<Voters> query = new JPAQuery<Voters>(entityManager, JPQLTemplates.DEFAULT).from(QVoters.voters);
        Voters deceasedVoter = voter(1L, "  Sample ", "First", "1 Example Street");
        Voters excludedVoter = voter(2L, "Other", "Sample", null);
        final Voters eligibleVoter = voter(3L, "Other", "Sample", "2 Example Street");
        when(voterResults.getResultList())
            .thenReturn(new ArrayList<>(List.of(deceasedVoter, excludedVoter, eligibleVoter)));
        JPAQuery<ExcludedVoters> excludedQuery =
            new JPAQuery<ExcludedVoters>(entityManager, JPQLTemplates.DEFAULT).from(QExcludedVoters.excludedVoters);
        when(entityManager.createQuery(anyString())).thenReturn(voterResults, excludedResults);
        when(excludedResults.getResultList()).thenReturn(List.of(excluded));

        PoolCreateRequestDto request = new PoolCreateRequestDto();
        request.setStartDate(ATTENDANCE);
        request.setPostcodes(List.of(CATCHMENT));
        request.setCitizensToSummon(10);
        request.setCatchmentArea("415");

        try (MockedConstruction<JPAQueryFactory> factories = queryFactories(query, excludedQuery)) {
            assertThat(service.getVoters(request)).containsExactly(eligibleVoter);
            assertThat(query.getMetadata().getWhere()).isEqualTo(
                voterPredicate(ATTENDANCE.minusYears(76), ATTENDANCE.minusYears(20)));
            assertThat(query.getMetadata().getModifiers().getLimit()).isEqualTo(14L);
            assertThat(factories.constructed()).hasSize(2);
        }
    }

    @Test
    void excludesFlaggedVotersFromCoronerSelection() {
        LocalDate today = LocalDate.now();
        JPAQuery<Voters> query = new JPAQuery<Voters>(entityManager, JPQLTemplates.DEFAULT).from(QVoters.voters);
        when(voterResults.getResultList()).thenReturn(new ArrayList<>());
        JPAQuery<ExcludedVoters> excludedQuery =
            new JPAQuery<ExcludedVoters>(entityManager, JPQLTemplates.DEFAULT).from(QExcludedVoters.excludedVoters);
        when(entityManager.createQuery(anyString())).thenReturn(voterResults, excludedResults);
        when(excludedResults.getResultList()).thenReturn(List.of());

        try (MockedConstruction<JPAQueryFactory> factories = queryFactories(query, excludedQuery)) {
            assertThat(service.getVotersForCoronerPool(CATCHMENT, 5, "415")).isEmpty();
            assertThat(query.getMetadata().getWhere()).isEqualTo(
                voterPredicate(today.minusYears(76), today.minusYears(18)).and(QVoters.voters.flags.isNull()));
            assertThat(factories.constructed()).hasSize(2);
        }
    }

    @Test
    void persistsSelectionDatesForTheSuppliedVoters() {
        List<Voters> voters = List.of(voter(1L, "Sample", "First", null), voter(2L, "Other", "Sample", null));
        Date date = Date.valueOf(ATTENDANCE);

        service.markVotersAsSelected(voters, date);

        assertThat(voters).extracting(Voters::getDateSelected1).containsExactly(date, date);
        verify(repository).saveAll(voters);
    }

    @Test
    void skipsWritesWhenNoVotersWereSelected() {
        service.markVotersAsSelected(List.of(), Date.valueOf(ATTENDANCE));

        verifyNoInteractions(repository);
    }

    private static Voters voter(long hash, String firstName, String lastName, String address) {
        Voters voter = new Voters();
        voter.setHashId(hash);
        voter.setFirstName(firstName);
        voter.setLastName(lastName);
        voter.setAddress(address);
        voter.setPostcode(POSTCODE);
        return voter;
    }

    private static SystemParameter ageParameter(String value) {
        SystemParameter parameter = new SystemParameter();
        parameter.setSpValue(value);
        return parameter;
    }

    private static BooleanExpression voterPredicate(LocalDate earliest, LocalDate latest) {
        QVoters voters = QVoters.voters;
        return voters.dateSelected1.isNull()
            .and(voters.dateOfBirth.isNull().or(voters.dateOfBirth.between(earliest, latest)))
            .and(voters.permDisqual.isNull()).and(voters.postcodeStart.in(List.of(CATCHMENT)));
    }

    private static MockedConstruction<JPAQueryFactory> queryFactories(JPAQuery<Voters> voters,
                                                                    JPAQuery<ExcludedVoters> excluded) {
        return mockConstruction(JPAQueryFactory.class, (factory, context) -> {
            if (context.getCount() == 1) {
                when(factory.selectFrom(QVoters.voters)).thenReturn(voters);
            } else {
                when(factory.selectFrom(QExcludedVoters.excludedVoters)).thenReturn(excluded);
            }
        });
    }
}
