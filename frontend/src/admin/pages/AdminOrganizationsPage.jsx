import React, { useState, useEffect, useCallback } from 'react';
import { useOutletContext, useSearchParams } from 'react-router-dom';
import { adminApi } from '../../api/adminApi';
import {
  DataTable, Drawer, ConfirmWithReasonModal, ErrorState,
  PermissionDenied, StatusBadge, Toast
} from '../components/AdminShared';

export const AdminOrganizationsPage = () => {
  const { hasPermission } = useOutletContext();
  const [searchParams] = useSearchParams();

  const [query, setQuery] = useState('');
  const [status, setStatus] = useState(searchParams.get('status') || '');
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ content: [], totalPages: 0, totalElements: 0 });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [toast, setToast] = useState(null);

  const [selectedOrg, setSelectedOrg] = useState(null);
  const [transitionModal, setTransitionModal] = useState(null);
  const [actionLoading, setActionLoading] = useState(false);

  const load = useCallback(async () => {
    if (!hasPermission('recruiters.verify') && !hasPermission('users.read')) return;
    setLoading(true);
    setError('');
    try {
      const res = await adminApi.listOrganizations({
        query: query || undefined,
        verificationStatus: status || undefined,
        page,
        size: 20,
      });
      setData(res);
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load organizations.');
    } finally {
      setLoading(false);
    }
  }, [hasPermission, query, status, page]);

  useEffect(() => {
    load();
  }, [load]);

  if (!hasPermission('recruiters.verify') && !hasPermission('users.read')) {
    return <PermissionDenied permission="recruiters.verify" />;
  }

  const openDetail = async (id) => {
    try {
      const detail = await adminApi.getOrganizationDetail(id);
      setSelectedOrg(detail);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Failed to load organization detail.' });
    }
  };

  const handleTransition = async (reason) => {
    if (!transitionModal) return;
    setActionLoading(true);
    try {
      await adminApi.transitionOrganization(transitionModal.org.id, {
        targetStatus: transitionModal.targetStatus,
        reason,
        expectedVersion: transitionModal.org.version,
      });
      setToast({ type: 'success', message: `${transitionModal.org.name} moved to ${transitionModal.targetStatus}.` });
      setTransitionModal(null);
      await load();
      if (selectedOrg?.id === transitionModal.org.id) await openDetail(transitionModal.org.id);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Transition failed.' });
    } finally {
      setActionLoading(false);
    }
  };

  const columns = [
    { key: 'name', label: 'Organization', render: r => (
      <button type="button" onClick={() => openDetail(r.id)} className="font-medium text-[#2563eb] hover:underline text-left">
        {r.name}
      </button>
    )},
    { key: 'type', label: 'Type' },
    { key: 'verificationStatus', label: 'Verification', render: r => <StatusBadge status={r.verificationStatus} /> },
    { key: 'actions', label: 'Workflow Actions', render: r => hasPermission('recruiters.verify') ? (
      <div className="flex flex-wrap gap-2 text-xs font-semibold">
        {r.verificationStatus !== 'UNDER_REVIEW' && r.verificationStatus !== 'VERIFIED' && (
          <button type="button" onClick={() => setTransitionModal({ org: r, targetStatus: 'UNDER_REVIEW' })} className="text-[#0e7490] hover:underline">
            Review
          </button>
        )}
        {r.verificationStatus !== 'VERIFIED' && (
          <button type="button" onClick={() => setTransitionModal({ org: r, targetStatus: 'VERIFIED' })} className="text-[#15803d] hover:underline">
            Verify
          </button>
        )}
        {r.verificationStatus !== 'MORE_INFO_REQUIRED' && r.verificationStatus !== 'VERIFIED' && (
          <button type="button" onClick={() => setTransitionModal({ org: r, targetStatus: 'MORE_INFO_REQUIRED' })} className="text-[#b45309] hover:underline">
            Request Info
          </button>
        )}
        {r.verificationStatus !== 'REJECTED' && (
          <button type="button" onClick={() => setTransitionModal({ org: r, targetStatus: 'REJECTED' })} className="text-[#b91c1c] hover:underline">
            Reject
          </button>
        )}
      </div>
    ) : '—' },
  ];

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-xl font-semibold text-[#17212b] font-sans">Organization & Recruiter Verification</h1>
        <p className="text-xs text-[#475569]">Trust Ledger workflow: SUBMITTED → UNDER REVIEW → VERIFIED / MORE INFO / REJECTED.</p>
      </div>

      {toast && <Toast message={toast.message} type={toast.type} onDismiss={() => setToast(null)} />}

      <div className="admin-card p-3 flex flex-wrap gap-3">
        <input
          type="search"
          value={query}
          onChange={(e) => { setQuery(e.target.value); setPage(0); }}
          placeholder="Search organization name..."
          aria-label="Search organizations"
          className="flex-1 min-w-[200px] rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm"
        />
        <select value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }} aria-label="Filter by verification status" className="rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm">
          <option value="">All States</option>
          <option value="SUBMITTED">Submitted</option>
          <option value="UNDER_REVIEW">Under Review</option>
          <option value="MORE_INFO_REQUIRED">More Info Required</option>
          <option value="VERIFIED">Verified</option>
          <option value="REJECTED">Rejected</option>
        </select>
      </div>

      {error ? <ErrorState message={error} onRetry={load} /> : (
        <DataTable columns={columns} rows={data.content} loading={loading} page={page} totalPages={data.totalPages} totalElements={data.totalElements} onPageChange={setPage} />
      )}

      <Drawer isOpen={Boolean(selectedOrg)} onClose={() => setSelectedOrg(null)} title={selectedOrg?.name || 'Organization Detail'}>
        {selectedOrg && (
          <div className="space-y-4 text-xs">
            <div className="p-3 bg-slate-50 rounded border border-[#e2e8f0] space-y-1.5">
              <div><span className="text-[#475569]">Status:</span> <StatusBadge status={selectedOrg.verificationStatus} /></div>
              <div><span className="text-[#475569]">Type:</span> {selectedOrg.type}</div>
              <div><span className="text-[#475569]">Latest Reason:</span> {selectedOrg.reviewReason || '—'}</div>
            </div>
            <div className="space-y-2">
              <h3 className="font-semibold uppercase tracking-wider text-[#475569] font-sans">Verification History</h3>
              {(selectedOrg.history || []).length === 0 ? (
                <p className="text-[#475569]">No verification transitions recorded.</p>
              ) : (
                selectedOrg.history.map(h => (
                  <div key={h.id} className="p-2.5 rounded border border-[#e2e8f0] space-y-1">
                    <div className="font-semibold">{h.fromStatus} → {h.toStatus}</div>
                    <div className="text-[#475569]">{h.reviewerEmail}</div>
                    <div>{h.reason}</div>
                  </div>
                ))
              )}
            </div>
          </div>
        )}
      </Drawer>

      <ConfirmWithReasonModal
        isOpen={Boolean(transitionModal)}
        onClose={() => setTransitionModal(null)}
        onConfirm={handleTransition}
        title={`Set Verification: ${transitionModal?.targetStatus?.replace(/_/g, ' ')}`}
        description={`Transitioning ${transitionModal?.org?.name} to ${transitionModal?.targetStatus}.`}
        confirmLabel="Confirm Transition"
        isDanger={transitionModal?.targetStatus === 'REJECTED'}
        loading={actionLoading}
      />
    </div>
  );
};

export default AdminOrganizationsPage;
