import React, { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { verifierApi } from '../../api/verifierApi';
import { LoadingSpinner } from '../../components/common/LoadingSpinner';
import { Alert } from '../../components/common/Alert';
import { EmptyState } from '../../components/common/EmptyState';
import { AuthenticatedScreenshot } from '../../components/evidence/AuthenticatedScreenshot';
import { ShieldCheck, ArrowRight, FileCheck2, Clock } from 'lucide-react';

const STATUS_BADGE = {
  DECIDED: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  IN_REVIEW: 'bg-blue-50 text-blue-700 border-blue-200',
  NEEDS_MORE_EVIDENCE: 'bg-amber-50 text-amber-800 border-amber-200',
  ESCALATED: 'bg-rose-50 text-rose-700 border-rose-200',
  OPEN: 'bg-amber-50 text-amber-800 border-amber-200',
};

const formatDateTime = (iso) => {
  if (!iso) return '—';
  return new Date(iso).toLocaleString('en-US', {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  });
};

export const VerifierQueuePage = () => {
  const navigate = useNavigate();
  const [profile, setProfile] = useState(null);
  const [cases, setCases] = useState([]);
  const [loading, setLoading] = useState(true);
  const [claimingId, setClaimingId] = useState(null);
  const [alert, setAlert] = useState({ type: null, message: null });

  const loadData = async () => {
    try {
      setLoading(true);
      const [profData, caseData] = await Promise.all([
        verifierApi.getProfile(),
        verifierApi.listCases().catch(() => []),
      ]);
      setProfile(profData);
      setCases(Array.isArray(caseData) ? caseData : []);
    } catch (err) {
      setAlert({ type: 'error', message: err.response?.data?.message || 'Failed to load verification queue.' });
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
  }, []);

  const handleClaim = async (caseId) => {
    try {
      setClaimingId(caseId);
      await verifierApi.claimCase(caseId);
      navigate(`/verifier/cases/${caseId}`);
    } catch (err) {
      setAlert({ type: 'error', message: err.response?.data?.message || 'Could not claim case.' });
    } finally {
      setClaimingId(null);
    }
  };

  if (loading) return <LoadingSpinner text="Loading verification queue..." />;

  const assignedCases = cases.filter((c) => c.status !== 'OPEN');
  const openCases = cases.filter((c) => c.status === 'OPEN');

  const renderCaseCard = (c, isAssigned) => {
    const skillList = Array.isArray(c.skills) && c.skills.length > 0 ? c.skills.join(', ') : c.skillName;
    const badgeClass = STATUS_BADGE[c.status] || 'bg-slate-50 text-slate-700 border-slate-200';

    return (
      <div key={c.id} className="kasumo-card p-5 flex flex-col justify-between gap-3">
        <div className="space-y-2.5">
          <div className="flex items-center justify-between gap-2">
            <span className="text-xs font-mono font-semibold px-2 py-0.5 rounded bg-paper-subtle border border-paper-border">
              {c.domainTag} • {c.reviewTier}
            </span>
            <span className={`text-xs font-bold px-2 py-0.5 rounded border ${badgeClass}`}>
              {c.status}
            </span>
          </div>

          {c.screenshotUrl && (
            <AuthenticatedScreenshot
              screenshotUrl={c.screenshotUrl}
              alt={`Screenshot for ${c.evidenceTitle}`}
              className="w-full h-32 object-cover object-top"
              badgeText="Project Proof"
            />
          )}

          <div>
            <h3 className="font-bold text-ink">{c.evidenceTitle}</h3>
            <p className="text-xs text-ink-muted mt-1">
              Skills: <span className="text-ink font-medium">{skillList}</span> • Candidate:{' '}
              <span className="text-ink font-medium">{c.candidateDisplay}</span> • v{c.versionNumber}
            </p>
            <p className="text-[11px] text-ink-muted mt-1 font-mono">
              Submitted: {formatDateTime(c.createdAt)} • Updated: {formatDateTime(c.updatedAt)}
            </p>
            {!isAssigned && c.triggerReason && (
              <p className="text-xs text-ink-muted mt-1">Trigger: {c.triggerReason}</p>
            )}
            {isAssigned && c.latestDecision && (
              <p className="text-xs text-emerald-800 bg-emerald-50 border border-emerald-200 rounded-md px-2.5 py-1.5 mt-2">
                <strong>{c.latestDecision.decision}:</strong> {c.latestDecision.rationale}
              </p>
            )}
          </div>
        </div>

        {isAssigned ? (
          <button
            type="button"
            onClick={() => navigate(`/verifier/cases/${c.id}`)}
            className="inline-flex items-center justify-center gap-1.5 px-3 py-2 rounded-lg text-xs font-semibold bg-slate-900 text-white hover:bg-slate-800 transition"
          >
            Inspect Case <ArrowRight className="w-3.5 h-3.5" />
          </button>
        ) : (
          <button
            type="button"
            disabled={claimingId === c.id}
            onClick={() => handleClaim(c.id)}
            className="inline-flex items-center justify-center gap-1.5 px-3 py-2 rounded-lg text-xs font-semibold border border-paper-border hover:bg-paper-subtle transition disabled:opacity-50"
          >
            {claimingId === c.id ? 'Claiming...' : 'Claim & Inspect Case'}
          </button>
        )}
      </div>
    );
  };

  return (
    <div className="space-y-6">
      <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-ink font-serif flex items-center gap-2">
            <ShieldCheck className="w-6 h-6 text-verified" />
            Independent Verifier Workbench
          </h1>
          <p className="text-sm text-ink-muted mt-1">
            Domain-scoped, conflict-of-interest-free evidence review.
            {profile?.domainSpecializations && (
              <span className="ml-2 font-mono text-xs px-2 py-0.5 rounded bg-paper-subtle border border-paper-border">
                Domains: {profile.domainSpecializations}
              </span>
            )}
          </p>
        </div>
      </div>

      {alert.message && (
        <Alert type={alert.type} message={alert.message} onClose={() => setAlert({ type: null, message: null })} />
      )}

      <div className="space-y-3">
        <h2 className="text-sm font-bold uppercase tracking-wider text-ink-muted">
          My Assigned & Reviewed Cases ({assignedCases.length})
        </h2>
        {assignedCases.length === 0 ? (
          <EmptyState icon={FileCheck2} title="No assigned cases" description="Claim an eligible case from your domain queue below." />
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            {assignedCases.map((c) => renderCaseCard(c, true))}
          </div>
        )}
      </div>

      <div className="space-y-3">
        <h2 className="text-sm font-bold uppercase tracking-wider text-ink-muted">
          Eligible Domain Queue ({openCases.length})
        </h2>
        {openCases.length === 0 ? (
          <EmptyState icon={Clock} title="Queue is clear" description="No open cases match your authorized domains right now." />
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            {openCases.map((c) => renderCaseCard(c, false))}
          </div>
        )}
      </div>
    </div>
  );
};

export default VerifierQueuePage;
