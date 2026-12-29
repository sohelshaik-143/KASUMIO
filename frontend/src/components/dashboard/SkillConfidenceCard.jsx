import React from 'react';
import { Info } from 'lucide-react';

export const SkillConfidenceCard = ({ confidenceScore = 0, breakdown = null }) => {
  const isZero = !confidenceScore || confidenceScore === 0;
  const totalEv = breakdown?.totalEv ?? 0;
  const verifiedEv = breakdown?.verifiedEv ?? 0;
  const assessmentsCount = breakdown?.assessmentsCount ?? 0;
  const unverifiedPts = breakdown?.unverifiedPts ?? 0;
  const verifiedPts = breakdown?.verifiedPts ?? 0;
  const assessmentPts = breakdown?.assessmentPts ?? 0;

  const radius = 38;
  const circumference = 2 * Math.PI * radius;
  const strokeDashoffset = isZero ? circumference : circumference - (confidenceScore / 100) * circumference;

  const statusLabel = isZero
    ? 'No Evidence Yet'
    : verifiedEv === 0 && assessmentsCount === 0
    ? 'Self-Reported Only'
    : confidenceScore >= 75
    ? 'Verified Profile'
    : 'Partially Verified';

  const statusColor = isZero
    ? 'text-slate-700'
    : verifiedEv === 0 && assessmentsCount === 0
    ? 'text-amber-600'
    : 'text-emerald-600';

  const ringColor = isZero
    ? '#CBD5E1'
    : verifiedEv === 0 && assessmentsCount === 0
    ? '#F59E0B'
    : '#10B981';

  const humanReason = isZero
    ? 'Submit a project or certificate to start building measurable skill confidence.'
    : verifiedEv === 0
    ? `Based on ${totalEv} self-reported item${totalEv === 1 ? '' : 's'} (+${unverifiedPts}%). Unverified submissions are capped at 30% until reviewed by a recruiter.`
    : `${verifiedEv} of ${totalEv} item${totalEv === 1 ? '' : 's'} verified (+${verifiedPts}%), ${totalEv} submitted (+${unverifiedPts}%)${assessmentsCount > 0 ? `, and ${assessmentsCount} assessment${assessmentsCount === 1 ? '' : 's'} (+${assessmentPts}%)` : ''}.`;

  return (
    <div className="bg-white rounded-2xl border border-slate-200/90 p-5 shadow-xs flex flex-col justify-between min-h-[170px]">
      {/* Header */}
      <div className="flex items-center justify-between">
        <h3 className="text-xs font-bold text-slate-800 tracking-tight flex items-center gap-1.5">
          <span>Your Skill Confidence</span>
          <Info className="w-3.5 h-3.5 text-slate-400" title="Calculated strictly from submitted evidence (max 30%), recruiter verifications (max 50%), and assessments (max 20%)." />
        </h3>
        <span className="text-[11px] font-semibold text-slate-500">
          Verified: {verifiedEv}/{totalEv}
        </span>
      </div>

      {/* Main Content: Circular Ring + Human-Readable Explanation */}
      <div className="flex items-center gap-4 my-auto pt-2">
        <div className="relative w-20 h-20 shrink-0 flex items-center justify-center">
          <svg className="w-full h-full -rotate-90" viewBox="0 0 90 90">
            <circle cx="45" cy="45" r={radius} stroke="#E2E8F0" strokeWidth="7" fill="transparent" />
            <circle
              cx="45"
              cy="45"
              r={radius}
              stroke={ringColor}
              strokeWidth="7"
              strokeDasharray={circumference}
              strokeDashoffset={strokeDashoffset}
              strokeLinecap="round"
              fill="transparent"
              className="transition-all duration-700 ease-out"
            />
          </svg>
          <div className="absolute inset-0 flex items-center justify-center flex-col">
            <span className="text-lg font-black text-slate-900 tracking-tight font-sans">
              {confidenceScore}%
            </span>
          </div>
        </div>

        <div className="flex-1 space-y-1">
          <h4 className={`text-sm font-bold leading-tight ${statusColor}`}>
            {statusLabel}
          </h4>
          <p className="text-[11px] text-slate-600 leading-snug">
            {humanReason}
          </p>
        </div>
      </div>
    </div>
  );
};

export default SkillConfidenceCard;
