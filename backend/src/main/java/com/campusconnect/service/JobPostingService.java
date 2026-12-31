package com.campusconnect.service;

import com.campusconnect.dto.JobPostingRequest;
import com.campusconnect.entity.JobPosting;
import com.campusconnect.entity.User;
import com.campusconnect.exception.BadRequestException;
import com.campusconnect.exception.ResourceNotFoundException;
import com.campusconnect.repository.ApplicationRepository;
import com.campusconnect.repository.JobPostingRepository;
import com.campusconnect.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.CacheEvict;

@Service
@RequiredArgsConstructor
public class JobPostingService {

    private final JobPostingRepository jobPostingRepository;
    private final UserRepository userRepository;
    private final ApplicationRepository applicationRepository;

    @Transactional(readOnly = true)
    @Cacheable(value = "jobs", key = "(#keyword ?: '') + '-' + #pageable.pageNumber + '-' + #pageable.pageSize + '-' + #pageable.sort.toString()")
    public Page<JobPosting> getActiveJobs(String keyword, Pageable pageable) {
        if (keyword != null && !keyword.isBlank()) {
            return jobPostingRepository.searchActive(keyword.trim(), pageable);
        }
        return jobPostingRepository.findByStatus(JobPosting.JobStatus.ACTIVE, pageable);
    }

    @Transactional(readOnly = true)
    public Page<JobPosting> getPendingJobs(Pageable pageable) {
        return jobPostingRepository.findByStatus(JobPosting.JobStatus.PENDING_APPROVAL, pageable);
    }

    @Transactional(readOnly = true)
    public JobPosting getById(Long id) {
        return jobPostingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("JobPosting", "id", id));
    }

    @Transactional(readOnly = true)
    public JobPosting getActiveById(Long id) {
        JobPosting job = getById(id);
        if (job.getStatus() != JobPosting.JobStatus.ACTIVE) {
            throw new ResourceNotFoundException("JobPosting", "id", id);
        }
        return job;
    }

    @Transactional(readOnly = true)
    public Page<JobPosting> getByRecruiter(Long recruiterId, Pageable pageable) {
        return jobPostingRepository.findByRecruiterId(recruiterId, pageable);
    }

    @Transactional
    @CacheEvict(value = "jobs", allEntries = true)
    public JobPosting create(Long recruiterId, JobPostingRequest req) {
        User recruiter = userRepository.findById(recruiterId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", recruiterId));

        JobPosting job = JobPosting.builder()
                .recruiter(recruiter)
                .title(req.getTitle())
                .companyName(req.getCompanyName())
                .description(req.getDescription())
                .responsibilities(req.getResponsibilities())
                .requirements(req.getRequirements())
                .requiredSkills(req.getRequiredSkills())
                .jobType(req.getJobType())
                .location(req.getLocation())
                .remote(req.getRemote())
                .salaryRange(req.getSalaryRange())
                .applicationDeadline(req.getApplicationDeadline())
                .experienceLevel(req.getExperienceLevel())
                // Recruiters cannot self-approve new jobs to ACTIVE; only allow DRAFT or PENDING_APPROVAL.
                .status(req.getStatus() == JobPosting.JobStatus.DRAFT
                        ? JobPosting.JobStatus.DRAFT
                        : JobPosting.JobStatus.PENDING_APPROVAL)
                .build();

        return jobPostingRepository.save(job);
    }

    @Transactional
    @CacheEvict(value = "jobs", allEntries = true)
    public JobPosting update(Long recruiterId, Long jobId, JobPostingRequest req) {
        JobPosting job = jobPostingRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("JobPosting", "id", jobId));

        if (!job.getRecruiter().getId().equals(recruiterId)) {
            throw new AccessDeniedException("You are not authorized to edit this job posting.");
        }

        if (req.getTitle() != null)               job.setTitle(req.getTitle());
        if (req.getCompanyName() != null)         job.setCompanyName(req.getCompanyName());
        if (req.getDescription() != null)         job.setDescription(req.getDescription());
        if (req.getResponsibilities() != null)    job.setResponsibilities(req.getResponsibilities());
        if (req.getRequirements() != null)        job.setRequirements(req.getRequirements());
        if (req.getRequiredSkills() != null)      job.setRequiredSkills(req.getRequiredSkills());
        if (req.getJobType() != null)             job.setJobType(req.getJobType());
        if (req.getLocation() != null)            job.setLocation(req.getLocation());
        if (req.getRemote() != null)              job.setRemote(req.getRemote());
        if (req.getSalaryRange() != null)         job.setSalaryRange(req.getSalaryRange());
        if (req.getApplicationDeadline() != null) job.setApplicationDeadline(req.getApplicationDeadline());
        if (req.getExperienceLevel() != null)     job.setExperienceLevel(req.getExperienceLevel());
        // BUG-11 FIX: do NOT apply req.getStatus() here — a recruiter could self-approve
        // a PENDING_APPROVAL job by sending status=ACTIVE in the PUT body, bypassing admin review.
        // Status changes must go through the dedicated PATCH /jobs/{jobId}/status endpoint.

        return jobPostingRepository.save(job);
    }

    @Transactional
    @CacheEvict(value = "jobs", allEntries = true)
    public JobPosting updateStatus(Long recruiterId, Long jobId, JobPosting.JobStatus status) {
        JobPosting job = jobPostingRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("JobPosting", "id", jobId));
        if (!job.getRecruiter().getId().equals(recruiterId)) {
            throw new AccessDeniedException("You are not authorized to update this job posting.");
        }
        // BUG-26 FIX: recruiters must not be able to self-approve a job back to ACTIVE.
        // A closed job must go through admin approval again.
        // Map any recruiter-supplied ACTIVE status to PENDING_APPROVAL instead.
        JobPosting.JobStatus safeStatus = status == JobPosting.JobStatus.ACTIVE
                ? JobPosting.JobStatus.PENDING_APPROVAL
                : status;
        job.setStatus(safeStatus);
        return jobPostingRepository.save(job);
    }

    @Transactional
    @CacheEvict(value = "jobs", allEntries = true)
    public JobPosting approveJob(Long jobId) {
        JobPosting job = jobPostingRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("JobPosting", "id", jobId));
        job.setStatus(JobPosting.JobStatus.ACTIVE);
        return jobPostingRepository.save(job);
    }

    @Transactional
    @CacheEvict(value = "jobs", allEntries = true)
    public void delete(Long recruiterId, Long jobId) {
        JobPosting job = jobPostingRepository.findById(jobId)
                .orElseThrow(() -> new ResourceNotFoundException("JobPosting", "id", jobId));
        if (!job.getRecruiter().getId().equals(recruiterId)) {
            throw new AccessDeniedException("You are not authorized to delete this job posting.");
        }
        if (applicationRepository.countByJobId(jobId) > 0) {
            throw new BadRequestException(
                    "Cannot delete a job posting that already has applications. Close it instead.");
        }
        jobPostingRepository.delete(job);
    }
}
