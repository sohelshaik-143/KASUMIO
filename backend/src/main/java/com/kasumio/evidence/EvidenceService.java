package com.kasumio.evidence;

import com.kasumio.common.SecurityUtils;
import com.kasumio.evidence.dto.EvidenceRequest;
import com.kasumio.evidence.dto.EvidenceResponse;
import com.kasumio.evidence.dto.VerificationResponse;
import com.kasumio.skill.Skill;
import com.kasumio.skill.SkillRepository;
import com.kasumio.student.Student;
import com.kasumio.student.StudentRepository;
import com.kasumio.user.Role;
import com.kasumio.user.User;
import com.kasumio.user.UserRepository;
import com.kasumio.verifier.VerificationCaseRepository;
import com.kasumio.verifier.VerificationDecision;
import com.kasumio.verifier.VerificationDecisionRepository;
import com.kasumio.verifier.VerifierDecisionType;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class EvidenceService {

    private static final long MAX_SCREENSHOT_SIZE = 5 * 1024 * 1024;
    private static final Path SCREENSHOT_DIR = Paths.get("uploads", "evidence-screenshots").toAbsolutePath().normalize();

    private final EvidenceRepository evidenceRepository;
    private final VerificationRepository verificationRepository;
    private final SkillRepository skillRepository;
    private final StudentRepository studentRepository;
    private final UserRepository userRepository;
    private final VerificationRequestRepository verificationRequestRepository;
    private final com.kasumio.action.OutcomeIntelligenceService outcomeIntelligenceService;
    private final EvidenceVersionRepository evidenceVersionRepository;
    private final EvidenceAuditService evidenceAuditService;
    private final VerificationCaseRepository verificationCaseRepository;
    private final VerificationDecisionRepository verificationDecisionRepository;

    public EvidenceService(
            EvidenceRepository evidenceRepository,
            VerificationRepository verificationRepository,
            SkillRepository skillRepository,
            StudentRepository studentRepository,
            UserRepository userRepository,
            VerificationRequestRepository verificationRequestRepository,
            com.kasumio.action.OutcomeIntelligenceService outcomeIntelligenceService,
            EvidenceVersionRepository evidenceVersionRepository,
            EvidenceAuditService evidenceAuditService,
            VerificationCaseRepository verificationCaseRepository,
            VerificationDecisionRepository verificationDecisionRepository) {
        this.evidenceRepository = evidenceRepository;
        this.verificationRepository = verificationRepository;
        this.skillRepository = skillRepository;
        this.studentRepository = studentRepository;
        this.userRepository = userRepository;
        this.verificationRequestRepository = verificationRequestRepository;
        this.outcomeIntelligenceService = outcomeIntelligenceService;
        this.evidenceVersionRepository = evidenceVersionRepository;
        this.evidenceAuditService = evidenceAuditService;
        this.verificationCaseRepository = verificationCaseRepository;
        this.verificationDecisionRepository = verificationDecisionRepository;
    }

    @Transactional(readOnly = true)
    public List<EvidenceResponse> getMyEvidence() {
        Student student = SecurityUtils.getCurrentStudent(studentRepository, userRepository);
        List<Evidence> evidenceList = evidenceRepository.findByStudentAndArchivedFalseOrderByCreatedAtDesc(student);

        return evidenceList.stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Transactional
    public EvidenceResponse createEvidence(EvidenceRequest request) {
        Student student = SecurityUtils.getCurrentStudent(studentRepository, userRepository);

        List<Skill> resolvedSkills = resolveSkills(request);
        Skill primarySkill = resolvedSkills.get(0);

        Evidence evidence = new Evidence(
                student,
                primarySkill,
                request.getTitle().trim(),
                request.getDescription() != null ? request.getDescription().trim() : null,
                request.getEvidenceUrl().trim(),
                request.getEvidenceType()
        );
        evidence.setSkills(new LinkedHashSet<>(resolvedSkills));
        if (request.getScreenshotKey() != null && !request.getScreenshotKey().isBlank()) {
            validateScreenshotOwnershipForStudent(request.getScreenshotKey().trim(), student.getId(), null);
            evidence.setScreenshotKey(request.getScreenshotKey().trim());
        }

        evidence = evidenceRepository.save(evidence);
        EvidenceVersion version = recordNewVersion(evidence, request);
        evidenceAuditService.recordEvent(
                student.getUser().getId(), evidence.getId(), student.getUser().getId(), "STUDENT",
                "EVIDENCE_CREATED", null, "SELF_REPORTED",
                "Initial evidence submission v" + version.getVersionNumber(),
                "{\"sha256\":\"" + version.getSha256Hash() + "\"}");
        outcomeIntelligenceService.recordEvidenceCreated(student, evidence);
        return mapToResponse(evidence);
    }

    @Transactional(readOnly = true)
    public EvidenceResponse getEvidenceById(Long id) {
        User currentUser = SecurityUtils.getCurrentUser(userRepository);

        Evidence evidence = evidenceRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Evidence not found"));

        if (currentUser.getRole() == Role.STUDENT) {
            if (!evidence.getStudent().getUser().getId().equals(currentUser.getId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied to evidence belonging to another student");
            }
        } else if (currentUser.getRole() == Role.RECRUITER) {
            if (currentUser.getStatus() != com.kasumio.user.UserStatus.ACTIVE
                    || currentUser.getOrganization() == null
                    || !currentUser.getOrganization().isApproved()
                    || !verificationRequestRepository.existsByEvidenceIdAndOrganizationId(id, currentUser.getOrganization().getId())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Recruiter is not authorized to access this evidence");
            }
        } else if (currentUser.getRole() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied to evidence");
        }

        return mapToResponse(evidence);
    }

    @Transactional
    public EvidenceResponse updateEvidence(Long id, EvidenceRequest request) {
        Student student = SecurityUtils.getCurrentStudent(studentRepository, userRepository);

        Evidence evidence = evidenceRepository.findByIdAndStudent(id, student)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Evidence not found or access denied"));

        List<Skill> resolvedSkills = resolveSkills(request);
        Skill primarySkill = resolvedSkills.get(0);

        evidence.setTitle(request.getTitle().trim());
        evidence.setDescription(request.getDescription() != null ? request.getDescription().trim() : null);
        evidence.setEvidenceUrl(request.getEvidenceUrl().trim());
        evidence.setEvidenceType(request.getEvidenceType());
        evidence.setSkill(primarySkill);
        evidence.setSkills(new LinkedHashSet<>(resolvedSkills));
        if (request.getScreenshotKey() != null) {
            String key = request.getScreenshotKey().trim();
            if (key.isEmpty()) {
                evidence.setScreenshotKey(null);
            } else {
                validateScreenshotOwnershipForStudent(key, student.getId(), evidence.getScreenshotKey());
                evidence.setScreenshotKey(key);
            }
        }

        evidence = evidenceRepository.save(evidence);
        boolean hadVerification = verificationRepository.existsByEvidenceId(id);
        if (hadVerification) {
            verificationRepository.findByEvidenceId(id).ifPresent(verificationRepository::delete);
        }
        EvidenceVersion version = recordNewVersion(evidence, request);
        evidenceAuditService.recordEvent(
                student.getUser().getId(), evidence.getId(), student.getUser().getId(), "STUDENT",
                "EVIDENCE_UPDATED", hadVerification ? "VERIFIED" : "SELF_REPORTED", "SELF_REPORTED",
                "Evidence updated to v" + version.getVersionNumber() + (hadVerification ? " (prior verification invalidated)" : ""),
                "{\"sha256\":\"" + version.getSha256Hash() + "\"}");
        outcomeIntelligenceService.recordEvidenceCreated(student, evidence);
        return mapToResponse(evidence);
    }

    @Transactional
    public void deleteEvidence(Long id) {
        Student student = SecurityUtils.getCurrentStudent(studentRepository, userRepository);

        Evidence evidence = evidenceRepository.findByIdAndStudent(id, student)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Evidence not found or access denied"));

        String skillName = evidence.getSkill().getName();
        boolean hasVerificationCases = !verificationCaseRepository.findByEvidenceIdOrderByCreatedAtDesc(id).isEmpty();
        if (hasVerificationCases) {
            // Soft-archive to preserve verification decisions, disputes, and audit history
            evidence.setArchived(true);
            evidence.setArchivedAt(java.time.Instant.now());
            evidenceRepository.save(evidence);
            evidenceAuditService.recordEvent(
                    student.getUser().getId(), id, student.getUser().getId(), "STUDENT",
                    "EVIDENCE_ARCHIVED", null, "ARCHIVED",
                    "Candidate archived evidence item (verification/dispute history preserved)", null);
            outcomeIntelligenceService.recordEvidenceDeleted(student, skillName, id);
            return;
        }

        evidenceAuditService.recordEvent(
                student.getUser().getId(), id, student.getUser().getId(), "STUDENT",
                "EVIDENCE_DELETED", null, "DELETED",
                "Candidate deleted unreviewed evidence item", null);
        outcomeIntelligenceService.recordEvidenceDeleted(student, skillName, id);

        // Explicitly clean up all dependent verification and version records
        verificationRepository.findByEvidenceId(id).ifPresent(verificationRepository::delete);
        List<VerificationRequest> requests = verificationRequestRepository.findByEvidenceId(id);
        if (!requests.isEmpty()) {
            verificationRequestRepository.deleteAll(requests);
        }
        List<EvidenceVersion> versions = evidenceVersionRepository.findByEvidenceIdOrderByVersionNumberDesc(id);
        if (!versions.isEmpty()) {
            evidenceVersionRepository.deleteAll(versions);
        }

        evidenceRepository.delete(evidence);
    }

    @Transactional(readOnly = true)
    public List<EvidenceResponse> getPendingVerificationEvidence() {
        User currentUser = SecurityUtils.getCurrentUser(userRepository);
        if (currentUser.getRole() == Role.ADMIN) {
            return evidenceRepository.findUnverifiedEvidence()
                    .stream()
                    .map(this::mapToResponse)
                    .collect(Collectors.toList());
        }

        if (currentUser.getRole() == Role.RECRUITER) {
            if (currentUser.getStatus() == com.kasumio.user.UserStatus.PENDING ||
                    currentUser.getOrganization() == null ||
                    !currentUser.getOrganization().isApproved()) {
                return java.util.Collections.emptyList();
            }
            List<Evidence> scopedEvidence = verificationRequestRepository.findPendingEvidenceByOrganization(currentUser.getOrganization());
            return scopedEvidence.stream()
                    .filter(ev -> ev.getStudent() == null || ev.getStudent().getUser() == null || !ev.getStudent().getUser().getId().equals(currentUser.getId()))
                    .map(this::mapToResponse)
                    .collect(Collectors.toList());
        }

        return java.util.Collections.emptyList();
    }

    public EvidenceResponse mapToResponse(Evidence evidence) {
        Optional<Verification> verificationOpt = verificationRepository.findByEvidenceId(evidence.getId());
        boolean legacyVerified = verificationOpt.isPresent();

        Optional<EvidenceVersion> currentVerOpt = evidenceVersionRepository.findByEvidenceIdAndCurrentTrue(evidence.getId());
        Optional<VerificationDecision> latestDecisionOpt = verificationDecisionRepository
                .findTopByVerificationCaseEvidenceIdOrderByCreatedAtDesc(evidence.getId());

        boolean trustEngineVerified = false;
        String verificationStatus = "SELF_REPORTED";
        if (latestDecisionOpt.isPresent()) {
            VerificationDecision d = latestDecisionOpt.get();
            boolean sameVersion = currentVerOpt.isPresent()
                    && d.getEvidenceVersion() != null
                    && d.getEvidenceVersion().getId().equals(currentVerOpt.get().getId());
            boolean notExpired = d.getExpiresAt() == null || Instant.now().isBefore(d.getExpiresAt());
            if (!sameVersion) {
                verificationStatus = "STALE_NEW_VERSION";
            } else if (d.getDecision() == VerifierDecisionType.VERIFIED && notExpired) {
                trustEngineVerified = true;
                verificationStatus = "VERIFIED";
            } else if (d.getDecision() == VerifierDecisionType.VERIFIED) {
                verificationStatus = "EXPIRED_OR_STALE";
            } else {
                verificationStatus = d.getDecision().name();
            }
        } else if (legacyVerified) {
            verificationStatus = "VERIFIED";
        }

        boolean isVerified = legacyVerified || trustEngineVerified;

        VerificationResponse verificationResponse = null;
        if (legacyVerified) {
            Verification v = verificationOpt.get();
            verificationResponse = new VerificationResponse(
                    v.getId(),
                    v.getOrganization().getId(),
                    v.getOrganization().getName(),
                    v.getVerifiedByUser().getId(),
                    v.getVerifiedByUser().getEmail(),
                    v.getVerifiedAt()
            );
        }

        EvidenceResponse resp = new EvidenceResponse(
                evidence.getId(),
                evidence.getStudent().getId(),
                evidence.getStudent().getFullName(),
                evidence.getSkill().getId(),
                evidence.getSkill().getName(),
                evidence.getSkill().getCategory(),
                evidence.getTitle(),
                evidence.getDescription(),
                evidence.getEvidenceUrl(),
                evidence.getEvidenceType(),
                evidence.getCreatedAt(),
                isVerified,
                verificationResponse
        );
        if (evidence.getScreenshotKey() != null && !evidence.getScreenshotKey().isBlank()) {
            resp.setScreenshotUrl("/api/evidence/screenshots/" + evidence.getScreenshotKey());
        }
        List<EvidenceResponse.SkillTag> skillTags = evidence.getSkills() != null && !evidence.getSkills().isEmpty()
                ? evidence.getSkills().stream()
                    .map(s -> new EvidenceResponse.SkillTag(s.getId(), s.getName(), s.getCategory()))
                    .collect(Collectors.toList())
                : List.of(new EvidenceResponse.SkillTag(
                    evidence.getSkill().getId(), evidence.getSkill().getName(), evidence.getSkill().getCategory()));
        resp.setSkills(skillTags);
        resp.setVerificationStatus(verificationStatus);
        return resp;
    }

    private EvidenceVersion recordNewVersion(Evidence evidence, EvidenceRequest request) {
        int nextVersion = 1;
        Optional<EvidenceVersion> currentOpt = evidenceVersionRepository.findByEvidenceIdAndCurrentTrue(evidence.getId());
        if (currentOpt.isPresent()) {
            EvidenceVersion prev = currentOpt.get();
            prev.setCurrent(false);
            evidenceVersionRepository.save(prev);
            nextVersion = prev.getVersionNumber() + 1;
        }
        EvidenceSourceType sourceType = request.getSourceType() != null ? request.getSourceType() : inferSourceType(evidence);
        String canonical = String.join("|",
                String.valueOf(evidence.getId()),
                String.valueOf(nextVersion),
                evidence.getTitle(),
                evidence.getDescription() != null ? evidence.getDescription() : "",
                evidence.getEvidenceUrl(),
                evidence.getEvidenceType().name(),
                sourceType.name(),
                request.getCommitSha() != null ? request.getCommitSha() : "",
                request.getContributionDeclaration() != null ? request.getContributionDeclaration() : "",
                evidence.getScreenshotKey() != null ? evidence.getScreenshotKey() : "");
        String sha256 = EvidenceAuditService.sha256Hex(canonical);
        EvidenceVersion version = new EvidenceVersion(
                evidence, nextVersion, evidence.getTitle(), evidence.getDescription(),
                evidence.getEvidenceUrl(), evidence.getEvidenceType(), sourceType,
                request.getCommitSha(), sha256, request.getContributionDeclaration());
        version.setScreenshotKey(evidence.getScreenshotKey());
        return evidenceVersionRepository.save(version);
    }

    public Map<String, String> uploadScreenshot(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Please select a screenshot image to upload.");
        }
        if (file.getSize() > MAX_SCREENSHOT_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Screenshot size exceeds the 5MB limit.");
        }
        Student student = SecurityUtils.getCurrentStudent(studentRepository, userRepository);
        String ext = validateAndExtractImageExtension(file);
        String key = "s" + student.getId() + "_" + UUID.randomUUID() + "." + ext;
        try {
            Files.createDirectories(SCREENSHOT_DIR);
            Path targetPath = SCREENSHOT_DIR.resolve(key).normalize();
            if (!targetPath.startsWith(SCREENSHOT_DIR)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid screenshot path.");
            }
            if ("jpg".equals(ext) || "png".equals(ext)) {
                java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(file.getInputStream());
                if (img == null || img.getWidth() <= 0 || img.getHeight() <= 0
                        || img.getWidth() > 4096 || img.getHeight() > 4096) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or oversized screenshot dimensions.");
                }
                int imageType = "png".equals(ext)
                        ? java.awt.image.BufferedImage.TYPE_INT_ARGB
                        : java.awt.image.BufferedImage.TYPE_INT_RGB;
                java.awt.image.BufferedImage sanitized = new java.awt.image.BufferedImage(
                        img.getWidth(), img.getHeight(), imageType);
                java.awt.Graphics2D g = sanitized.createGraphics();
                g.drawImage(img, 0, 0, null);
                g.dispose();
                javax.imageio.ImageIO.write(sanitized, ext, targetPath.toFile());
            } else {
                Files.copy(file.getInputStream(), targetPath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (ResponseStatusException rse) {
            throw rse;
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to store screenshot.");
        }
        return Map.of(
                "screenshotKey", key,
                "screenshotUrl", "/api/evidence/screenshots/" + key
        );
    }

    @Transactional(readOnly = true)
    public ScreenshotResource loadAuthorizedScreenshot(String key) {
        if (key == null || !key.matches("^[a-zA-Z0-9._-]+$")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid screenshot key.");
        }
        User currentUser = SecurityUtils.getCurrentUser(userRepository);
        Optional<Evidence> evidenceOpt = evidenceRepository.findByScreenshotKey(key);
        if (evidenceOpt.isPresent()) {
            Evidence evidence = evidenceOpt.get();
            if (currentUser.getRole() == Role.STUDENT) {
                if (!evidence.getStudent().getUser().getId().equals(currentUser.getId())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied to another student's screenshot.");
                }
            } else if (currentUser.getRole() == Role.VERIFIER) {
                if (!verificationCaseRepository.existsByEvidenceIdAndAssignedVerifierId(evidence.getId(), currentUser.getId())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Verifier is not assigned to this evidence.");
                }
            } else if (currentUser.getRole() == Role.RECRUITER) {
                if (currentUser.getStatus() != com.kasumio.user.UserStatus.ACTIVE
                        || currentUser.getOrganization() == null
                        || !currentUser.getOrganization().isApproved()
                        || !verificationRequestRepository.existsByEvidenceIdAndOrganizationId(evidence.getId(), currentUser.getOrganization().getId())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Recruiter is not authorized to view this screenshot.");
                }
            } else if (currentUser.getRole() != Role.ADMIN) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied.");
            }
        } else if (currentUser.getRole() != Role.ADMIN) {
            if (currentUser.getRole() != Role.STUDENT) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Screenshot not found.");
            }
            Student student = SecurityUtils.getCurrentStudent(studentRepository, userRepository);
            if (!key.startsWith("s" + student.getId() + "_")) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied to screenshot.");
            }
        }

        Path filePath = SCREENSHOT_DIR.resolve(key).normalize();
        if (!filePath.startsWith(SCREENSHOT_DIR) || !Files.exists(filePath)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Screenshot not found.");
        }
        try {
            byte[] bytes = Files.readAllBytes(filePath);
            MediaType mediaType = key.endsWith(".png") ? MediaType.IMAGE_PNG
                    : key.endsWith(".webp") ? MediaType.parseMediaType("image/webp")
                    : MediaType.IMAGE_JPEG;
            return new ScreenshotResource(bytes, mediaType);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to read screenshot.");
        }
    }

    public record ScreenshotResource(byte[] bytes, MediaType mediaType) {}

    private List<Skill> resolveSkills(EvidenceRequest request) {
        LinkedHashSet<Long> orderedIds = new LinkedHashSet<>();
        if (request.getSkillId() != null) {
            orderedIds.add(request.getSkillId());
        }
        if (request.getSkillIds() != null) {
            for (Long sid : request.getSkillIds()) {
                if (sid != null) {
                    orderedIds.add(sid);
                }
            }
        }
        if (orderedIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At least one skill ID is required");
        }
        List<Skill> found = skillRepository.findAllById(orderedIds);
        Map<Long, Skill> byId = found.stream().collect(Collectors.toMap(Skill::getId, s -> s));
        List<Skill> orderedSkills = new ArrayList<>();
        for (Long sid : orderedIds) {
            Skill s = byId.get(sid);
            if (s == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selected skill does not exist: " + sid);
            }
            orderedSkills.add(s);
        }
        return orderedSkills;
    }

    private void validateScreenshotOwnershipForStudent(String key, Long studentId, String existingKey) {
        if (!key.matches("^[a-zA-Z0-9._-]+$")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid screenshot key.");
        }
        if (key.equals(existingKey)) {
            return;
        }
        if (!key.startsWith("s" + studentId + "_")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Screenshot key does not belong to current student.");
        }
        Path candidate = SCREENSHOT_DIR.resolve(key).normalize();
        if (!candidate.startsWith(SCREENSHOT_DIR) || !Files.exists(candidate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Uploaded screenshot not found.");
        }
    }

    private String validateAndExtractImageExtension(MultipartFile file) {
        byte[] header = new byte[12];
        try (InputStream is = file.getInputStream()) {
            int read = is.read(header);
            if (read < 12) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid image file format.");
            }
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not verify image signature.");
        }
        if ((header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xD8 && (header[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if ((header[0] & 0xFF) == 0x89 && (header[1] & 0xFF) == 0x50 && (header[2] & 0xFF) == 0x4E && (header[3] & 0xFF) == 0x47) {
            return "png";
        }
        if (header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P') {
            return "webp";
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported image type. Allowed: JPG, PNG, WebP.");
    }

    private EvidenceSourceType inferSourceType(Evidence evidence) {
        if (evidence.getEvidenceUrl() != null && evidence.getEvidenceUrl().toLowerCase().contains("github.com")) {
            return EvidenceSourceType.GITHUB_REPO;
        }
        return evidence.getEvidenceType() == EvidenceType.CERTIFICATE
                ? EvidenceSourceType.CERTIFICATE_URL
                : EvidenceSourceType.OTHER;
    }
}
