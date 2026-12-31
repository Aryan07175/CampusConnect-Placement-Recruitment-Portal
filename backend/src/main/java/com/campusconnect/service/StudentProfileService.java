package com.campusconnect.service;

import com.campusconnect.dto.StudentProfileRequest;
import com.campusconnect.entity.StudentProfile;
import com.campusconnect.entity.User;
import com.campusconnect.exception.ResourceNotFoundException;
import com.campusconnect.exception.BadRequestException;
import com.campusconnect.repository.StudentProfileRepository;
import com.campusconnect.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.*;

@Service
@RequiredArgsConstructor
public class StudentProfileService {

    @org.springframework.beans.factory.annotation.Value("${app.upload.dir:uploads/resumes}")
    private String uploadDir;

    private final StudentProfileRepository profileRepository;
    private final UserRepository userRepository;

    @Transactional
    public StudentProfile upsertProfile(Long userId, StudentProfileRequest req) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", userId));

        StudentProfile profile = profileRepository.findByUserId(userId)
                .orElseGet(() -> StudentProfile.builder().user(user).build());

        if (req.getCollege() != null)        profile.setCollege(req.getCollege());
        if (req.getDegree() != null)         profile.setDegree(req.getDegree());
        if (req.getBranch() != null)         profile.setBranch(req.getBranch());
        if (req.getGraduationYear() != null) profile.setGraduationYear(req.getGraduationYear());
        if (req.getCgpa() != null)           profile.setCgpa(req.getCgpa());
        if (req.getSkills() != null)         profile.setSkills(req.getSkills());
        if (req.getBio() != null)            profile.setBio(req.getBio());
        if (req.getLinkedinUrl() != null)    profile.setLinkedinUrl(req.getLinkedinUrl());
        if (req.getGithubUrl() != null)      profile.setGithubUrl(req.getGithubUrl());
        if (req.getPortfolioUrl() != null)   profile.setPortfolioUrl(req.getPortfolioUrl());

        profile.setProfileComplete(isComplete(profile));
        return profileRepository.save(profile);
    }

    @Transactional(readOnly = true)
    public StudentProfile getProfile(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", userId));
        // BUG-J FIX: return an empty (unsaved) profile shell instead of 404 so the
        // student dashboard and profile page degrade gracefully on first login.
        return profileRepository.findByUserId(userId)
                .orElseGet(() -> StudentProfile.builder().user(user).build());
    }

    @Transactional
    public StudentProfile uploadResume(Long userId, MultipartFile file) throws IOException {
        // BUG-F FIX: previously threw 404 if no profile existed, forcing students to
        // fill out and save their profile first before uploading a resume.
        // Auto-create an empty profile shell (same pattern as upsertProfile).
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", "id", userId));
        StudentProfile profile = profileRepository.findByUserId(userId)
                .orElseGet(() -> StudentProfile.builder().user(user).build());

        if (file.isEmpty()) {
            throw new BadRequestException("File is empty");
        }

        if (file.getSize() > 5 * 1024 * 1024) {
            throw new BadRequestException("File size exceeds 5MB limit");
        }

        String rawOriginal = file.getOriginalFilename();
        String contentType = file.getContentType();
        boolean validContentType = contentType != null
                && (contentType.equalsIgnoreCase("application/pdf")
                || contentType.toLowerCase().startsWith("application/pdf;"));
        boolean validExtension = rawOriginal != null
                && rawOriginal.toLowerCase().endsWith(".pdf");
        if (!validContentType || !validExtension) {
            throw new BadRequestException("Only PDF files are allowed");
        }

        // Verify PDF magic header (%PDF) to reject renamed non-PDF files.
        byte[] header = new byte[4];
        try (java.io.InputStream is = file.getInputStream()) {
            int read = is.read(header);
            if (read < 4 || header[0] != '%' || header[1] != 'P' || header[2] != 'D' || header[3] != 'F') {
                throw new BadRequestException("Uploaded file is not a valid PDF document");
            }
        }

        Path uploadPath = Paths.get(uploadDir).toAbsolutePath().normalize();
        if (!Files.exists(uploadPath)) Files.createDirectories(uploadPath);

        String safeName = "resume.pdf";
        if (rawOriginal != null && !rawOriginal.isBlank()) {
            safeName = Paths.get(rawOriginal).getFileName().toString().replaceAll("[^a-zA-Z0-9._-]", "_");
            if (safeName.isBlank()) safeName = "resume.pdf";
        }

        String filename = userId + "_" + System.currentTimeMillis() + "_" + safeName;
        Path filePath = uploadPath.resolve(filename).normalize();
        if (!filePath.startsWith(uploadPath)) {
            throw new BadRequestException("Invalid file path");
        }
        Files.copy(file.getInputStream(), filePath, StandardCopyOption.REPLACE_EXISTING);

        profile.setResumePath(filePath.toString());
        profile.setResumeOriginalName(safeName);
        profile.setProfileComplete(isComplete(profile));
        return profileRepository.save(profile);
    }

    private boolean isComplete(StudentProfile p) {
        return p.getCollege() != null && !p.getCollege().isBlank()
                && p.getDegree() != null && !p.getDegree().isBlank()
                && p.getBranch() != null && !p.getBranch().isBlank()
                && p.getSkills() != null && !p.getSkills().isBlank();
    }
}
