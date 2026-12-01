import React, { useState, useEffect, useCallback } from 'react';
import { useOutletContext } from 'react-router-dom';
import { adminApi } from '../../api/adminApi';
import {
  DataTable, Drawer, ErrorState, PermissionDenied, StatusBadge, Toast
} from '../components/AdminShared';
import { Modal } from '../../components/common/Modal';
import { Field } from '../../components/common/Field';

export const AdminAssessmentsPage = () => {
  const { hasPermission } = useOutletContext();

  const [status, setStatus] = useState('');
  const [integrityStatus, setIntegrityStatus] = useState('');
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ content: [], totalPages: 0, totalElements: 0 });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [toast, setToast] = useState(null);

  const [selectedAttempt, setSelectedAttempt] = useState(null);
  const [scoreModal, setScoreModal] = useState(null);
  const [newScore, setNewScore] = useState('');
  const [reason, setReason] = useState('');
  const [reauthCode, setReauthCode] = useState('');

  const load = useCallback(async () => {
    if (!hasPermission('assessments.monitor')) return;
    setLoading(true);
    setError('');
    try {
      const res = await adminApi.listAssessmentAttempts({
        status: status || undefined,
        integrityStatus: integrityStatus || undefined,
        page,
        size: 20,
      });
      setData(res);
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load assessment attempts.');
    } finally {
      setLoading(false);
    }
  }, [hasPermission, status, integrityStatus, page]);

  useEffect(() => {
    load();
  }, [load]);

  if (!hasPermission('assessments.monitor')) return <PermissionDenied permission="assessments.monitor" />;

  const openDetail = async (id) => {
    try {
      const detail = await adminApi.getAssessmentAttemptDetail(id);
      setSelectedAttempt(detail);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Failed to load attempt detail.' });
    }
  };

  const handleCorrectScore = async (e) => {
    e.preventDefault();
    if (!scoreModal) return;
    try {
      let reauthToken = null;
      if (reauthCode.trim()) {
        const r = await adminApi.reauth(reauthCode.trim());
        reauthToken = r.reauthToken;
      }
      await adminApi.correctAssessmentScore(scoreModal.id, {
        newScore: Number(newScore),
        reason: reason.trim(),
      }, reauthToken);
      setScoreModal(null);
      setToast({ type: 'success', message: 'Score correction recorded and audited.' });
      await load();
      if (selectedAttempt?.attempt?.id === scoreModal.id) await openDetail(scoreModal.id);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Score correction failed.' });
    }
  };

  const columns = [
    { key: 'id', label: 'Attempt', render: r => (
      <button type="button" onClick={() => openDetail(r.id)} className="font-mono text-xs font-semibold text-[#2563eb] hover:underline">
        #{r.id}
      </button>
    )},
    { key: 'assessmentTitle', label: 'Assessment' },
    { key: 'studentEmail', label: 'Candidate', render: r => r.studentEmail || '—' },
    { key: 'score', label: 'Score', render: r => <span className="font-mono">{r.score} / {r.maxScore}</span> },
    { key: 'status', label: 'Status', render: r => <StatusBadge status={r.status} /> },
    { key: 'integrityStatus', label: 'Integrity Signals', render: r => <StatusBadge status={r.integrityStatus} /> },
    { key: 'actions', label: 'Actions', render: r => hasPermission('assessments.correct') ? (
      <button
        type="button"
        onClick={() => { setScoreModal(r); setNewScore(String(r.score)); setReason(''); setReauthCode(''); }}
        className="text-xs font-semibold text-[#2563eb] hover:underline"
      >
        Correct Score
      </button>
    ) : '—' },
  ];

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-xl font-semibold text-[#17212b] font-sans">Assessment Operations (Read & Monitor)</h1>
        <p className="text-xs text-[#475569]">Monitor real participation, rule-based integrity signals, and permissioned score corrections.</p>
      </div>

      {toast && <Toast message={toast.message} type={toast.type} onDismiss={() => setToast(null)} />}

      <div className="admin-card p-3 flex flex-wrap gap-3">
        <select value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }} aria-label="Filter by status" className="rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm">
          <option value="">All Attempt Statuses</option>
          <option value="IN_PROGRESS">In Progress</option>
          <option value="COMPLETED">Completed</option>
          <option value="TERMINATED_INTEGRITY_PENDING_REVIEW">Integrity Lock</option>
        </select>
        <select value={integrityStatus} onChange={(e) => { setIntegrityStatus(e.target.value); setPage(0); }} aria-label="Filter by integrity status" className="rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm">
          <option value="">All Integrity Signals</option>
          <option value="NORMAL">Normal</option>
          <option value="MINOR_ANOMALY">Minor Anomaly</option>
          <option value="STRONG_ANOMALY_PATTERN">Strong Anomaly Pattern</option>
        </select>
      </div>

      {error ? <ErrorState message={error} onRetry={load} /> : (
        <DataTable columns={columns} rows={data.content} loading={loading} page={page} totalPages={data.totalPages} totalElements={data.totalElements} onPageChange={setPage} />
      )}

      <Drawer isOpen={Boolean(selectedAttempt)} onClose={() => setSelectedAttempt(null)} title={selectedAttempt ? `Attempt #${selectedAttempt.attempt.id}` : 'Attempt Detail'}>
        {selectedAttempt && (
          <div className="space-y-4 text-xs">
            <div className="p-3 bg-slate-50 rounded border border-[#e2e8f0] space-y-1">
              <div><span className="text-[#475569]">Assessment:</span> {selectedAttempt.attempt.assessmentTitle}</div>
              <div><span className="text-[#475569]">Creator:</span> {selectedAttempt.attempt.creatorEmail || '—'}</div>
              <div><span className="text-[#475569]">Score:</span> {selectedAttempt.attempt.score} / {selectedAttempt.attempt.maxScore}</div>
              <div><span className="text-[#475569]">Violations:</span> {selectedAttempt.attempt.violationCount}</div>
            </div>
            <div className="space-y-2">
              <h3 className="font-semibold uppercase tracking-wider text-[#475569] font-sans">Score Correction History</h3>
              {(selectedAttempt.scoreCorrections || []).length === 0 ? (
                <p className="text-[#475569]">No score corrections recorded.</p>
              ) : (
                selectedAttempt.scoreCorrections.map(c => (
                  <div key={c.id} className="p-2.5 rounded border border-[#e2e8f0] space-y-1">
                    <div className="font-semibold">{c.previousScore} → {c.newScore} ({c.adminEmail})</div>
                    <div>{c.reason}</div>
                  </div>
                ))
              )}
            </div>
          </div>
        )}
      </Drawer>

      <Modal isOpen={Boolean(scoreModal)} onClose={() => setScoreModal(null)} title="Permissioned Score Correction">
        <form onSubmit={handleCorrectScore} className="space-y-3">
          <Field label={`New Score (0 - ${scoreModal?.maxScore ?? 100})`} required>
            <input type="number" min={0} max={scoreModal?.maxScore ?? 100} required value={newScore} onChange={e => setNewScore(e.target.value)} className="w-full rounded border border-slate-300 px-3 py-2 text-sm" />
          </Field>
          <Field label="Correction Reason (min 10 chars)" required>
            <textarea rows={3} required minLength={10} value={reason} onChange={e => setReason(e.target.value)} className="w-full rounded border border-slate-300 px-3 py-2 text-sm" />
          </Field>
          <Field label="TOTP MFA Code (required if MFA enabled)">
            <input type="text" value={reauthCode} onChange={e => setReauthCode(e.target.value)} className="w-full rounded border border-slate-300 px-3 py-2 text-sm font-mono" placeholder="6-digit code" />
          </Field>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setScoreModal(null)} className="px-4 py-2 text-sm border border-slate-300 rounded">Cancel</button>
            <button type="submit" className="px-4 py-2 text-sm bg-[#2563eb] text-white rounded font-medium">Apply Correction</button>
          </div>
        </form>
      </Modal>
    </div>
  );
};

export default AdminAssessmentsPage;
