package uk.gov.hmcts.juror.api.jurorer.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import uk.gov.hmcts.juror.api.jurorer.controller.LaNotFoundException;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.DashboardInfoDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.DeadlineDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.FileUploadRequestDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.UploadHistoryDto;
import uk.gov.hmcts.juror.api.jurorer.controller.dto.UploadStatusDto;
import uk.gov.hmcts.juror.api.jurorer.domain.Deadline;
import uk.gov.hmcts.juror.api.jurorer.domain.FileUploads;
import uk.gov.hmcts.juror.api.jurorer.domain.LaUser;
import uk.gov.hmcts.juror.api.jurorer.domain.LocalAuthority;
import uk.gov.hmcts.juror.api.jurorer.domain.UploadStatus;
import uk.gov.hmcts.juror.api.jurorer.repository.DeadlineRepository;
import uk.gov.hmcts.juror.api.jurorer.repository.FileUploadsRepository;
import uk.gov.hmcts.juror.api.jurorer.repository.LocalAuthorityRepository;
import uk.gov.hmcts.juror.api.moj.utils.SecurityUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings({"PMD.ExcessiveImports", "PMD.TooManyMethods", "PMD.UnusedLocalVariable"})
class UploadServiceImplTest {
    private static final String LA_CODE = "001";
    private static final String OPERATOR = "operator@example.test";
    private static final String FILENAME = "sample-register.csv";
    private static final LocalDateTime UPLOAD_TIME = LocalDateTime.of(2026, 3, 2, 10, 30);

    @Mock
    private DeadlineRepository deadlineRepository;
    @Mock
    private LocalAuthorityRepository authorityRepository;
    @Mock
    private FileUploadsRepository uploadsRepository;
    @Mock
    private LaUserService userService;
    @InjectMocks
    private UploadServiceImpl service;

    private LocalAuthority authority;

    @BeforeEach
    void setUp() {
        authority = LocalAuthority.builder().laCode(LA_CODE).laName("Example Authority").active(true)
            .uploadStatus(UploadStatus.NOT_UPLOADED).build();
    }

    @Test
    void dashboardReportsDaysRemainingAndTheLastUploadDate() {
        LocalDate deadline = LocalDate.now().plusDays(7);
        when(deadlineRepository.getCurrentDeadline()).thenReturn(Optional.of(Deadline.builder()
            .deadlineDate(deadline).build()));
        when(uploadsRepository.findTopByLocalAuthority_LaCodeOrderByUploadDateDesc(LA_CODE))
            .thenReturn(Optional.of(upload()));
        givenUser(authority);

        try (MockedStatic<SecurityUtil> security = localAuthorityLogin()) {
            DashboardInfoDto result = service.getDashboardInfo(OPERATOR);

            assertThat(result.getDeadlineDate()).isEqualTo(deadline);
            assertThat(result.getDaysRemaining()).isEqualTo(7);
            assertThat(result.getLastUploadDate()).isEqualTo(UPLOAD_TIME.toLocalDate());
            assertThat(result.getUploadStatus()).isEqualTo("NOT_UPLOADED");
        }
    }

    @Test
    void usesTheDefaultHistoryLimitAndMapsTheStoredUpload() {
        givenUser(authority);
        when(uploadsRepository.countByLaCode(LA_CODE)).thenReturn(14L);
        when(uploadsRepository.findByLaCodeOrderByUploadDateDesc(LA_CODE, PageRequest.of(0, 10)))
            .thenReturn(List.of(upload()));

        try (MockedStatic<SecurityUtil> security = localAuthorityLogin()) {
            UploadHistoryDto result = service.getUploadHistory(OPERATOR);

            assertThat(result.getTotalUploads()).isEqualTo(14);
            assertThat(result.getRecentUploads()).singleElement().satisfies(upload -> {
                assertThat(upload.getId()).isEqualTo(1L);
                assertThat(upload.getFilename()).isEqualTo(FILENAME);
                assertThat(upload.getFileSizeFormatted()).isEqualTo("128 B");
                assertThat(upload.getUploadedBy()).isEqualTo(OPERATOR);
                assertThat(upload.getUploadDate()).isEqualTo(UPLOAD_TIME);
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"-1, true", "0, false", "1, false"})
    void reportsTheDeadlineAsPassedOnlyAfterItsDate(int daysUntilDeadline, boolean deadlinePassed) {
        LocalDate today = LocalDate.now();
        LocalDate deadline = today.plusDays(daysUntilDeadline);
        LocalDate start = deadline.minusDays(7);
        when(deadlineRepository.getCurrentDeadline()).thenReturn(Optional.of(Deadline.builder()
            .deadlineDate(deadline).uploadStartDate(start).build()));

        DeadlineDto result = service.getDeadlineInfo();

        assertThat(result.getDaysRemaining()).isEqualTo(daysUntilDeadline);
        assertThat(result.isDeadlinePassed()).isEqualTo(deadlinePassed);
        assertThat(result.getUploadStartDate()).isEqualTo(start);
    }

    @Test
    void returnsNoCountdownWhenTheDeadlineIsMissing() {
        DeadlineDto result = service.getDeadlineInfo();

        assertThat(result.getDeadlineDate()).isNull();
        assertThat(result.getDaysRemaining()).isNull();
        assertThat(result.isDeadlinePassed()).isFalse();
    }

    @Test
    void returnsTheSameStatusForAnAuthorityLookupAndItsUser() {
        when(authorityRepository.findByLaCode(LA_CODE)).thenReturn(Optional.of(authority));
        givenUser(authority);

        try (MockedStatic<SecurityUtil> security = localAuthorityLogin()) {
            UploadStatusDto result = service.getUploadStatus(LA_CODE);

            assertThat(result.getLaCode()).isEqualTo(LA_CODE);
            assertThat(result.getLaName()).isEqualTo("Example Authority");
            assertThat(result.getIsActive()).isTrue();
            assertThat(result.getUploadStatus()).isEqualTo("NOT_UPLOADED");
            assertThat(service.getUploadStatusForUser(OPERATOR)).isEqualTo(result);
        }
    }

    @Test
    void rejectsAnUnknownAuthorityCode() {
        assertThatExceptionOfType(LaNotFoundException.class).isThrownBy(() -> service.getUploadStatus(LA_CODE))
            .withMessageContaining(LA_CODE);
    }

    @Test
    void rejectsUserRequestsWhenTheUserHasNoAuthority() {
        givenUser(null);

        try (MockedStatic<SecurityUtil> security = localAuthorityLogin()) {
            assertThatExceptionOfType(LaNotFoundException.class)
                .isThrownBy(() -> service.getDashboardInfo(OPERATOR));
            assertThatExceptionOfType(LaNotFoundException.class)
                .isThrownBy(() -> service.getUploadHistory(OPERATOR, 3));
            assertThatExceptionOfType(LaNotFoundException.class)
                .isThrownBy(() -> service.getUploadStatusForUser(OPERATOR));
        }
        verifyNoInteractions(uploadsRepository);
    }

    @Test
    void savesTheFileMetadataAndMarksTheAuthorityAsUploaded() {
        givenUser(authority);
        when(authorityRepository.findByLaCode(LA_CODE)).thenReturn(Optional.of(authority));
        when(uploadsRepository.save(any(FileUploads.class))).thenAnswer(invocation -> invocation.getArgument(0));

        try (MockedStatic<SecurityUtil> security = localAuthorityLogin()) {
            service.processFileUpload(OPERATOR, FileUploadRequestDto.builder().filename(FILENAME).fileFormat("CSV")
                .fileSizeBytes(128L).otherInformation("Synthetic register").build());
        }

        ArgumentCaptor<FileUploads> savedUpload = ArgumentCaptor.forClass(FileUploads.class);
        verify(uploadsRepository).save(savedUpload.capture());
        assertThat(savedUpload.getValue().getFilename()).isEqualTo(FILENAME);
        assertThat(savedUpload.getValue().getFileFormat()).isEqualTo("CSV");
        assertThat(savedUpload.getValue().getOtherInformation()).isEqualTo("Synthetic register");
        assertThat(savedUpload.getValue().getFileSizeBytes()).isEqualTo(128L);
        assertThat(savedUpload.getValue().getLocalAuthority()).isSameAs(authority);
        assertThat(savedUpload.getValue().getUsername()).isEqualTo(OPERATOR);
        assertThat(savedUpload.getValue().getUploadDate()).isNotNull();

        verify(authorityRepository).save(authority);
        assertThat(authority.getUploadStatus()).isEqualTo(UploadStatus.UPLOADED);
        assertThat(authority.getUpdatedBy()).isEqualTo(OPERATOR);
    }

    @Test
    void doesNotRecordAnUploadForAMissingAuthority() {
        givenUser(authority);

        try (MockedStatic<SecurityUtil> security = localAuthorityLogin()) {
            assertThatExceptionOfType(LaNotFoundException.class)
                .isThrownBy(() -> service.processFileUpload(OPERATOR, new FileUploadRequestDto()));
        }
        verifyNoInteractions(uploadsRepository);
    }

    private void givenUser(LocalAuthority localAuthority) {
        when(userService.findUserByUsernameAndLa(OPERATOR, LA_CODE))
            .thenReturn(LaUser.builder().username(OPERATOR).localAuthority(localAuthority).build());
    }

    private static MockedStatic<SecurityUtil> localAuthorityLogin() {
        MockedStatic<SecurityUtil> security = mockStatic(SecurityUtil.class);
        security.when(SecurityUtil::getActiveLaCode).thenReturn(LA_CODE);
        return security;
    }

    private FileUploads upload() {
        return FileUploads.builder().id(1L).localAuthority(authority).username(OPERATOR).filename(FILENAME)
            .fileSizeBytes(128L).uploadDate(UPLOAD_TIME).fileFormat("CSV").build();
    }
}
