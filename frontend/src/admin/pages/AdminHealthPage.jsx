import React, { useState, useEffect, useCallback } from 'react';
import { useOutletContext } from 'react-router-dom';
import { RefreshCw } from 'lucide-react';
import { adminApi } from '../../api/adminApi';
import { ErrorState, PermissionDenied, StatusBadge } from '../components/AdminShared';

export const AdminHealthPage = () => {
  const { hasPermission } = useOutletContext();
  const [health, setHealth] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const load = useCallback(async () => {
    if (!hasPermission('health.read')) return;
    setLoading(true);
    setError('');
    try {
      const res = await adminApi.getHealth();
      setHealth(res);
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load platform health.');
    } finally {
      setLoading(false);
    }
  }, [hasPermission]);

  useEffect(() => {
    load();
  }, [load]);

  if (!hasPermission('health.read')) return <PermissionDenied permission="health.read" />;
  if (loading) return <div className="admin-card h-48 animate-pulse bg-slate-100" />;
  if (error) return <ErrorState message={error} onRetry={load} />;

  return (
    <div className="space-y-5">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-semibold text-[#17212b] font-sans">Platform Health</h1>
          <p className="text-xs text-[#475569]">Real-time database, disk, outbox queue depth, and external judge status.</p>
        </div>
        <div className="flex items-center gap-3">
          <StatusBadge status={health?.overall || 'UNKNOWN'} />
          <button type="button" onClick={load} className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md border border-[#e2e8f0] bg-white text-xs font-semibold hover:bg-slate-50">
            <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
            Refresh
          </button>
        </div>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
        <div className="admin-card p-5 space-y-2">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold font-sans">Database (SELECT 1)</h2>
            <StatusBadge status={health?.database?.status || 'UNKNOWN'} />
          </div>
          <p className="text-xs text-[#475569]">Latency: <span className="font-mono">{health?.database?.latencyMs ?? '—'} ms</span></p>
        </div>

        <div className="admin-card p-5 space-y-2">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold font-sans">Disk Storage</h2>
            <StatusBadge status={health?.disk?.status || 'UNKNOWN'} />
          </div>
          <p className="text-xs text-[#475569]">Free: <span className="font-mono">{health?.disk?.freeMb ?? '—'} MB</span> / {health?.disk?.totalMb ?? '—'} MB</p>
        </div>

        <div className="admin-card p-5 space-y-2">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold font-sans">Outbox Job Queue</h2>
            <StatusBadge status={health?.outbox?.status || 'UNKNOWN'} />
          </div>
          <div className="grid grid-cols-4 gap-2 pt-1 text-xs font-mono">
            <div><span className="text-[#475569] block">Pending</span>{health?.outbox?.pending ?? 0}</div>
            <div><span className="text-[#475569] block">Retrying</span>{health?.outbox?.retrying ?? 0}</div>
            <div><span className="text-[#b91c1c] block">Dead Letter</span>{health?.outbox?.deadLetter ?? 0}</div>
            <div><span className="text-[#15803d] block">Completed</span>{health?.outbox?.completed ?? 0}</div>
          </div>
        </div>

        <div className="admin-card p-5 space-y-2">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold font-sans">Isolated Code Judge</h2>
            <StatusBadge status={health?.codeJudge?.status || 'UNKNOWN'} />
          </div>
          <p className="text-xs text-[#475569]">
            {health?.codeJudge?.reason || 'External code execution adapter availability.'}
          </p>
        </div>
      </div>
    </div>
  );
};

export default AdminHealthPage;
