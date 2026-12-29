import React from 'react';
import { HeroWelcomeBanner } from './HeroWelcomeBanner';
import { SkillConfidenceCard } from './SkillConfidenceCard';
import { SkillDnaRadarCard } from './SkillDnaRadarCard';
import { EvidenceTimelineCard } from './EvidenceTimelineCard';
import { RecommendedOpportunitiesCard } from './RecommendedOpportunitiesCard';
import { MyProgressCard } from './MyProgressCard';
import { QuickActionsCard } from './QuickActionsCard';

export const StudentDashboardView = ({
  user,
  metrics,
  recentEvidence = [],
  skills = [],
  connections = [],
  recommendations = [],
  greeting = 'Good Morning',
  onOpenDirectForm,
}) => {
  const totalEv = metrics?.totalEvidenceCount ?? recentEvidence.length;
  const verifiedEv = metrics?.verifiedEvidenceCount ?? recentEvidence.filter((e) => e.verified).length;
  const assessmentsCount = metrics?.assessmentsCount ?? 0;
  const activeConnectionsCount = connections.filter((c) => c.status === 'ACCEPTED').length;

  // Real, verification-backed confidence score (no arbitrary baseline):
  // - Self-reported submissions: +10% each, capped at 30% (requires verification to go higher)
  // - Verified evidence: +25% each, capped at 50%
  // - Completed assessments: +10% each, capped at 20%
  const unverifiedPts = Math.min(30, totalEv * 10);
  const verifiedPts = Math.min(50, verifiedEv * 25);
  const assessmentPts = Math.min(20, assessmentsCount * 10);
  const computedConfidence = totalEv === 0 && assessmentsCount === 0
    ? 0
    : Math.min(100, unverifiedPts + verifiedPts + assessmentPts);

  const confidenceBreakdown = {
    totalEv,
    verifiedEv,
    assessmentsCount,
    unverifiedPts,
    verifiedPts,
    assessmentPts,
  };

  // Real progress counts
  const projectsCount = recentEvidence.filter((e) => e.evidenceType === 'PROJECT').length;
  const certificatesCount = recentEvidence.filter((e) => e.evidenceType === 'CERTIFICATE').length;
  const progressPercent = totalEv === 0 ? 0 : Math.min(100, Math.round((verifiedEv / Math.max(1, totalEv)) * 100));

  return (
    <div className="space-y-5 animate-in fade-in-50 duration-200">
      {/* ROW 1: Hero Welcome Banner (8 cols) + Skill Confidence Card (4 cols) */}
      <div className="grid grid-cols-1 lg:grid-cols-12 gap-5">
        <div className="lg:col-span-8">
          <HeroWelcomeBanner user={user} greeting={greeting} />
        </div>
        <div className="lg:col-span-4">
          <SkillConfidenceCard confidenceScore={computedConfidence} breakdown={confidenceBreakdown} />
        </div>
      </div>

      {/* ROW 2: Your Skill DNA (4 cols) + Evidence Timeline (4 cols) + Recommended Opportunities (4 cols) */}
      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-12 gap-5">
        <div className="lg:col-span-4">
          <SkillDnaRadarCard evidence={recentEvidence} skills={skills} />
        </div>
        <div className="lg:col-span-4">
          <EvidenceTimelineCard evidence={recentEvidence} onAddEvidence={onOpenDirectForm} />
        </div>
        <div className="lg:col-span-4 md:col-span-2">
          <RecommendedOpportunitiesCard opportunities={recommendations} />
        </div>
      </div>

      {/* ROW 3: My Progress (6 cols) + Quick Actions (6 cols) */}
      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-12 gap-5">
        <div className="lg:col-span-6">
          <MyProgressCard
            projectsCount={projectsCount}
            assessmentsCount={metrics?.assessmentsCount || 0}
            connectionsCount={activeConnectionsCount}
            certificatesCount={certificatesCount}
            learningGoalProgress={progressPercent}
          />
        </div>
        <div className="lg:col-span-6">
          <QuickActionsCard onAddProject={onOpenDirectForm} />
        </div>
      </div>
    </div>
  );
};

export default StudentDashboardView;
