package com.campusconnect.controller;

import com.campusconnect.entity.RecruiterProfile;
import com.campusconnect.entity.User;
import com.campusconnect.repository.ApplicationRepository;
import com.campusconnect.entity.JobPosting;
import com.campusconnect.repository.JobPostingRepository;
import com.campusconnect.repository.UserRepository;
import com.campusconnect.service.JobPostingService;
import com.campusconnect.service.RecruiterProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminController {

    private final UserRepository userRepository;
    private final RecruiterProfileService recruiterProfileService;
    private final JobPostingRepository jobPostingRepository;
    private final ApplicationRepository applicationRepository;
    private final JobPostingService jobPostingService;

    // ── Dashboard Stats (Phase 4: enhanced with rates) ────────────────────

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getDashboardStats() {
        long totalApplications = applicationRepository.count();
        long placed            = applicationRepository.countPlaced();
        long offered           = applicationRepository.countOffered();
        long shortlisted       = applicationRepository.countShortlisted();
        long totalJobs         = jobPostingRepository.count();
        long activeJobs        = jobPostingRepository.countByStatus(
                                     com.campusconnect.entity.JobPosting.JobStatus.ACTIVE);
        Double avgMatch        = applicationRepository.avgSkillMatchScore();
        long uniquePlaced      = applicationRepository.countUniqueStudentsOfferedOrPlaced();

        // Placement rate = (placed / total applications) * 100
        double placementRate = totalApplications > 0
                ? Math.round((placed * 100.0 / totalApplications) * 10) / 10.0
                : 0.0;

        // Offer rate = (offered+placed / total applications) * 100
        double offerRate = totalApplications > 0
                ? Math.round(((offered + placed) * 100.0 / totalApplications) * 10) / 10.0
                : 0.0;

        Map<String, Object> stats = new HashMap<>();
        stats.put("totalUsers",        userRepository.count());
        stats.put("totalJobs",         totalJobs);
        stats.put("activeJobs",        activeJobs);
        stats.put("totalApplications", totalApplications);
        stats.put("totalPlaced",       placed);
        stats.put("totalOffered",      offered);
        stats.put("totalShortlisted",  shortlisted);
        stats.put("avgSkillMatchScore", avgMatch != null ? Math.round(avgMatch) : 0);
        stats.put("uniqueStudentsPlacedOrOffered", uniquePlaced);
        stats.put("placementRate",     placementRate);
        stats.put("offerRate",         offerRate);
        stats.put("pendingApprovals",  recruiterProfileService.countPendingApprovals());

        // BUG-23 FIX: removed hardcoded "12.5 LPA" / "32.0 LPA" fake package stats.
        // salaryRange is a free-text field and cannot be reliably aggregated;
        // showing fake numbers looks wrong in a live demo or under interview scrutiny.

        return ResponseEntity.ok(stats);
    }

    // ── User Management ───────────────────────────────────────────────────

    @GetMapping("/users")
    public ResponseEntity<Page<User>> getAllUsers(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(userRepository.findAll(pageable));
    }

    @PatchMapping("/users/{id}/toggle")
    public ResponseEntity<User> toggleUserStatus(
            @org.springframework.security.core.annotation.AuthenticationPrincipal
            com.campusconnect.security.UserDetailsImpl currentUser,
            @PathVariable Long id) {
        if (currentUser.getId().equals(id)) {
            throw new com.campusconnect.exception.BadRequestException(
                    "You cannot disable your own admin account.");
        }
        User user = userRepository.findById(id)
                .orElseThrow(() -> new com.campusconnect.exception.ResourceNotFoundException("User", "id", id));
        boolean isAdmin = user.getRoles().stream()
                .anyMatch(r -> r.getName() == com.campusconnect.entity.ERole.ROLE_ADMIN);
        if (isAdmin) {
            throw new com.campusconnect.exception.BadRequestException(
                    "Admin accounts cannot be disabled.");
        }
        user.setEnabled(!user.isEnabled());
        return ResponseEntity.ok(userRepository.save(user));
    }

    @DeleteMapping("/users/{id}")
    public ResponseEntity<Void> deleteUser(
            @org.springframework.security.core.annotation.AuthenticationPrincipal
            com.campusconnect.security.UserDetailsImpl currentUser,
            @PathVariable Long id) {
        // BUG-20 FIX: prevent an admin from deleting their own account,
        // which would lock everyone out of the admin panel.
        if (currentUser.getId().equals(id)) {
            throw new com.campusconnect.exception.BadRequestException(
                    "You cannot delete your own admin account.");
        }
        User user = userRepository.findById(id)
                .orElseThrow(() -> new com.campusconnect.exception.ResourceNotFoundException("User", "id", id));
        boolean isAdmin = user.getRoles().stream()
                .anyMatch(r -> r.getName() == com.campusconnect.entity.ERole.ROLE_ADMIN);
        if (isAdmin) {
            throw new com.campusconnect.exception.BadRequestException(
                    "Admin accounts cannot be deleted.");
        }
        userRepository.delete(user);
        return ResponseEntity.noContent().build();
    }

    // ── Recruiter Approvals ───────────────────────────────────────────────

    @GetMapping("/recruiters/pending")
    public ResponseEntity<List<RecruiterProfile>> getPendingRecruiters() {
        return ResponseEntity.ok(recruiterProfileService.getPendingApprovals());
    }

    @PostMapping("/recruiters/{profileId}/approve")
    public ResponseEntity<RecruiterProfile> approveRecruiter(@PathVariable Long profileId) {
        return ResponseEntity.ok(recruiterProfileService.approve(profileId));
    }

    // ── Job Postings Approvals ────────────────────────────────────────────

    @GetMapping("/jobs/pending")
    public ResponseEntity<Page<JobPosting>> getPendingJobs(
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(jobPostingService.getPendingJobs(pageable));
    }

    @PostMapping("/jobs/{jobId}/approve")
    public ResponseEntity<JobPosting> approveJob(@PathVariable Long jobId) {
        return ResponseEntity.ok(jobPostingService.approveJob(jobId));
    }
}
