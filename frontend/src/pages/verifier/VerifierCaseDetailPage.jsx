import React, { useEffect, useState } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import { verifierApi } from '../../api/verifierApi';
import { LoadingSpinner } from '../../components/common/LoadingSpinner';
import { Alert } from '../../components/common/Alert';
import { AuthenticatedScreenshot } from '../../components/evidence/AuthenticatedScreenshot';
import { ArrowLeft, ExternalLink, ShieldCheck, Hash, GitCommit, AlertTriangle, CheckCircle2 } from 'lucide-react';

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

export const VerifierCaseDetailPage = () => {
  const { caseId } = useParams();
  const navigate = useNavigate();
  const [caseData, setCaseData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [alert, setAlert] = useState({ type: null, message: null });

  const [decision, setDecision] = useState('VERIFIED');
  const [scope, setScope] = useState('');
  const [limitations, setLimitations] = useState('');
  const [rationale, setRationale] = useState('');
  const [coiAttested, setCoiAttested] = useState(false);

  useEffect(() => {
    const load = async () => {
      try {
        setLoading(true);
        const data = await verifierApi.getCase(caseId);
        setCaseData(data);
      } catch (err) {
        setAlert({ type: 'error', message: err.response?.data?.message || 'Failed to load case.' });
      } finally {
        setLoading(false);
      }
    };
    load();
  }, [caseId]);

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (rationale.trim().length < 15) {
      setAlert({ type: 'error', message: 'Please write a clear evidence-backed rationale (at least 15 characters) explaining why this is verified or not.' });
      return;
    }
    try {
      setSubmitting(true);
      const updated = await verifierApi.submitDecision(caseId, {
        decision,
        scope: scope.trim(),
        limitations: limitations.trim(),
        rationale: rationale.trim(),
        coiAttested,
      });
      setCaseData(updated);
      setAlert({ type: 'success', message: `Decision ${decision} saved to database and append-only audit trail.` });
    } catch (err) {
      const valErrors = err.response?.data?.validationErrors;
      const msg = valErrors ? Object.values(valErrors).join(', ') : err.response?.data?.message || 'Could not submit decision.';
      setAlert({ type: 'error', message: msg });
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) return <LoadingSpinner text="Loading case details..." />;
  if (!caseData) return <Alert type="error" message={alert.message || 'Case not found.'} />;

  const skillList = Array.isArray(caseData.skills) && caseData.skills.length > 0
    ? caseData.skills.join(', ')
    : caseData.skillName;

  return (
    <div className="space-y-6 max-w-4xl">
      <button
        type="button"
        onClick={() => navigate('/verifier')}
        className="inline-flex items-center gap-1.5 text-xs font-semibold text-ink-muted hover:text-ink"
      >
        <ArrowLeft className="w-4 h-4" /> Back to Queue
      </button>

      {alert.message && (
        <Alert type={alert.type} message={alert.message} onClose={() => setAlert({ type: null, message: null })} />
      )}

      {/* Raw Evidence & Integrity Facts */}
      <div className="kasumo-card p-6 space-y-4">
        <div className="flex items-start justify-between gap-4">
          <div>
            <span className="text-xs font-mono px-2 py-0.5 rounded bg-paper-subtle border border-paper-border">
              Case #{caseData.id} • {caseData.domainTag} • {caseData.reviewTier}
            </span>
            <h1 className="text-xl font-bold text-ink font-serif mt-2">{caseData.evidenceTitle}</h1>
            <p className="text-xs text-ink-muted mt-1">
              Candidate: <span className="font-semibold text-ink">{caseData.candidateDisplay}</span> • Skills:{' '}
              <span className="font-semibold text-ink">{skillList}</span> • Status:{' '}
              <span className="font-semibold text-ink">{caseData.status}</span>
            </p>
            <p className="text-[11px] text-ink-muted mt-1 font-mono">
              Submitted: {formatDateTime(caseData.createdAt)} • Last Updated: {formatDateTime(caseData.updatedAt)}
            </p>
          </div>
          <a
            href={caseData.evidenceUrl}
            target="_blank"
            rel="noopener noreferrer"
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg text-xs font-semibold border border-paper-border hover:bg-paper-subtle shrink-0"
          >
            Inspect Source <ExternalLink className="w-3.5 h-3.5" />
          </a>
        </div>

        {caseData.screenshotUrl && (
          <AuthenticatedScreenshot
            screenshotUrl={caseData.screenshotUrl}
            alt={`Screenshot proof for ${caseData.evidenceTitle}`}
            className="w-full max-h-80 object-contain bg-slate-950/5"
            badgeText="Submitted Project Screenshot"
          />
        )}

        {caseData.evidenceDescription && (
          <div className="p-3 rounded-lg bg-paper-subtle border border-paper-border text-sm text-ink">
            {caseData.evidenceDescription}
          </div>
        )}

        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3 text-xs">
          <div className="p-3 rounded-lg border border-paper-border bg-white space-y-1">
            <span className="font-bold text-ink-muted uppercase flex items-center gap-1">
              <Hash className="w-3.5 h-3.5" /> Integrity Snapshot (v{caseData.versionNumber})
            </span>
            <p className="font-mono break-all text-ink">{caseData.sha256Hash}</p>
          </div>
          <div className="p-3 rounded-lg border border-paper-border bg-white space-y-1">
            <span className="font-bold text-ink-muted uppercase flex items-center gap-1">
              <GitCommit className="w-3.5 h-3.5" /> Provenance & Commit
            </span>
            <p className="text-ink">Source: {caseData.sourceType} {caseData.commitSha ? `• ${caseData.commitSha}` : ''}</p>
            {caseData.contributionDeclaration && (
              <p className="text-ink-muted">Declaration: {caseData.contributionDeclaration}</p>
            )}
          </div>
        </div>
      </div>

      {/* Recorded Decision Summary (for already-decided cases) */}
      {caseData.latestDecision && (
        <div className="kasumo-card p-6 space-y-3 border-emerald-200 bg-emerald-50/40">
          <div className="flex items-center justify-between gap-2">
            <h2 className="text-base font-bold text-emerald-950 flex items-center gap-2">
              <CheckCircle2 className="w-5 h-5 text-emerald-700" />
              Recorded Decision: {caseData.latestDecision.decision}
            </h2>
            <span className="text-xs font-mono text-emerald-800">
              {caseData.latestDecision.verificationLevel} • {formatDateTime(caseData.latestDecision.decidedAt)}
            </span>
          </div>
          <div className="space-y-2 text-xs text-emerald-950">
            <p><strong>Evaluated Scope:</strong> {caseData.latestDecision.scope}</p>
            <p><strong>Explicit Limitations:</strong> {caseData.latestDecision.limitations}</p>
            <p><strong>Reason (Why Verified / Not Established):</strong> {caseData.latestDecision.rationale}</p>
          </div>
        </div>
      )}

      {/* Scoped Decision Form */}
      {caseData.status === 'IN_REVIEW' && (
        <form onSubmit={handleSubmit} className="kasumo-card p-6 space-y-4">
          <h2 className="text-base font-bold text-ink flex items-center gap-2">
            <ShieldCheck className="w-5 h-5 text-verified" /> Record Scoped Verification Decision
          </h2>

          <div className="p-3 rounded-lg bg-amber-50 border border-amber-200 text-xs text-amber-900 flex items-start gap-2">
            <AlertTriangle className="w-4 h-4 shrink-0 mt-0.5" />
            <span>
              <strong>NOT_ESTABLISHED</strong> means available evidence did not establish the claim within scope — it is never proof of fraud.
            </span>
          </div>

          <div>
            <label className="block text-xs font-bold uppercase text-ink-muted mb-1">Decision</label>
            <select
              value={decision}
              onChange={(e) => setDecision(e.target.value)}
              className="w-full rounded-lg border border-paper-border px-3 py-2 text-sm bg-white"
            >
              <option value="VERIFIED">VERIFIED — Claim established within reviewed scope</option>
              <option value="NOT_ESTABLISHED">NOT_ESTABLISHED — Evidence did not establish claim</option>
              <option value="NEEDS_MORE_EVIDENCE">NEEDS_MORE_EVIDENCE — Request additional evidence</option>
              <option value="ESCALATED">ESCALATED — Escalate to specialist / second review</option>
            </select>
          </div>

          <div>
            <label className="block text-xs font-bold uppercase text-ink-muted mb-1">Evaluated Scope (Required)</label>
            <textarea
              required
              minLength={5}
              rows={2}
              value={scope}
              onChange={(e) => setScope(e.target.value)}
              placeholder={`e.g. Evaluated ${skillList} repository structure, build config, and screenshot proof (v${caseData.versionNumber})`}
              className="w-full rounded-lg border border-paper-border px-3 py-2 text-sm"
            />
          </div>

          <div>
            <label className="block text-xs font-bold uppercase text-ink-muted mb-1">Explicit Limitations (Required)</label>
            <textarea
              required
              minLength={5}
              rows={2}
              value={limitations}
              onChange={(e) => setLimitations(e.target.value)}
              placeholder="e.g. Static code and screenshot review only; live production load was not executed."
              className="w-full rounded-lg border border-paper-border px-3 py-2 text-sm"
            />
          </div>

          <div>
            <label className="block text-xs font-bold uppercase text-ink-muted mb-1">
              Evidence-Backed Reason — Why Verified or Not (Required, min 15 chars)
            </label>
            <textarea
              required
              minLength={15}
              rows={3}
              value={rationale}
              onChange={(e) => setRationale(e.target.value)}
              placeholder="Explain specifically why this project is VERIFIED or NOT_ESTABLISHED (cite files, commits, tests, or missing proof)..."
              className="w-full rounded-lg border border-paper-border px-3 py-2 text-sm"
            />
          </div>

          <label className="flex items-start gap-2 text-xs text-ink cursor-pointer">
            <input
              type="checkbox"
              required
              checked={coiAttested}
              onChange={(e) => setCoiAttested(e.target.checked)}
              className="mt-0.5"
            />
            <span>
              I attest that I have no personal, financial, or organizational conflict of interest with this candidate or target opportunity.
            </span>
          </label>

          <button
            type="submit"
            disabled={submitting}
            className="px-4 py-2.5 rounded-lg text-xs font-semibold bg-slate-900 text-white hover:bg-slate-800 disabled:opacity-50"
          >
            {submitting ? 'Recording Decision...' : 'Submit Verification Decision'}
          </button>
        </form>
      )}
    </div>
  );
};

export default VerifierCaseDetailPage;
