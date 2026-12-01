import React, { useState, useEffect, useCallback } from 'react';
import { useOutletContext, useSearchParams } from 'react-router-dom';
import { adminApi } from '../../api/adminApi';
import {
  DataTable, Drawer, ConfirmWithReasonModal, ErrorState,
  PermissionDenied, StatusBadge, Toast
} from '../components/AdminShared';

export const AdminOpportunitiesPage = () => {
  const { hasPermission } = useOutletContext();
  const [searchParams] = useSearchParams();

  const [query, setQuery] = useState('');
  const [status, setStatus] = useState(searchParams.get('status') || '');
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ content: [], totalPages: 0, totalElements: 0 });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [toast, setToast] = useState(null);

  const [selectedOpp, setSelectedOpp] = useState(null);
  const [modModal, setModModal] = useState(null);
  const [actionLoading, setActionLoading] = useState(false);

  const load = useCallback(async () => {
    if (!hasPermission('opportunities.moderate')) return;
    setLoading(true);
    setError('');
    try {
      const res = await adminApi.listOpportunities({
        query: query || undefined,
        moderationStatus: status || undefined,
        page,
        size: 20,
      });
      setData(res);
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load opportunities.');
    } finally {
      setLoading(false);
    }
  }, [hasPermission, query, status, page]);

  useEffect(() => {
    load();
  }, [load]);

  if (!hasPermission('opportunities.moderate')) {
    return <PermissionDenied permission="opportunities.moderate" />;
  }

  const openDetail = async (id) => {
    try {
      const detail = await adminApi.getOpportunityDetail(id);
      setSelectedOpp(detail);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Failed to load opportunity detail.' });
    }
  };

  const handleModerate = async (reason) => {
    if (!modModal) return;
    setActionLoading(true);
    try {
      await adminApi.moderateOpportunity(modModal.opp.id, {
        targetStatus: modModal.targetStatus,
        reason,
        expectedVersion: modModal.opp.version,
      });
      setToast({ type: 'success', message: `Opportunity "${modModal.opp.title}" → ${modModal.targetStatus}.` });
      setModModal(null);
      await load();
      if (selectedOpp?.id === modModal.opp.id) await openDetail(modModal.opp.id);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Moderation failed.' });
    } finally {
      setActionLoading(false);
    }
  };

  const columns = [
    { key: 'title', label: 'Opportunity', render: r => (
      <button type="button" onClick={() => openDetail(r.id)} className="font-medium text-[#2563eb] hover:underline text-left">
        {r.title}
      </button>
    )},
    { key: 'type', label: 'Type', render: r => `${r.type} · ${r.workType}` },
    { key: 'moderationStatus', label: 'Moderation', render: r => <StatusBadge status={r.moderationStatus} /> },
    { key: 'status', label: 'Live Status', render: r => <StatusBadge status={r.status} /> },
    { key: 'actions', label: 'Actions', render: r => (
      <div className="flex flex-wrap gap-2 text-xs font-semibold">
        {r.moderationStatus !== 'APPROVED' && (
          <button type="button" onClick={() => setModModal({ opp: r, targetStatus: 'APPROVED' })} className="text-[#15803d] hover:underline">
            Approve
          </button>
        )}
        {r.moderationStatus !== 'NEEDS_CHANGES' && (
          <button type="button" onClick={() => setModModal({ opp: r, targetStatus: 'NEEDS_CHANGES' })} className="text-[#b45309] hover:underline">
            Needs Changes
          </button>
        )}
        {r.moderationStatus !== 'ARCHIVED' && (
          <button type="button" onClick={() => setModModal({ opp: r, targetStatus: 'ARCHIVED' })} className="text-[#b91c1c] hover:underline">
            Archive
          </button>
        )}
      </div>
    )},
  ];

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-xl font-semibold text-[#17212b] font-sans">Opportunity Moderation</h1>
        <p className="text-xs text-[#475569]">Review, approve, request changes, or archive platform opportunities.</p>
      </div>

      {toast && <Toast message={toast.message} type={toast.type} onDismiss={() => setToast(null)} />}

      <div className="admin-card p-3 flex flex-wrap gap-3">
        <input
          type="search"
          value={query}
          onChange={(e) => { setQuery(e.target.value); setPage(0); }}
          placeholder="Search title or description..."
          aria-label="Search opportunities"
          className="flex-1 min-w-[200px] rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm"
        />
        <select value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }} aria-label="Filter by moderation status" className="rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm">
          <option value="">All Moderation States</option>
          <option value="DRAFT">Draft</option>
          <option value="SUBMITTED">Submitted</option>
          <option value="UNDER_REVIEW">Under Review</option>
          <option value="APPROVED">Approved</option>
          <option value="NEEDS_CHANGES">Needs Changes</option>
          <option value="REJECTED">Rejected</option>
          <option value="ARCHIVED">Archived</option>
        </select>
      </div>

      {error ? <ErrorState message={error} onRetry={load} /> : (
        <DataTable columns={columns} rows={data.content} loading={loading} page={page} totalPages={data.totalPages} totalElements={data.totalElements} onPageChange={setPage} />
      )}

      <Drawer isOpen={Boolean(selectedOpp)} onClose={() => setSelectedOpp(null)} title={selectedOpp?.title || 'Opportunity Detail'}>
        {selectedOpp && (
          <div className="space-y-4 text-xs">
            <div className="p-3 bg-slate-50 rounded border border-[#e2e8f0] space-y-1.5">
              <div><span className="text-[#475569]">Moderation:</span> <StatusBadge status={selectedOpp.moderationStatus} /></div>
              <div><span className="text-[#475569]">Live Status:</span> <StatusBadge status={selectedOpp.status} /></div>
              {selectedOpp.migratedApproved && <div className="text-[#0e7490] font-medium">Migrated existing published opportunity</div>}
            </div>
            <p className="text-sm text-[#17212b] whitespace-pre-wrap">{selectedOpp.description}</p>
            <div className="space-y-2">
              <h3 className="font-semibold uppercase tracking-wider text-[#475569] font-sans">Moderation History</h3>
              {(selectedOpp.history || []).length === 0 ? (
                <p className="text-[#475569]">No moderation history recorded.</p>
              ) : (
                selectedOpp.history.map(h => (
                  <div key={h.id} className="p-2.5 rounded border border-[#e2e8f0] space-y-1">
                    <div className="font-semibold">{h.fromStatus} → {h.toStatus}</div>
                    <div className="text-[#475569]">{h.moderatorEmail}</div>
                    <div>{h.reason}</div>
                  </div>
                ))
              )}
            </div>
          </div>
        )}
      </Drawer>

      <ConfirmWithReasonModal
        isOpen={Boolean(modModal)}
        onClose={() => setModModal(null)}
        onConfirm={handleModerate}
        title={`Moderate Opportunity: ${modModal?.targetStatus?.replace(/_/g, ' ')}`}
        description={`Updating "${modModal?.opp?.title}" moderation status to ${modModal?.targetStatus}.`}
        confirmLabel="Confirm"
        isDanger={modModal?.targetStatus === 'ARCHIVED' || modModal?.targetStatus === 'REJECTED'}
        loading={actionLoading}
      />
    </div>
  );
};

export default AdminOpportunitiesPage;
