package com.campusconnect.service;

import com.campusconnect.dto.ApplicationDetailsDTO;
import com.campusconnect.entity.Application;
import com.campusconnect.entity.Application.ApplicationStatus;
import com.campusconnect.entity.JobPosting;
import com.campusconnect.entity.StudentProfile;
import com.campusconnect.entity.User;
import com.campusconnect.exception.BadRequestException;
import com.campusconnect.exception.ResourceNotFoundException;
import com.campusconnect.repository.ApplicationRepository;
import com.campusconnect.repository.JobPostingRepository;
import com.campusconnect.repository.StudentProfileRepository;
import com.campusconnect.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ApplicationService {

    private final ApplicationRepository applicationRepository;
    private final JobPostingRepository jobPostingRepository;
    private final UserRepository userRepository;
    private final StudentProfileRepository studentProfileRepository;
    private final SkillMatchService skillMatchService;
    private final EmailService emailService;

    @Transactional
    public Application apply(Long studentUserId, Long jobId, String coverLetter) {
        if (applicationRepository.existsByStudentIdAndJobId(studentUserId, jobId)) {
            throw new BadRequestException("You have already applied for this job.");
        }

        User student = userRepository.findById(studentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", studentUserId));
        JobPosting job = jobPostingRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("JobPosting", "id", jobId));

        if (job.getStatus() != JobPosting.JobStatus.ACTIVE) {
            throw new BadRequestException("This job posting is no longer accepting applications.");
        }

        if (job.getApplicationDeadline() != null && job.getApplicationDeadline().isBefore(java.time.LocalDate.now())) {
            throw new BadRequestException("The application deadline for this job has passed.");
        }

        int score = 0;
        StudentProfile profile = studentProfileRepository.findByUserId(studentUserId).orElse(null);
        if (profile != null) {
            score = skillMatchService.computeScore(profile, job);
        }

        Application application = Application.builder()
                .student(student)
                .job(job)
                .coverLetter(coverLetter)
                .skillMatchScore(score)
                .status(ApplicationStatus.APPLIED)
                .build();

        return applicationRepository.save(application);
    }

    @Transactional(readOnly = true)
    public Page<Application> getStudentApplications(Long studentUserId, Pageable pageable) {
        return applicationRepository.findByStudentId(studentUserId, pageable);
    }

    @Transactional(readOnly = true)
    public Page<Application> getJobApplications(Long jobId, Pageable pageable) {
        return applicationRepository.findByJobId(jobId, pageable);
    }

    /**
     * Phase 3: Rich applicant view for recruiters — includes full StudentProfile
     * data in each entry so no second request is needed.
     *
     * BUG-03 FIX: Added recruiterId parameter so the service can verify the job
     * belongs to the requesting recruiter before returning applicant data.
     */
    @Transactional(readOnly = true)
    public Page<ApplicationDetailsDTO> getJobApplicationsWithDetails(
            Long jobId, Long recruiterId, Pageable pageable) {
        JobPosting job = jobPostingRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("JobPosting", "id", jobId));
        if (!job.getRecruiter().getId().equals(recruiterId)) {
            throw new AccessDeniedException(
                    "You are not authorized to view applicants for this job.");
        }
        Page<Application> apps = applicationRepository.findByJobId(jobId, pageable);
        List<ApplicationDetailsDTO> dtos = apps.getContent().stream()
                .map(this::toDetailsDTO)
                .collect(Collectors.toList());
        return new PageImpl<>(dtos, pageable, apps.getTotalElements());
    }

    private ApplicationDetailsDTO toDetailsDTO(Application app) {
        User student = app.getStudent();
        StudentProfile profile = studentProfileRepository.findByUserId(student.getId()).orElse(null);

        List<String> skills = List.of();
        if (profile != null && profile.getSkills() != null && !profile.getSkills().isBlank()) {
            skills = Arrays.stream(profile.getSkills().split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .collect(Collectors.toList());
        }

        boolean profileComplete = profile != null && profile.isProfileComplete();

        return ApplicationDetailsDTO.builder()
                .applicationId(app.getId())
                .status(app.getStatus())
                .skillMatchScore(app.getSkillMatchScore())
                .coverLetter(app.getCoverLetter())
                .recruiterNotes(app.getRecruiterNotes())
                .appliedAt(app.getAppliedAt())
                .studentId(student.getId())
                .studentFirstName(student.getFirstName())
                .studentLastName(student.getLastName())
                .studentEmail(student.getEmail())
                .studentUsername(student.getUsername())
                .college(profile != null ? profile.getCollege() : null)
                .degree(profile != null ? profile.getDegree() : null)
                .branch(profile != null ? profile.getBranch() : null)
                .graduationYear(profile != null ? profile.getGraduationYear() : null)
                .cgpa(profile != null ? profile.getCgpa() : null)
                .skills(skills)
                .bio(profile != null ? profile.getBio() : null)
                .linkedinUrl(profile != null ? profile.getLinkedinUrl() : null)
                .githubUrl(profile != null ? profile.getGithubUrl() : null)
                .portfolioUrl(profile != null ? profile.getPortfolioUrl() : null)
                .hasResume(profile != null && profile.getResumePath() != null)
                .resumeOriginalName(profile != null ? profile.getResumeOriginalName() : null)
                .profileComplete(profileComplete)
                .build();
    }

    @Transactional
    public Application updateStatus(Long applicationId, Long recruiterId,
                                    ApplicationStatus status, String notes) {
        if (status == null) {
            throw new BadRequestException("Application status must not be null.");
        }
        Application app = applicationRepository.findById(applicationId)
                .orElseThrow(() -> new ResourceNotFoundException("Application", "id", applicationId));

        // BUG-06 FIX: verify the application belongs to a job owned by this recruiter
        if (recruiterId != null
                && !app.getJob().getRecruiter().getId().equals(recruiterId)) {
            throw new AccessDeniedException(
                    "You are not authorized to update the status of this application.");
        }

        ApplicationStatus previousStatus = app.getStatus();
        app.setStatus(status);
        if (notes != null) app.setRecruiterNotes(notes);
        
        Application savedApp = applicationRepository.save(app);
        
        // Only send status-update notification when the status actually changed
        // (saving internal notes alone should not email the candidate).
        if (previousStatus != status) {
            try {
                emailService.sendApplicationStatusUpdateEmail(
                    savedApp.getStudent().getEmail(),
                    savedApp.getStudent().getFirstName(),
                    savedApp.getJob().getCompanyName(),
                    status.name()
                );
            } catch (Exception e) {
                // Log but do not fail the transaction
                log.error("Failed to send email notification: {}", e.getMessage());
            }
        }
        
        return savedApp;
    }

    public Application getById(Long id) {
        return applicationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Application", "id", id));
    }
}
