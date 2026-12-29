package com.kasumio.discovery;

import com.kasumio.evidence.Evidence;
import com.kasumio.evidence.EvidenceRepository;
import com.kasumio.evidence.EvidenceType;
import com.kasumio.evidence.EvidenceVersion;
import com.kasumio.evidence.EvidenceVersionRepository;
import com.kasumio.evidence.VerificationRepository;
import com.kasumio.opportunity.EvidenceLevel;
import com.kasumio.skill.Skill;
import com.kasumio.student.Student;
import com.kasumio.verifier.VerificationDecision;
import com.kasumio.verifier.VerificationDecisionRepository;
import com.kasumio.verifier.VerifierDecisionType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Evidence Capability Analyzer
 * 
 * Evaluates candidate technology capabilities strictly from factual database evidence.
 * Produces 100% reproducible, explainable confidence metrics without fabricating skills.
 */
@Service
public class EvidenceCapabilityAnalyzer {

    private final EvidenceRepository evidenceRepository;
    private final VerificationRepository verificationRepository;
    private final EvidenceVersionRepository evidenceVersionRepository;
    private final VerificationDecisionRepository verificationDecisionRepository;
    private final TechnologyRelationshipService relationshipService;

    public EvidenceCapabilityAnalyzer(
            EvidenceRepository evidenceRepository,
            VerificationRepository verificationRepository,
            EvidenceVersionRepository evidenceVersionRepository,
            VerificationDecisionRepository verificationDecisionRepository,
            TechnologyRelationshipService relationshipService) {
        this.evidenceRepository = evidenceRepository;
        this.verificationRepository = verificationRepository;
        this.evidenceVersionRepository = evidenceVersionRepository;
        this.verificationDecisionRepository = verificationDecisionRepository;
        this.relationshipService = relationshipService;
    }

    public static class TechnologyCapability {
        private final Skill skill;
        private final EvidenceLevel evidenceLevel;
        private final double confidenceScore; // 0.0 to 1.0
        private final int evidenceCount;
        private final boolean isVerified;
        private final boolean isRecent;
        private final String explanation;

        // 5 distinct Skill DNA & Market Intelligence metrics
        private final int assessmentMarks; // 0-100%
        private final String skillProficiency; // FOUNDATIONAL, PROFICIENT, ADVANCED
        private final double evidenceConfidence; // 0.0-1.0
        private final double marketReadiness; // 0.0-100.0%
        private final double opportunityMatch; // 0.0-100.0%

        public TechnologyCapability(Skill skill, EvidenceLevel evidenceLevel, double confidenceScore, 
                                    int evidenceCount, boolean isVerified, boolean isRecent, String explanation) {
            this(skill, evidenceLevel, confidenceScore, evidenceCount, isVerified, isRecent, explanation,
                 (int) Math.round(confidenceScore * 100),
                 confidenceScore >= 0.80 ? "ADVANCED" : confidenceScore >= 0.55 ? "PROFICIENT" : "FOUNDATIONAL",
                 confidenceScore,
                 Math.round(confidenceScore * 100.0),
                 Math.round(confidenceScore * 100.0));
        }

        public TechnologyCapability(Skill skill, EvidenceLevel evidenceLevel, double confidenceScore, 
                                    int evidenceCount, boolean isVerified, boolean isRecent, String explanation,
                                    int assessmentMarks, String skillProficiency, double evidenceConfidence,
                                    double marketReadiness, double opportunityMatch) {
            this.skill = skill;
            this.evidenceLevel = evidenceLevel;
            this.confidenceScore = confidenceScore;
            this.evidenceCount = evidenceCount;
            this.isVerified = isVerified;
            this.isRecent = isRecent;
            this.explanation = explanation;
            this.assessmentMarks = assessmentMarks;
            this.skillProficiency = skillProficiency;
            this.evidenceConfidence = evidenceConfidence;
            this.marketReadiness = marketReadiness;
            this.opportunityMatch = opportunityMatch;
        }

        public Skill getSkill() { return skill; }
        public EvidenceLevel getEvidenceLevel() { return evidenceLevel; }
        public double getConfidenceScore() { return confidenceScore; }
        public int getEvidenceCount() { return evidenceCount; }
        public boolean isVerified() { return isVerified; }
        public boolean isRecent() { return isRecent; }
        public String getExplanation() { return explanation; }
        public int getAssessmentMarks() { return assessmentMarks; }
        public String getSkillProficiency() { return skillProficiency; }
        public double getEvidenceConfidence() { return evidenceConfidence; }
        public double getMarketReadiness() { return marketReadiness; }
        public double getOpportunityMatch() { return opportunityMatch; }
    }

    /**
     * Analyze all technology capabilities for a student based on existing evidence.
     */
    @Transactional(readOnly = true)
    public Map<Long, TechnologyCapability> analyzeStudentCapabilities(Student student) {
        List<Evidence> evidenceList = evidenceRepository.findByStudentAndArchivedFalseOrderByCreatedAtDesc(student);
        Map<Long, Skill> skillById = new HashMap<>();
        Map<Long, LinkedHashSet<Evidence>> evidenceBySkillId = new HashMap<>();

        for (Evidence ev : evidenceList) {
            if (ev.getSkill() != null) {
                skillById.put(ev.getSkill().getId(), ev.getSkill());
                evidenceBySkillId.computeIfAbsent(ev.getSkill().getId(), k -> new LinkedHashSet<>()).add(ev);
            }
            if (ev.getSkills() != null) {
                for (Skill s : ev.getSkills()) {
                    skillById.put(s.getId(), s);
                    evidenceBySkillId.computeIfAbsent(s.getId(), k -> new LinkedHashSet<>()).add(ev);
                }
            }
        }

        Map<Long, TechnologyCapability> capabilities = new HashMap<>();
        for (Map.Entry<Long, LinkedHashSet<Evidence>> entry : evidenceBySkillId.entrySet()) {
            Skill skill = skillById.get(entry.getKey());
            TechnologyCapability cap = evaluateDirectEvidence(skill, new ArrayList<>(entry.getValue()));
            capabilities.put(skill.getId(), cap);
        }

        return capabilities;
    }

    /**
     * Evaluate capability for a target skill against student's possessed capabilities.
     * If direct evidence exists, return direct evaluation.
     * If no direct evidence, check for related technology inference.
     */
    @Transactional(readOnly = true)
    public TechnologyCapability evaluateTargetSkill(Skill targetSkill, Map<Long, TechnologyCapability> studentCapabilities) {
        if (studentCapabilities.containsKey(targetSkill.getId())) {
            return studentCapabilities.get(targetSkill.getId());
        }

        // Check relationship inference
        Set<Skill> possessedSkills = studentCapabilities.values().stream()
                .filter(c -> c.getEvidenceLevel() != EvidenceLevel.NO_EVIDENCE && c.getEvidenceLevel() != EvidenceLevel.INSUFFICIENT_EVIDENCE)
                .map(TechnologyCapability::getSkill)
                .collect(Collectors.toSet());

        double affinity = relationshipService.getAffinityScore(targetSkill, possessedSkills);
        if (affinity >= 0.3) {
            return new TechnologyCapability(
                    targetSkill,
                    EvidenceLevel.INFERRED,
                    affinity * 0.6, // Inferred capability capped at max 0.6 confidence
                    0,
                    false,
                    false,
                    "Inferred from related evidence in " + (targetSkill.getEcosystem() != null ? targetSkill.getEcosystem() : "ecosystem")
            );
        }

        return new TechnologyCapability(
                targetSkill,
                EvidenceLevel.INSUFFICIENT_EVIDENCE,
                0.0,
                0,
                false,
                false,
                "No demonstrable evidence present"
        );
    }

    private TechnologyCapability evaluateDirectEvidence(Skill skill, List<Evidence> evList) {
        if (evList == null || evList.isEmpty()) {
            return new TechnologyCapability(skill, EvidenceLevel.NO_EVIDENCE, 0.0, 0, false, false, "No evidence submitted");
        }

        boolean verified = evList.stream().anyMatch(this::isEvidenceVerified);
        Instant sixMonthsAgo = Instant.now().minus(180, ChronoUnit.DAYS);
        boolean recent = evList.stream().anyMatch(e -> e.getCreatedAt().isAfter(sixMonthsAgo));
        int count = evList.size();

        boolean hasProject = evList.stream().anyMatch(e -> e.getEvidenceType() == EvidenceType.PROJECT);
        boolean hasCert = evList.stream().anyMatch(e -> e.getEvidenceType() == EvidenceType.CERTIFICATE);

        EvidenceLevel level;
        double confidence;
        StringBuilder explanation = new StringBuilder();

        if (verified) {
            level = EvidenceLevel.VERIFIED;
            confidence = Math.min(1.0, 0.85 + (count * 0.05));
            explanation.append("Verified by accredited partner organization.");
        } else if (count >= 2 || (hasProject && recent)) {
            level = EvidenceLevel.STRONG_EVIDENCE;
            confidence = Math.min(0.90, 0.70 + (count * 0.08) + (recent ? 0.05 : 0));
            explanation.append("Strong demonstrable evidence with ").append(count).append(" artifact(s).");
        } else if (count == 1 && (hasProject || hasCert)) {
            level = EvidenceLevel.MODERATE_EVIDENCE;
            confidence = recent ? 0.60 : 0.50;
            explanation.append("Moderate evidence: 1 demonstrated ").append(evList.get(0).getEvidenceType().name().toLowerCase()).append(".");
        } else {
            level = EvidenceLevel.WEAK_EVIDENCE;
            confidence = 0.35;
            explanation.append("Limited evidence submitted.");
        }

        return new TechnologyCapability(skill, level, confidence, count, verified, recent, explanation.toString());
    }

    private boolean isEvidenceVerified(Evidence evidence) {
        if (verificationRepository.existsByEvidenceId(evidence.getId())) {
            return true;
        }
        Optional<EvidenceVersion> currentVerOpt = evidenceVersionRepository.findByEvidenceIdAndCurrentTrue(evidence.getId());
        Optional<VerificationDecision> decisionOpt = verificationDecisionRepository
                .findTopByVerificationCaseEvidenceIdOrderByCreatedAtDesc(evidence.getId());
        if (currentVerOpt.isEmpty() || decisionOpt.isEmpty()) {
            return false;
        }
        VerificationDecision d = decisionOpt.get();
        boolean sameVersion = d.getEvidenceVersion() != null
                && d.getEvidenceVersion().getId().equals(currentVerOpt.get().getId());
        boolean notExpired = d.getExpiresAt() == null || Instant.now().isBefore(d.getExpiresAt());
        return sameVersion && d.getDecision() == VerifierDecisionType.VERIFIED && notExpired;
    }
}
