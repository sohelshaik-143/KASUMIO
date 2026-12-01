import React, { useState, useEffect, useCallback } from 'react';
import { useOutletContext } from 'react-router-dom';
import { Plus, Paperclip } from 'lucide-react';
import { adminApi } from '../../api/adminApi';
import {
  DataTable, Drawer, ConfirmWithReasonModal, ErrorState,
  PermissionDenied, StatusBadge, Toast
} from '../components/AdminShared';
import { Modal } from '../../components/common/Modal';
import { Field } from '../../components/common/Field';

export const AdminCasesPage = () => {
  const { hasPermission } = useOutletContext();

  const [status, setStatus] = useState('');
  const [severity, setSeverity] = useState('');
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ content: [], totalPages: 0, totalElements: 0 });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [toast, setToast] = useState(null);

  const [selectedCase, setSelectedCase] = useState(null);
  const [noteText, setNoteText] = useState('');
  const [createOpen, setCreateOpen] = useState(false);
  const [newCase, setNewCase] = useState({ title: '', description: '', category: 'FRAUD', severity: 'MEDIUM', priority: 'NORMAL' });
  const [transitionModal, setTransitionModal] = useState(null);
  const [actionLoading, setActionLoading] = useState(false);

  const load = useCallback(async () => {
    if (!hasPermission('cases.manage')) return;
    setLoading(true);
    setError('');
    try {
      const res = await adminApi.listCases({
        status: status || undefined,
        severity: severity || undefined,
        page,
        size: 20,
      });
      setData(res);
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load safety cases.');
    } finally {
      setLoading(false);
    }
  }, [hasPermission, status, severity, page]);

  useEffect(() => {
    load();
  }, [load]);

  if (!hasPermission('cases.manage')) return <PermissionDenied permission="cases.manage" />;

  const openDetail = async (id) => {
    try {
      const detail = await adminApi.getCaseDetail(id);
      setSelectedCase(detail);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Failed to load case detail.' });
    }
  };

  const handleCreate = async (e) => {
    e.preventDefault();
    try {
      await adminApi.createCase(newCase);
      setCreateOpen(false);
      setNewCase({ title: '', description: '', category: 'FRAUD', severity: 'MEDIUM', priority: 'NORMAL' });
      setToast({ type: 'success', message: 'Safety case created.' });
      await load();
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Failed to create case.' });
    }
  };

  const handleTransition = async (reason) => {
    if (!transitionModal) return;
    setActionLoading(true);
    try {
      await adminApi.transitionCase(transitionModal.sc.id, {
        targetStatus: transitionModal.targetStatus,
        reason,
        expectedVersion: transitionModal.sc.version,
      });
      setToast({ type: 'success', message: `Case ${transitionModal.sc.caseNumber} → ${transitionModal.targetStatus}.` });
      setTransitionModal(null);
      await load();
      if (selectedCase?.id === transitionModal.sc.id) await openDetail(transitionModal.sc.id);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Case transition failed.' });
    } finally {
      setActionLoading(false);
    }
  };

  const handleAddNote = async (e) => {
    e.preventDefault();
    if (!selectedCase || noteText.trim().length < 3) return;
    try {
      await adminApi.addCaseNote(selectedCase.id, noteText.trim());
      setNoteText('');
      await openDetail(selectedCase.id);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Failed to add note.' });
    }
  };

  const handleFileUpload = async (e) => {
    const file = e.target.files?.[0];
    if (!file || !selectedCase) return;
    try {
      await adminApi.uploadCaseAttachment(selectedCase.id, file);
      setToast({ type: 'success', message: 'Evidence attachment uploaded.' });
      await openDetail(selectedCase.id);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Upload rejected.' });
    }
  };

  const columns = [
    { key: 'caseNumber', label: 'Case #', render: r => (
      <button type="button" onClick={() => openDetail(r.id)} className="font-mono text-xs font-semibold text-[#2563eb] hover:underline">
        {r.caseNumber}
      </button>
    )},
    { key: 'title', label: 'Title' },
    { key: 'category', label: 'Category' },
    { key: 'severity', label: 'Severity', render: r => <StatusBadge status={r.severity} /> },
    { key: 'status', label: 'Status', render: r => <StatusBadge status={r.status} /> },
    { key: 'actions', label: 'Workflow', render: r => (
      <div className="flex gap-2 text-xs font-semibold">
        {r.status === 'NEW' && (
          <button type="button" onClick={() => setTransitionModal({ sc: r, targetStatus: 'INVESTIGATING' })} className="text-[#0e7490] hover:underline">
            Investigate
          </button>
        )}
        {r.status !== 'RESOLVED' && r.status !== 'DISMISSED' && (
          <button type="button" onClick={() => setTransitionModal({ sc: r, targetStatus: 'RESOLVED' })} className="text-[#15803d] hover:underline">
            Resolve
          </button>
        )}
      </div>
    )},
  ];

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-semibold text-[#17212b] font-sans">Trust & Safety Cases</h1>
          <p className="text-xs text-[#475569]">Case file investigation, evidence preservation, and resolution.</p>
        </div>
        <button
          type="button"
          onClick={() => setCreateOpen(true)}
          className="inline-flex items-center gap-1.5 px-3 py-2 rounded-md bg-[#2563eb] text-white text-xs font-semibold hover:bg-blue-700"
        >
          <Plus className="w-4 h-4" aria-hidden="true" />
          New Case
        </button>
      </div>

      {toast && <Toast message={toast.message} type={toast.type} onDismiss={() => setToast(null)} />}

      <div className="admin-card p-3 flex flex-wrap gap-3">
        <select value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }} aria-label="Filter by status" className="rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm">
          <option value="">All Statuses</option>
          <option value="NEW">New</option>
          <option value="TRIAGED">Triaged</option>
          <option value="INVESTIGATING">Investigating</option>
          <option value="ACTION_REQUIRED">Action Required</option>
          <option value="RESOLVED">Resolved</option>
          <option value="DISMISSED">Dismissed</option>
        </select>
        <select value={severity} onChange={(e) => { setSeverity(e.target.value); setPage(0); }} aria-label="Filter by severity" className="rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm">
          <option value="">All Severities</option>
          <option value="LOW">Low</option>
          <option value="MEDIUM">Medium</option>
          <option value="HIGH">High</option>
          <option value="CRITICAL">Critical</option>
        </select>
      </div>

      {error ? <ErrorState message={error} onRetry={load} /> : (
        <DataTable columns={columns} rows={data.content} loading={loading} page={page} totalPages={data.totalPages} totalElements={data.totalElements} onPageChange={setPage} />
      )}

      <Drawer isOpen={Boolean(selectedCase)} onClose={() => setSelectedCase(null)} title={selectedCase ? `${selectedCase.caseNumber}: ${selectedCase.title}` : 'Case File'}>
        {selectedCase && (
          <div className="space-y-5 text-xs">
            <div className="p-3 bg-slate-50 rounded border border-[#e2e8f0] space-y-1.5">
              <div><span className="text-[#475569]">Status:</span> <StatusBadge status={selectedCase.status} /></div>
              <div><span className="text-[#475569]">Category:</span> {selectedCase.category} · <span className="text-[#475569]">Severity:</span> {selectedCase.severity}</div>
            </div>
            <p className="text-sm text-[#17212b] whitespace-pre-wrap">{selectedCase.description}</p>

            <div className="space-y-2">
              <label className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded border border-[#e2e8f0] bg-white cursor-pointer hover:bg-slate-50 font-medium">
                <Paperclip className="w-3.5 h-3.5" aria-hidden="true" />
                Attach Evidence (PNG, JPEG, PDF, TXT)
                <input type="file" onChange={handleFileUpload} className="sr-only" />
              </label>
              {(selectedCase.attachments || []).map(a => (
                <div key={a.id} className="p-2 rounded border border-[#e2e8f0] flex justify-between">
                  <span>{a.originalFilename}</span>
                  <span className="text-[#475569] font-mono">{a.contentType}</span>
                </div>
              ))}
            </div>

            <form onSubmit={handleAddNote} className="space-y-2">
              <Field label="Investigation Note">
                <textarea rows={2} value={noteText} onChange={e => setNoteText(e.target.value)} className="w-full rounded border border-slate-300 p-2 text-xs" />
              </Field>
              <button type="submit" className="px-3 py-1.5 bg-[#17365d] text-white rounded font-medium">Add Note</button>
            </form>

            <div className="space-y-2">
              {(selectedCase.notes || []).map(n => (
                <div key={n.id} className="p-2.5 rounded border border-[#e2e8f0] space-y-1">
                  <div className="text-[#475569]">{n.authorEmail}</div>
                  <div>{n.note}</div>
                </div>
              ))}
            </div>
          </div>
        )}
      </Drawer>

      <Modal isOpen={createOpen} onClose={() => setCreateOpen(false)} title="Open Safety Case">
        <form onSubmit={handleCreate} className="space-y-3">
          <Field label="Case Title" required>
            <input type="text" required minLength={5} value={newCase.title} onChange={e => setNewCase({ ...newCase, title: e.target.value })} className="w-full rounded border border-slate-300 px-3 py-2 text-sm" />
          </Field>
          <Field label="Category" required>
            <select value={newCase.category} onChange={e => setNewCase({ ...newCase, category: e.target.value })} className="w-full rounded border border-slate-300 px-3 py-2 text-sm">
              <option value="FRAUD">Fraud / Phishing</option>
              <option value="INTEGRITY">Assessment Integrity</option>
              <option value="ABUSE">Harassment / Abuse</option>
              <option value="IMPERSONATION">Impersonation</option>
            </select>
          </Field>
          <Field label="Severity" required>
            <select value={newCase.severity} onChange={e => setNewCase({ ...newCase, severity: e.target.value })} className="w-full rounded border border-slate-300 px-3 py-2 text-sm">
              <option value="LOW">Low</option>
              <option value="MEDIUM">Medium</option>
              <option value="HIGH">High</option>
              <option value="CRITICAL">Critical</option>
            </select>
          </Field>
          <Field label="Description" required>
            <textarea rows={3} required minLength={10} value={newCase.description} onChange={e => setNewCase({ ...newCase, description: e.target.value })} className="w-full rounded border border-slate-300 px-3 py-2 text-sm" />
          </Field>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setCreateOpen(false)} className="px-4 py-2 text-sm border border-slate-300 rounded">Cancel</button>
            <button type="submit" className="px-4 py-2 text-sm bg-[#2563eb] text-white rounded font-medium">Create Case</button>
          </div>
        </form>
      </Modal>

      <ConfirmWithReasonModal
        isOpen={Boolean(transitionModal)}
        onClose={() => setTransitionModal(null)}
        onConfirm={handleTransition}
        title={`Update Case: ${transitionModal?.targetStatus}`}
        description={`Transitioning ${transitionModal?.sc?.caseNumber} to ${transitionModal?.targetStatus}.`}
        confirmLabel="Confirm"
        loading={actionLoading}
      />
    </div>
  );
};

export default AdminCasesPage;
