import React, { useState, useEffect, useCallback } from 'react';
import { useOutletContext } from 'react-router-dom';
import { Download } from 'lucide-react';
import { adminApi } from '../../api/adminApi';
import { DataTable, Drawer, ErrorState, PermissionDenied, StatusBadge } from '../components/AdminShared';

export const AdminAuditPage = () => {
  const { hasPermission } = useOutletContext();

  const [actor, setActor] = useState('');
  const [action, setAction] = useState('');
  const [page, setPage] = useState(0);
  const [data, setData] = useState({ content: [], totalPages: 0, totalElements: 0 });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [selected, setSelected] = useState(null);

  const load = useCallback(async () => {
    if (!hasPermission('audit.read')) return;
    setLoading(true);
    setError('');
    try {
      const res = await adminApi.listAuditLogs({
        actor: actor || undefined,
        action: action || undefined,
        page,
        size: 20,
      });
      setData(res);
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load audit logs.');
    } finally {
      setLoading(false);
    }
  }, [hasPermission, actor, action, page]);

  useEffect(() => {
    load();
  }, [load]);

  if (!hasPermission('audit.read')) return <PermissionDenied permission="audit.read" />;

  const handleExport = async () => {
    const blob = await adminApi.exportAuditCsv({ actor: actor || undefined, action: action || undefined });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'kasumio-admin-audit.csv';
    a.click();
    URL.revokeObjectURL(url);
  };

  const columns = [
    { key: 'createdAt', label: 'Timestamp', render: r => <span className="font-mono text-xs">{String(r.createdAt).replace('T', ' ').slice(0, 19)}</span> },
    { key: 'actorEmail', label: 'Actor', render: r => (
      <div>
        <div className="font-medium">{r.actorEmail}</div>
        <div className="text-xs text-[#475569] font-mono">{r.actorRole}</div>
      </div>
    )},
    { key: 'action', label: 'Action', render: r => (
      <button type="button" onClick={() => setSelected(r)} className="font-mono text-xs font-semibold text-[#2563eb] hover:underline text-left">
        {r.action}
      </button>
    )},
    { key: 'target', label: 'Target', render: r => `${r.targetType} #${r.targetId}` },
    { key: 'outcome', label: 'Outcome', render: r => <StatusBadge status={r.outcome} /> },
  ];

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-semibold text-[#17212b] font-sans">Append-Only Audit Log</h1>
          <p className="text-xs text-[#475569]">Immutable ledger of every administrative state change.</p>
        </div>
        {hasPermission('audit.export') && (
          <button type="button" onClick={handleExport} className="inline-flex items-center gap-1.5 px-3 py-2 rounded-md border border-[#e2e8f0] bg-white text-xs font-semibold hover:bg-slate-50">
            <Download className="w-3.5 h-3.5" aria-hidden="true" />
            Export CSV
          </button>
        )}
      </div>

      <div className="admin-card p-3 flex flex-wrap gap-3">
        <input type="search" value={actor} onChange={e => { setActor(e.target.value); setPage(0); }} placeholder="Filter by actor email..." aria-label="Filter by actor" className="flex-1 min-w-[180px] rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm" />
        <input type="search" value={action} onChange={e => { setAction(e.target.value); setPage(0); }} placeholder="Filter by action..." aria-label="Filter by action" className="flex-1 min-w-[180px] rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm" />
      </div>

      {error ? <ErrorState message={error} onRetry={load} /> : (
        <DataTable columns={columns} rows={data.content} loading={loading} page={page} totalPages={data.totalPages} totalElements={data.totalElements} onPageChange={setPage} />
      )}

      <Drawer isOpen={Boolean(selected)} onClose={() => setSelected(null)} title={selected?.action || 'Audit Detail'}>
        {selected && (
          <div className="space-y-3 text-xs">
            <div><span className="text-[#475569]">Actor:</span> {selected.actorEmail} ({selected.actorRole})</div>
            <div><span className="text-[#475569]">Target:</span> {selected.targetType} #{selected.targetId}</div>
            <div><span className="text-[#475569]">Correlation ID:</span> <code className="font-mono">{selected.correlationId || '—'}</code></div>
            <div><span className="text-[#475569]">Reason:</span> <p className="mt-1 p-2 bg-slate-50 rounded border border-[#e2e8f0]">{selected.reason}</p></div>
            {selected.previousStateJson && (
              <div><span className="text-[#475569]">Previous State:</span> <pre className="mt-1 p-2 bg-slate-50 rounded border border-[#e2e8f0] overflow-x-auto">{selected.previousStateJson}</pre></div>
            )}
            {selected.newStateJson && (
              <div><span className="text-[#475569]">New State:</span> <pre className="mt-1 p-2 bg-slate-50 rounded border border-[#e2e8f0] overflow-x-auto">{selected.newStateJson}</pre></div>
            )}
          </div>
        )}
      </Drawer>
    </div>
  );
};

export default AdminAuditPage;
