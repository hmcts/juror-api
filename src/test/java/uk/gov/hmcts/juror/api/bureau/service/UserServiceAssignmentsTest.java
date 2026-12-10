package uk.gov.hmcts.juror.api.bureau.service;

import com.querydsl.core.types.Predicate;
import com.querydsl.core.types.dsl.BooleanExpression;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.juror.api.bureau.controller.request.AssignmentsMultiRequestDto;
import uk.gov.hmcts.juror.api.bureau.controller.request.ReassignResponsesDto;
import uk.gov.hmcts.juror.api.bureau.controller.response.AssignmentsListDto;
import uk.gov.hmcts.juror.api.bureau.controller.response.StaffDto;
import uk.gov.hmcts.juror.api.bureau.controller.response.StaffListDto;
import uk.gov.hmcts.juror.api.bureau.exception.ReassignException;
import uk.gov.hmcts.juror.api.juror.domain.CourtLocation;
import uk.gov.hmcts.juror.api.juror.domain.JurorResponseQueries;
import uk.gov.hmcts.juror.api.juror.domain.ProcessingStatus;
import uk.gov.hmcts.juror.api.moj.domain.JurorPool;
import uk.gov.hmcts.juror.api.moj.domain.PoolRequest;
import uk.gov.hmcts.juror.api.moj.domain.QJuror;
import uk.gov.hmcts.juror.api.moj.domain.User;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.DigitalResponse;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.JurorResponseCommon;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.ReplyType;
import uk.gov.hmcts.juror.api.moj.domain.jurorresponse.UserJurorResponseAudit;
import uk.gov.hmcts.juror.api.moj.enumeration.ReplyMethod;
import uk.gov.hmcts.juror.api.moj.repository.JurorPoolRepository;
import uk.gov.hmcts.juror.api.moj.repository.UserRepository;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorDigitalResponseRepositoryMod;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorPaperResponseRepositoryMod;
import uk.gov.hmcts.juror.api.moj.repository.jurorresponse.JurorResponseCommonRepositoryMod;
import uk.gov.hmcts.juror.api.moj.repository.staff.UserJurorResponseAuditRepository;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.juror.api.JurorDigitalApplication.AUTO_USER;
import static uk.gov.hmcts.juror.api.bureau.domain.UserQueries.active;
import static uk.gov.hmcts.juror.api.bureau.domain.UserQueries.inactive;
import static uk.gov.hmcts.juror.api.bureau.domain.UserQueries.sortNameAsc;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.CouplingBetweenObjects"})
class UserServiceAssignmentsTest {

    private static final String JUROR = "123456789";
    private static final String SECOND_JUROR = "123456780";
    private static final String CURRENT_STAFF = "previous-officer";
    private static final String NEW_STAFF = "new-officer";
    private static final String AUDITOR = "manager";
    private static final String COURT = "415";
    private static final List<ProcessingStatus> PENDING = List.of(
        ProcessingStatus.AWAITING_CONTACT, ProcessingStatus.AWAITING_COURT_REPLY,
        ProcessingStatus.AWAITING_TRANSLATION);
    private static final List<ProcessingStatus> OPEN = List.of(
        ProcessingStatus.AWAITING_CONTACT, ProcessingStatus.AWAITING_COURT_REPLY,
        ProcessingStatus.AWAITING_TRANSLATION, ProcessingStatus.TODO);

    @Mock
    private UserRepository users;
    @Mock
    private UserJurorResponseAuditRepository audit;
    @Mock
    private JurorPoolRepository pools;
    @Mock
    private EntityManager entityManager;
    @Mock
    private JurorResponseCommonRepositoryMod common;
    @Mock
    private JurorPaperResponseRepositoryMod paper;
    @Mock
    private JurorDigitalResponseRepositoryMod digital;

    private UserServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new UserServiceImpl(users, audit, pools, entityManager,
            new BureauTransformsServiceImpl(mock(UrgencyService.class)), common, paper, digital);
    }

    @Test
    void listsActiveAndInactiveStaffSeparately() {
        when(users.findAll(active(), sortNameAsc())).thenReturn(List.of(user(NEW_STAFF)));
        when(users.findAll(inactive(), sortNameAsc()))
            .thenReturn(List.of(User.builder().username(CURRENT_STAFF).active(false).build()));

        StaffListDto.StaffListDataDto staff = service.getAll().getData();

        assertThat(staff.getActiveStaff()).extracting(StaffDto::getLogin).containsExactly(NEW_STAFF);
        assertThat(staff.getInactiveStaff()).extracting(StaffDto::getLogin).containsExactly(CURRENT_STAFF);
    }

    @Test
    void mapsAssignedAndUnassignedResponsesAndOmitsMissingRecords() {
        JurorResponseCommon assigned = JurorResponseCommon.builder().jurorNumber(JUROR).version(3).title("Ms")
            .firstName("Sample").lastName("Juror").staff(user(CURRENT_STAFF)).build();
        JurorResponseCommon unassigned = JurorResponseCommon.builder().jurorNumber(SECOND_JUROR).version(1)
            .lastName("Example").build();
        List<String> numbers = List.of(JUROR, SECOND_JUROR, "123456781");
        when(common.findByJurorNumberIn(numbers)).thenReturn(List.of(assigned, unassigned));

        AssignmentsListDto result = service.getStaffAssignments(new AssignmentsMultiRequestDto(numbers), AUDITOR);

        assertThat(result.getData()).extracting(AssignmentsListDto.AssignmentListDataDto::getJurorNumber,
            AssignmentsListDto.AssignmentListDataDto::getJurorName,
            AssignmentsListDto.AssignmentListDataDto::getAssignedTo)
            .containsExactly(tuple(JUROR, "Ms Sample Juror", CURRENT_STAFF), tuple(SECOND_JUROR, "Example", null));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void automaticallyAssignsAnUrgentResponseOnlyWhenCourtStaffAreAvailable(boolean staffAvailable) {
        final DigitalResponse response = DigitalResponse.builder().jurorNumber(JUROR).urgent(true)
            .replyType(new ReplyType(ReplyMethod.DIGITAL.getDescription(), "Digital")).build();
        CourtLocation court = new CourtLocation();
        court.setLocCode(COURT);
        PoolRequest request = new PoolRequest();
        request.setCourtLocation(court);
        JurorPool jurorPool = new JurorPool();
        jurorPool.setPool(request);
        User assignee = user(NEW_STAFF);
        when(common.findByJurorNumber(JUROR)).thenReturn(response);
        when(pools.findOne(QJuror.juror.jurorNumber.eq(JUROR))).thenReturn(Optional.of(jurorPool));
        when(users.findUsersByCourt(entityManager, COURT)).thenReturn(staffAvailable ? List.of(assignee) : List.of());

        if (staffAvailable) {
            User automaticUser = user(AUTO_USER);
            when(users.findByUsername(AUTO_USER)).thenReturn(automaticUser);
            service.assignUrgentResponse(response);

            assertThat(response.getStaff()).isSameAs(assignee);
            assertThat(response.getStaffAssignmentDate()).isNotNull();
            verify(digital).save(response);
            ArgumentCaptor<UserJurorResponseAudit> change = ArgumentCaptor.forClass(UserJurorResponseAudit.class);
            verify(audit).save(change.capture());
            assertThat(change.getValue().getAssignedTo()).isSameAs(assignee);
            assertThat(change.getValue().getAssignedBy()).isSameAs(automaticUser);
        } else {
            service.assignUrgentResponse(response);

            assertThat(response.getStaff()).isNull();
            verifyNoInteractions(digital, audit);
        }
    }

    @Test
    void rejectsAutomaticAssignmentForANonUrgentResponse() {
        assertThatThrownBy(() -> service.assignUrgentResponse(DigitalResponse.builder().jurorNumber(JUROR).build()))
            .isInstanceOf(StaffAssignmentException.class);
        verifyNoInteractions(common, users, digital, audit);
    }

    @Test
    void movesUrgentAndPendingResponsesAndUnassignsTheTodoBacklog() {
        User old = user(CURRENT_STAFF);
        User replacement = user(NEW_STAFF);
        User auditor = user(AUDITOR);
        when(users.findByUsername(CURRENT_STAFF)).thenReturn(old);
        when(users.findByUsername(NEW_STAFF)).thenReturn(replacement);
        when(users.findByUsername(AUDITOR)).thenReturn(auditor);
        BooleanExpression urgentFilter = filter(OPEN, true);
        BooleanExpression pendingFilter = filter(PENDING, false);
        BooleanExpression todoFilter = filter(List.of(ProcessingStatus.TODO), false);
        DigitalResponse urgent = DigitalResponse.builder().jurorNumber(JUROR).staff(old).urgent(true).build();
        DigitalResponse pending = DigitalResponse.builder().jurorNumber(SECOND_JUROR).staff(old).build();
        DigitalResponse todo = DigitalResponse.builder().jurorNumber("123456781").staff(old).build();
        when(digital.count(any(Predicate.class))).thenReturn(1L);
        when(digital.findAll(urgentFilter)).thenReturn(List.of(urgent));
        when(digital.findAll(pendingFilter)).thenReturn(List.of(pending));
        when(digital.findAll(todoFilter)).thenReturn(List.of(todo));
        ReassignResponsesDto request = ReassignResponsesDto.builder().staffToDeactivate(CURRENT_STAFF)
            .urgentsLogin(NEW_STAFF).pendingLogin(NEW_STAFF).build();

        service.reassignResponses(AUDITOR, request);

        assertThat(urgent.getStaff()).isSameAs(replacement);
        assertThat(pending.getStaff()).isSameAs(replacement);
        assertThat(todo.getStaff()).isNull();
        verify(digital).save(urgent);
        verify(digital).save(pending);
        verify(digital).save(todo);
        ArgumentCaptor<UserJurorResponseAudit> changes = ArgumentCaptor.forClass(UserJurorResponseAudit.class);
        verify(audit, times(3)).save(changes.capture());
        assertThat(changes.getAllValues()).extracting(UserJurorResponseAudit::getAssignedBy).containsOnly(auditor);
        assertThat(changes.getAllValues()).extracting(UserJurorResponseAudit::getAssignedTo)
            .containsExactly(replacement, replacement, null);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void requiresANewOwnerForUrgentOrPendingReplies(boolean urgent) {
        when(users.findByUsername(CURRENT_STAFF)).thenReturn(user(CURRENT_STAFF));
        when(digital.count(any(Predicate.class))).thenAnswer(invocation ->
            filter(urgent ? OPEN : PENDING, urgent).equals(invocation.getArgument(0)) ? 1L : 0L);

        assertThatThrownBy(() -> service.reassignResponses(AUDITOR,
            ReassignResponsesDto.builder().staffToDeactivate(CURRENT_STAFF).build()))
            .isInstanceOf(ReassignException.UnableToAssignToBacklog.class);
        verify(digital, never()).save(any(DigitalResponse.class));
        verifyNoInteractions(audit);
    }

    private static BooleanExpression filter(List<ProcessingStatus> statuses, boolean urgent) {
        return JurorResponseQueries.byAssignmentAndProcessingStatusAndUrgency(CURRENT_STAFF, statuses, urgent);
    }

    private static User user(String username) {
        return User.builder().username(username).build();
    }
}
