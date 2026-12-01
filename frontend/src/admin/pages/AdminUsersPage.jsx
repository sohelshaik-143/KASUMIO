import React, { useState, useEffect, useCallback } from 'react';
import { useOutletContext, useSearchParams } from 'react-router-dom';
import { adminApi } from '../../api/adminApi';
import {
  DataTable, Drawer, ConfirmWithReasonModal, ErrorState,
  PermissionDenied, StatusBadge, Toast
} from '../components/AdminShared';
import { Field } from '../../components/common/Field';

export const AdminUsersPage = () => {
  const { hasPermission } = useOutletContext();
  const [searchParams] = useSearchParams();

  const [query, setQuery] = useState('');
  const [role, setRole] = useState(searchParams.get('role') || '');
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const [sortBy, setSortBy] = useState('createdAt');
  const [sortDir, setSortDir] = useState('DESC');

  const [data, setData] = useState({ content: [], totalPages: 0, totalElements: 0 });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [toast, setToast] = useState(null);

  const [selectedUser, setSelectedUser] = useState(null);
  const [noteText, setNoteText] = useState('');
  const [actionModal, setActionModal] = useState(null); // { type: 'suspend' | 'reactivate', user }
  const [actionLoading, setActionLoading] = useState(false);

  const load = useCallback(async () => {
    if (!hasPermission('users.read')) return;
    setLoading(true);
    setError('');
    try {
      const res = await adminApi.listUsers({
        query: query || undefined,
        role: role || undefined,
        status: status || undefined,
        page,
        size: 20,
        sortBy,
        sortDir,
      });
      setData(res);
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load users.');
    } finally {
      setLoading(false);
    }
  }, [hasPermission, query, role, status, page, sortBy, sortDir]);

  useEffect(() => {
    load();
  }, [load]);

  if (!hasPermission('users.read')) return <PermissionDenied permission="users.read" />;

  const openDetail = async (id) => {
    try {
      const detail = await adminApi.getUserDetail(id);
      setSelectedUser(detail);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Failed to load user detail.' });
    }
  };

  const handleConfirmAction = async (reason) => {
    if (!actionModal) return;
    setActionLoading(true);
    try {
      const payload = { reason, expectedVersion: actionModal.user.version };
      if (actionModal.type === 'suspend') {
        await adminApi.suspendUser(actionModal.user.id, payload);
        setToast({ type: 'success', message: `User ${actionModal.user.email} suspended.` });
      } else {
        await adminApi.reactivateUser(actionModal.user.id, payload);
        setToast({ type: 'success', message: `User ${actionModal.user.email} reactivated.` });
      }
      setActionModal(null);
      await load();
      if (selectedUser?.id === actionModal.user.id) await openDetail(actionModal.user.id);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Action failed.' });
    } finally {
      setActionLoading(false);
    }
  };

  const handleAddNote = async (e) => {
    e.preventDefault();
    if (!selectedUser || noteText.trim().length < 3) return;
    try {
      await adminApi.addUserNote(selectedUser.id, noteText.trim());
      setNoteText('');
      setToast({ type: 'success', message: 'Internal note saved.' });
      await openDetail(selectedUser.id);
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Failed to add note.' });
    }
  };

  const columns = [
    { key: 'email', label: 'Email', sortable: true, render: r => (
      <button type="button" onClick={() => openDetail(r.id)} className="font-medium text-[#2563eb] hover:underline text-left">
        {r.email}
      </button>
    )},
    { key: 'fullName', label: 'Name', render: r => r.fullName || '—' },
    { key: 'role', label: 'Role', sortable: true, render: r => (
      <span className="font-mono text-xs">{r.adminRole ? `${r.role} (${r.adminRole})` : r.role}</span>
    )},
    { key: 'status', label: 'Status', sortable: true, render: r => <StatusBadge status={r.status} /> },
    { key: 'organizationName', label: 'Organization', render: r => r.organizationName || '—' },
    { key: 'actions', label: 'Actions', render: r => (
      <div className="flex items-center gap-2">
        {hasPermission('users.suspend') && r.status !== 'SUSPENDED' && (
          <button
            type="button"
            onClick={() => setActionModal({ type: 'suspend', user: r })}
            className="text-xs font-semibold text-[#b91c1c] hover:underline"
          >
            Suspend
          </button>
        )}
        {hasPermission('users.suspend') && r.status === 'SUSPENDED' && (
          <button
            type="button"
            onClick={() => setActionModal({ type: 'reactivate', user: r })}
            className="text-xs font-semibold text-[#15803d] hover:underline"
          >
            Reactivate
          </button>
        )}
      </div>
    )},
  ];

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold text-[#17212b] font-sans">Users Directory</h1>
          <p className="text-xs text-[#475569]">Search, inspect, and enforce account status across all roles.</p>
        </div>
      </div>

      {toast && <Toast message={toast.message} type={toast.type} onDismiss={() => setToast(null)} />}

      <div className="admin-card p-3 flex flex-wrap gap-3">
        <input
          type="search"
          value={query}
          onChange={(e) => { setQuery(e.target.value); setPage(0); }}
          placeholder="Search email or name..."
          aria-label="Search users"
          className="flex-1 min-w-[200px] rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm"
        />
        <select value={role} onChange={(e) => { setRole(e.target.value); setPage(0); }} aria-label="Filter by role" className="rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm">
          <option value="">All Roles</option>
          <option value="STUDENT">Student</option>
          <option value="RECRUITER">Recruiter</option>
          <option value="ADMIN">Admin</option>
        </select>
        <select value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }} aria-label="Filter by status" className="rounded-md border border-[#e2e8f0] px-3 py-1.5 text-sm">
          <option value="">All Statuses</option>
          <option value="ACTIVE">Active</option>
          <option value="PENDING">Pending</option>
          <option value="SUSPENDED">Suspended</option>
        </select>
      </div>

      {error ? <ErrorState message={error} onRetry={load} /> : (
        <DataTable
          columns={columns}
          rows={data.content}
          loading={loading}
          page={page}
          totalPages={data.totalPages}
          totalElements={data.totalElements}
          onPageChange={setPage}
          sortBy={sortBy}
          sortDir={sortDir}
          onSort={(col) => {
            if (sortBy === col) setSortDir(d => d === 'ASC' ? 'DESC' : 'ASC');
            else { setSortBy(col); setSortDir('ASC'); }
          }}
        />
      )}

      <Drawer isOpen={Boolean(selectedUser)} onClose={() => setSelectedUser(null)} title={selectedUser?.email || 'User Detail'}>
        {selectedUser && (
          <div className="space-y-5 text-sm">
            <div className="grid grid-cols-2 gap-3 p-3 bg-slate-50 rounded border border-[#e2e8f0] text-xs">
              <div><span className="text-[#475569]">Role:</span> <span className="font-semibold">{selectedUser.role}</span></div>
              <div><span className="text-[#475569]">Status:</span> <StatusBadge status={selectedUser.status} /></div>
              <div><span className="text-[#475569]">Name:</span> {selectedUser.fullName || '—'}</div>
              <div><span className="text-[#475569]">Org:</span> {selectedUser.organizationName || '—'}</div>
            </div>

            {hasPermission('users.notes') && (
              <form onSubmit={handleAddNote} className="space-y-2">
                <Field label="Add Internal Admin Note">
                  <textarea
                    rows={2}
                    value={noteText}
                    onChange={(e) => setNoteText(e.target.value)}
                    className="w-full rounded-md border border-slate-300 px-3 py-2 text-xs"
                    placeholder="Internal observation..."
                  />
                </Field>
                <button type="submit" className="px-3 py-1.5 bg-[#17365d] text-white text-xs font-medium rounded">
                  Save Note
                </button>
              </form>
            )}

            <div className="space-y-2">
              <h3 className="text-xs font-semibold uppercase tracking-wider text-[#475569] font-sans">Internal Notes</h3>
              {(selectedUser.notes || []).length === 0 ? (
                <p className="text-xs text-[#475569]">No internal notes recorded.</p>
              ) : (
                selectedUser.notes.map(n => (
                  <div key={n.id} className="p-2.5 rounded border border-[#e2e8f0] text-xs space-y-1">
                    <div className="text-[#475569]">{n.authorEmail}</div>
                    <div className="text-[#17212b]">{n.note}</div>
                  </div>
                ))
              )}
            </div>
          </div>
        )}
      </Drawer>

      <ConfirmWithReasonModal
        isOpen={Boolean(actionModal)}
        onClose={() => setActionModal(null)}
        onConfirm={handleConfirmAction}
        title={actionModal?.type === 'suspend' ? 'Suspend User Account' : 'Reactivate User Account'}
        description={actionModal?.type === 'suspend'
          ? `Suspending ${actionModal?.user?.email} will immediately revoke all active JWT sessions.`
          : `Reactivating ${actionModal?.user?.email} will allow login again.`}
        confirmLabel={actionModal?.type === 'suspend' ? 'Suspend Account' : 'Reactivate Account'}
        isDanger={actionModal?.type === 'suspend'}
        loading={actionLoading}
      />
    </div>
  );
};

export default AdminUsersPage;
