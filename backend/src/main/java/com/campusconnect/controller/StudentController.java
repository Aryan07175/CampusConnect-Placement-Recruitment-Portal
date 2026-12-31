package com.campusconnect.controller;

import com.campusconnect.dto.InterviewDTO;
import com.campusconnect.dto.StudentProfileRequest;
import com.campusconnect.entity.Application;
import com.campusconnect.entity.JobPosting;
import com.campusconnect.entity.StudentProfile;
import com.campusconnect.security.UserDetailsImpl;
import com.campusconnect.service.ApplicationService;
import com.campusconnect.service.InterviewService;
import com.campusconnect.service.JobPostingService;
import com.campusconnect.service.StudentProfileService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/student")
@PreAuthorize("hasRole('STUDENT')")
@RequiredArgsConstructor
public class StudentController {

    @org.springframework.beans.factory.annotation.Value("${app.upload.dir:uploads/resumes}")
    private String uploadDir;

    private final StudentProfileService profileService;
    private final JobPostingService jobPostingService;
    private final ApplicationService applicationService;
    private final InterviewService interviewService;

    // ── Profile ───────────────────────────────────────────────────────────

    @GetMapping("/profile")
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    // BUG-10 FIX: without @Transactional the Hibernate session closes before
    // Jackson serializes the lazy-loaded `user` field on StudentProfile,
    // causing LazyInitializationException in certain configurations.
    public ResponseEntity<StudentProfile> getProfile(@AuthenticationPrincipal UserDetailsImpl user) {
        return ResponseEntity.ok(profileService.getProfile(user.getId()));
    }

    @PutMapping("/profile")
    public ResponseEntity<StudentProfile> upsertProfile(
            @AuthenticationPrincipal UserDetailsImpl user,
            @Valid @RequestBody StudentProfileRequest req) {
        return ResponseEntity.ok(profileService.upsertProfile(user.getId(), req));
    }

    @PostMapping(value = "/profile/resume", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<StudentProfile> uploadResume(
            @AuthenticationPrincipal UserDetailsImpl user,
            @RequestParam("file") MultipartFile file) throws IOException {
        return ResponseEntity.ok(profileService.uploadResume(user.getId(), file));
    }

    @GetMapping("/profile/resume")
    public ResponseEntity<org.springframework.core.io.Resource> getResume(
            @AuthenticationPrincipal UserDetailsImpl user) throws IOException {
        StudentProfile profile = profileService.getProfile(user.getId());
        if (profile.getResumePath() == null) {
            throw new com.campusconnect.exception.ResourceNotFoundException("Resume", "userId", user.getId());
        }
        java.nio.file.Path uploadRoot = java.nio.file.Paths.get(uploadDir).toAbsolutePath().normalize();
        java.nio.file.Path path = java.nio.file.Paths.get(profile.getResumePath()).toAbsolutePath().normalize();
        if (!path.startsWith(uploadRoot) || !java.nio.file.Files.exists(path)) {
            throw new com.campusconnect.exception.ResourceNotFoundException("Resume file", "userId", user.getId());
        }
        org.springframework.core.io.Resource resource = new org.springframework.core.io.UrlResource(path.toUri());
        String filename = profile.getResumeOriginalName() != null ? profile.getResumeOriginalName() : "resume.pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + filename + "\"")
                .body(resource);
    }

    // ── Job Listings ──────────────────────────────────────────────────────

    @GetMapping("/jobs")
    public ResponseEntity<Page<JobPosting>> browseJobs(
            @RequestParam(required = false) String keyword,
            @PageableDefault(size = 12, sort = "createdAt") Pageable pageable) {
        return ResponseEntity.ok(jobPostingService.getActiveJobs(keyword, pageable));
    }

    @GetMapping("/jobs/{id}")
    public ResponseEntity<JobPosting> getJob(@PathVariable Long id) {
        return ResponseEntity.ok(jobPostingService.getActiveById(id));
    }

    // ── Applications ──────────────────────────────────────────────────────

    @PostMapping("/jobs/{jobId}/apply")
    public ResponseEntity<Application> apply(
            @AuthenticationPrincipal UserDetailsImpl user,
            @PathVariable Long jobId,
            @RequestBody(required = false) Map<String, String> body) {
        String coverLetter = body != null ? body.get("coverLetter") : null;
        return ResponseEntity.ok(applicationService.apply(user.getId(), jobId, coverLetter));
    }

    @GetMapping("/applications")
    public ResponseEntity<Page<Application>> myApplications(
            @AuthenticationPrincipal UserDetailsImpl user,
            @PageableDefault(size = 10, sort = "appliedAt", direction = org.springframework.data.domain.Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(applicationService.getStudentApplications(user.getId(), pageable));
    }

    // ── Interviews ───────────────────────────────────────────────

    @GetMapping("/interviews")
    public ResponseEntity<List<InterviewDTO>> myUpcomingInterviews(
            @AuthenticationPrincipal UserDetailsImpl user) {
        return ResponseEntity.ok(interviewService.getUpcomingForStudent(user.getId()));
    }
}
