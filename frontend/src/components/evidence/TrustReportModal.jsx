import React, { useEffect, useState } from 'react';
import { evidenceApi } from '../../api/evidenceApi';
import { Modal } from '../common/Modal';
import { LoadingSpinner } from '../common/LoadingSpinner';
import { Alert } from '../common/Alert';
import { ShieldCheck, Hash, GitBranch, Flag } from 'lucide-react';

export const TrustReportModal = ({ isOpen, onClose, evidenceId, isStudent = false }) => {
  const [report, setReport] = useState(null);
  const [loading, setLoading] = useState(false);
  const [alert, setAlert] = useState({ type: null, message: null });
  const [disputeReason, setDisputeReason] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const loadReport = async () => {
    if (!evidenceId) return;
    try {
      setLoading(true);
      const data = await evidenceApi.getTrustReport(evidenceId);
      setReport(data);
    } catch (err) {
      setAlert({ type: 'error', message: err.response?.data?.message || 'Could not load Trust Report.' });
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    if (isOpen && evidenceId) {
      loadReport();
    }
  }, [isOpen, evidenceId]);

  const handleRequestReview = async () => {
    try {
      setSubmitting(true);
      await evidenceApi.requestIndependentReview(evidenceId, 'Candidate requested independent verification');
      setAlert({ type: 'success', message: 'Independent verification case opened.' });
      await loadReport();
    } catch (err) {
      setAlert({ type: 'error', message: err.response?.data?.message || 'Could not request review.' });
    } finally {
      setSubmitting(false);
    }
  };

  const handleDispute = async (e) => {
    e.preventDefault();
    if (!disputeReason.trim()) return;
    try {
      setSubmitting(true);
      await evidenceApi.openDispute(evidenceId, disputeReason);
      setDisputeReason('');
      setAlert({ type: 'success', message: 'Dispute opened and routed to an independent second verifier.' });
      await loadReport();
    } catch (err) {
      setAlert({ type: 'error', message: err.response?.data?.message || 'Could not submit dispute.' });
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <Modal isOpen={isOpen} onClose={onClose} title="Evidence Trust Report" size="lg">
      {loading && <LoadingSpinner text="Loading Evidence Trust Report..." />}
      {alert.message && (
        <div className="mb-3">
          <Alert type={alert.type} message={alert.message} onClose={() => setAlert({ type: null, message: null })} />
        </div>
      )}
      {!loading && report && (
        <div className="space-y-4 text-sm">
          <div>
            <h3 className="font-bold text-ink">{report.title}</h3>
            <p className="text-xs text-ink-muted">Skill: {report.skillName} • Version: v{report.currentVersionNumber}</p>
          </div>

          <div className="grid grid-cols-2 gap-2 text-xs">
            <div className="p-2.5 rounded-lg bg-paper-subtle border border-paper-border">
              <span className="font-bold text-ink-muted uppercase block">Integrity</span>
              <span className="font-mono text-ink">{report.integrityDimension}</span>
            </div>
            <div className="p-2.5 rounded-lg bg-paper-subtle border border-paper-border">
              <span className="font-bold text-ink-muted uppercase block">Provenance</span>
              <span className="font-mono text-ink">{report.provenanceDimension}</span>
            </div>
            <div className="p-2.5 rounded-lg bg-paper-subtle border border-paper-border">
              <span className="font-bold text-ink-muted uppercase block">Capability</span>
              <span className="font-mono text-ink">{report.capabilityDimension}</span>
            </div>
            <div className="p-2.5 rounded-lg bg-paper-subtle border border-paper-border">
              <span className="font-bold text-ink-muted uppercase block">Review Status</span>
              <span className="font-mono text-ink">{report.reviewDimension}</span>
            </div>
          </div>

          {report.currentSha256 && (
            <div className="p-2.5 rounded-lg border border-paper-border text-xs flex items-center gap-2">
              <Hash className="w-4 h-4 text-ink-muted shrink-0" />
              <span className="font-mono break-all text-ink">{report.currentSha256}</span>
            </div>
          )}

          {report.latestDecision && (
            <div className="p-3 rounded-lg border border-emerald-200 bg-emerald-50/50 space-y-1 text-xs">
              <div className="font-bold text-emerald-900 flex items-center gap-1.5">
                <ShieldCheck className="w-4 h-4" />
                {report.latestDecision.decision} ({report.latestDecision.verificationLevel})
              </div>
              <p><strong>Scope:</strong> {report.latestDecision.scope}</p>
              <p><strong>Limitations:</strong> {report.latestDecision.limitations}</p>
              <p><strong>Rationale:</strong> {report.latestDecision.rationale}</p>
            </div>
          )}

          {isStudent && ['SELF_REPORTED', 'STALE_NEW_VERSION', 'EXPIRED_OR_STALE', 'NEEDS_MORE_EVIDENCE'].includes(report.reviewDimension) && (
            <button
              type="button"
              disabled={submitting}
              onClick={handleRequestReview}
              className="px-3 py-2 rounded-lg text-xs font-semibold bg-slate-900 text-white hover:bg-slate-800 disabled:opacity-50"
            >
              {submitting ? 'Submitting...' : report.reviewDimension === 'SELF_REPORTED' ? 'Request Independent Verification' : 'Request Re-Verification for Updated Version'}
            </button>
          )}

          {isStudent && report.latestDecision && report.reviewDimension !== 'DISPUTED' && (
            <form onSubmit={handleDispute} className="space-y-2 pt-2 border-t border-paper-border">
              <label className="text-xs font-bold uppercase text-ink-muted flex items-center gap-1">
                <Flag className="w-3.5 h-3.5" /> Challenge / Dispute Decision
              </label>
              <textarea
                rows={2}
                value={disputeReason}
                onChange={(e) => setDisputeReason(e.target.value)}
                placeholder="Explain why you are challenging this decision..."
                className="w-full rounded-lg border border-paper-border px-3 py-2 text-xs"
              />
              <button
                type="submit"
                disabled={submitting || !disputeReason.trim()}
                className="px-3 py-1.5 rounded-lg text-xs font-semibold border border-rose-600 text-rose-700 hover:bg-rose-50 disabled:opacity-50"
              >
                Submit Dispute for Second Review
              </button>
            </form>
          )}

          {report.auditHistory?.length > 0 && (
            <div className="pt-2 border-t border-paper-border space-y-1">
              <span className="text-xs font-bold uppercase text-ink-muted flex items-center gap-1">
                <GitBranch className="w-3.5 h-3.5" /> Audit History ({report.auditHistory.length})
              </span>
              <div className="max-h-36 overflow-y-auto space-y-1">
                {report.auditHistory.map((ev, idx) => (
                  <div key={idx} className="text-[11px] text-ink-muted flex justify-between gap-2">
                    <span>{ev.eventType} ({ev.actorRole})</span>
                    <span>{new Date(ev.createdAt).toLocaleDateString()}</span>
                  </div>
                ))}
              </div>
            </div>
          )}
        </div>
      )}
    </Modal>
  );
};
