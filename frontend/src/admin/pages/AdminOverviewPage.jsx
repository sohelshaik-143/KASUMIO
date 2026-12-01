import React, { useState, useEffect, useCallback } from 'react';
import { Link } from 'react-router-dom';
import { adminApi } from '../../api/adminApi';
import { ErrorState, StatusBadge } from '../components/AdminShared';

export const AdminOverviewPage = () => {
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const res = await adminApi.getOverview();
      setData(res);
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load admin overview.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  if (loading) {
    return (
      <div className="grid grid-cols-1 md:grid-cols-4 gap-4" aria-busy="true">
        {[1, 2, 3, 4].map(i => <div key={i} className="admin-card h-24 animate-pulse bg-slate-100" />)}
      </div>
    );
  }

  if (error) return <ErrorState message={error} onRetry={load} />;

  const counts = data?.counts || {};
  const health = data?.health || {};
  const recentAudit = data?.recentAudit || [];

  const metrics = [
    { label: 'Students', value: counts.students ?? 0, to: '/admin/users?role=STUDENT' },
    { label: 'Recruiters', value: counts.recruiters ?? 0, to: '/admin/users?role=RECRUITER' },
    { label: 'Pending Orgs', value: counts.pendingOrganizations ?? 0, to: '/admin/organizations?status=SUBMITTED' },
    { label: 'Pending Opportunities', value: counts.pendingOpportunities ?? 0, to: '/admin/opportunities?status=SUBMITTED' },
    { label: 'Active Opportunities', value: counts.activeOpportunities ?? 0, to: '/admin/opportunities?status=APPROVED' },
    { label: 'Open Safety Cases', value: counts.openCases ?? 0, to: '/admin/cases' },
    { label: 'Pending Outbox Jobs', value: counts.pendingJobs ?? 0, to: '/admin/health' },
    { label: 'Dead-Letter Jobs', value: counts.failedJobs ?? 0, to: '/admin/health' },
  ];

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-xl font-semibold text-[#17212b] font-sans">Control Room Overview</h1>
          <p className="text-xs text-[#475569]">Live platform metrics, pending queues, and system health.</p>
        </div>
        <StatusBadge status={health.overall || 'UNKNOWN'} />
      </div>

      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        {metrics.map(m => (
          <Link key={m.label} to={m.to} className="admin-card p-4 hover:border-[#2563eb] transition-colors">
            <div className="text-xs font-medium text-[#475569]">{m.label}</div>
            <div className="mt-1 text-2xl font-semibold text-[#17212b] font-mono">{m.value}</div>
          </Link>
        ))}
      </div>

      <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
        <div className="lg:col-span-2 admin-card p-5 space-y-3">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold text-[#17212b] font-sans">Recent Administrative Audit Activity</h2>
            <Link to="/admin/audit" className="text-xs font-medium text-[#2563eb] hover:underline">View all</Link>
          </div>
          {recentAudit.length === 0 ? (
            <p className="text-xs text-[#475569]">No administrative actions recorded yet.</p>
          ) : (
            <div className="divide-y divide-[#e2e8f0]">
              {recentAudit.map(item => (
                <div key={item.id} className="py-2.5 flex items-center justify-between gap-4 text-xs">
                  <div>
                    <div className="font-medium text-[#17212b]">{item.action}</div>
                    <div className="text-[#475569]">{item.actorEmail} · {item.targetType} #{item.targetId}</div>
                  </div>
                  <StatusBadge status={item.outcome} />
                </div>
              ))}
            </div>
          )}
        </div>

        <div className="admin-card p-5 space-y-3">
          <div className="flex items-center justify-between">
            <h2 className="text-sm font-semibold text-[#17212b] font-sans">Subsystem Health</h2>
            <Link to="/admin/health" className="text-xs font-medium text-[#2563eb] hover:underline">Details</Link>
          </div>
          <div className="space-y-2.5 text-xs">
            <div className="flex items-center justify-between">
              <span className="text-[#475569]">Database</span>
              <StatusBadge status={health.database?.status || 'UNKNOWN'} />
            </div>
            <div className="flex items-center justify-between">
              <span className="text-[#475569]">Disk Storage</span>
              <StatusBadge status={health.disk?.status || 'UNKNOWN'} />
            </div>
            <div className="flex items-center justify-between">
              <span className="text-[#475569]">Outbox Queue</span>
              <StatusBadge status={health.outbox?.status || 'UNKNOWN'} />
            </div>
            <div className="flex items-center justify-between">
              <span className="text-[#475569]">Code Judge</span>
              <StatusBadge status={health.codeJudge?.status || 'UNKNOWN'} />
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};

export default AdminOverviewPage;
