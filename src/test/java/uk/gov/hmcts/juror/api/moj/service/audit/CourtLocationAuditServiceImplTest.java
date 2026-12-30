package uk.gov.hmcts.juror.api.moj.service.audit;

import jakarta.persistence.EntityManager;
import org.hibernate.envers.AuditReader;
import org.hibernate.envers.AuditReaderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.moj.audit.dto.TransportLimitAuditRecord;
import uk.gov.hmcts.juror.api.moj.domain.RevisionInfo;
import uk.gov.hmcts.juror.api.moj.repository.CourtLocationRepository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.UnusedLocalVariable"})
class CourtLocationAuditServiceImplTest {
    private static final String COURT_CODE = "415";
    private static final String OTHER_COURT_CODE = "416";

    @Mock
    private EntityManager entityManager;
    @Mock
    private CourtLocationRepository courtRepository;
    @Mock
    private AuditReader reader;
    @InjectMocks
    private CourtLocationAuditServiceImpl service;

    @Test
    void retrievesLimitChangesInRevisionOrderAndIgnoresScaleOnlyChanges() {
        CourtLocation currentCourt = court(COURT_CODE, "18", null);
        currentCourt.setLocCourtName("Example Crown Court");
        when(courtRepository.findById(COURT_CODE)).thenReturn(Optional.of(currentCourt));

        RevisionInfo revision = RevisionInfo.builder().timestamp(1_735_689_600_000L).changedBy("test-user").build();
        when(reader.getRevisions(CourtLocation.class, COURT_CODE)).thenReturn(List.of(1, 2, 3, 4));
        when(reader.find(CourtLocation.class, COURT_CODE, 1)).thenReturn(court(COURT_CODE, "12.50", "6"));
        when(reader.find(CourtLocation.class, COURT_CODE, 2)).thenReturn(court(COURT_CODE, "12.5", "6.00"));
        when(reader.find(CourtLocation.class, COURT_CODE, 3)).thenReturn(currentCourt);
        when(reader.findRevision(RevisionInfo.class, 1)).thenReturn(revision);
        when(reader.findRevision(RevisionInfo.class, 2)).thenReturn(revision);
        when(reader.findRevision(RevisionInfo.class, 3)).thenReturn(revision);

        try (MockedStatic<AuditReaderFactory> factory = auditReader()) {
            List<TransportLimitAuditRecord> history = service.getTransportLimitAuditHistory(COURT_CODE);

            assertThat(history).extracting(TransportLimitAuditRecord::getRevisionNumber).containsExactly(1L, 3L);
            assertThat(history.getFirst().getPublicTransportPreviousValue()).isNull();
            assertThat(history.getFirst().getPublicTransportCurrentValue()).isEqualByComparingTo("12.50");
            TransportLimitAuditRecord latest = history.getLast();
            assertThat(latest.getCourtName()).isEqualTo("Example Crown Court");
            assertThat(latest.getChangedBy()).isEqualTo("test-user");
            assertThat(latest.getChangeDateTime()).isEqualTo(revision.getRevisionDate());
            assertThat(latest.getPublicTransportPreviousValue()).isEqualByComparingTo("12.5");
            assertThat(latest.getPublicTransportCurrentValue()).isEqualByComparingTo("18");
            assertThat(latest.getTaxiPreviousValue()).isEqualByComparingTo("6");
            assertThat(latest.getTaxiCurrentValue()).isNull();
            assertThat(service.getLatestTransportLimitChange(COURT_CODE)).isEqualTo(latest);
        }
    }

    @Test
    void combinesHistoriesAndFallsBackToTheShortCourtName() {
        CourtLocation first = court(COURT_CODE, null, "20");
        first.setName("Example");
        CourtLocation second = court(OTHER_COURT_CODE, null, null);
        when(courtRepository.findAll()).thenReturn(List.of(first, second));
        when(courtRepository.findById(COURT_CODE)).thenReturn(Optional.of(first));
        when(reader.getRevisions(CourtLocation.class, COURT_CODE)).thenReturn(List.of(7));
        when(reader.getRevisions(CourtLocation.class, OTHER_COURT_CODE)).thenReturn(List.of());
        when(reader.find(CourtLocation.class, COURT_CODE, 7)).thenReturn(first);
        when(reader.findRevision(RevisionInfo.class, 7)).thenReturn(
            RevisionInfo.builder().timestamp(1_735_689_600_000L).build());

        try (MockedStatic<AuditReaderFactory> factory = auditReader()) {
            assertThat(service.getAllTransportLimitAuditHistory()).singleElement().satisfies(record -> {
                assertThat(record.getLocCode()).isEqualTo(COURT_CODE);
                assertThat(record.getCourtName()).isEqualTo("Example");
                assertThat(record.getTaxiCurrentValue()).isEqualByComparingTo("20");
            });
            assertThat(service.getLatestTransportLimitChange(OTHER_COURT_CODE)).isNull();
        }
    }

    @Test
    void usesTheCourtCodeWhenTheCourtIsMissingFromTheCurrentTable() {
        when(reader.getRevisions(CourtLocation.class, COURT_CODE)).thenReturn(List.of(1));
        when(reader.find(CourtLocation.class, COURT_CODE, 1)).thenReturn(court(COURT_CODE, null, "15"));
        when(reader.findRevision(RevisionInfo.class, 1)).thenReturn(
            RevisionInfo.builder().timestamp(1_735_689_600_000L).build());

        try (MockedStatic<AuditReaderFactory> factory = auditReader()) {
            assertThat(service.getLatestTransportLimitChange(COURT_CODE).getCourtName()).isEqualTo(COURT_CODE);
        }
    }

    private MockedStatic<AuditReaderFactory> auditReader() {
        MockedStatic<AuditReaderFactory> factory = mockStatic(AuditReaderFactory.class);
        factory.when(() -> AuditReaderFactory.get(entityManager)).thenReturn(reader);
        return factory;
    }

    private static CourtLocation court(String code, String publicTransport, String taxi) {
        CourtLocation court = new CourtLocation();
        court.setLocCode(code);
        court.setPublicTransportSoftLimit(publicTransport == null ? null : new BigDecimal(publicTransport));
        court.setTaxiSoftLimit(taxi == null ? null : new BigDecimal(taxi));
        return court;
    }
}
