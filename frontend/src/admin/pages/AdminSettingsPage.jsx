import React, { useState, useEffect, useCallback } from 'react';
import { useOutletContext } from 'react-router-dom';
import { adminApi } from '../../api/adminApi';
import { ErrorState, PermissionDenied, Toast } from '../components/AdminShared';
import { Modal } from '../../components/common/Modal';
import { Field } from '../../components/common/Field';

export const AdminSettingsPage = () => {
  const { hasPermission } = useOutletContext();
  const [flags, setFlags] = useState([]);
  const [config, setConfig] = useState([]);
  const [roles, setRoles] = useState([]);
  const [allPermissions, setAllPermissions] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [toast, setToast] = useState(null);

  const [editModal, setEditModal] = useState(null); // { kind: 'flag'|'config', item, value }
  const [reason, setReason] = useState('');
  const [reauthCode, setReauthCode] = useState('');

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const promises = [];
      if (hasPermission('flags.manage') || hasPermission('settings.manage') || hasPermission('health.read')) {
        promises.push(adminApi.listFlags().then(setFlags));
      }
      if (hasPermission('settings.manage')) {
        promises.push(adminApi.listConfig().then(setConfig));
      }
      if (hasPermission('roles.manage')) {
        promises.push(adminApi.listRoles().then(r => {
          setRoles(r.roles || []);
          setAllPermissions(r.allPermissions || []);
        }));
      }
      await Promise.all(promises);
    } catch (err) {
      setError(err.response?.data?.message || 'Failed to load settings.');
    } finally {
      setLoading(false);
    }
  }, [hasPermission]);

  useEffect(() => {
    load();
  }, [load]);

  if (!hasPermission('flags.manage') && !hasPermission('settings.manage') && !hasPermission('roles.manage')) {
    return <PermissionDenied permission="flags.manage / settings.manage" />;
  }

  const handleSave = async (e) => {
    e.preventDefault();
    if (!editModal) return;
    try {
      let reauthToken = null;
      if (reauthCode.trim()) {
        const r = await adminApi.reauth(reauthCode.trim());
        reauthToken = r.reauthToken;
      }
      if (editModal.kind === 'flag') {
        await adminApi.updateFlag(editModal.item.flagKey, { enabled: editModal.value, reason: reason.trim() }, reauthToken);
      } else if (editModal.kind === 'role') {
        await adminApi.updateRolePermissions(editModal.item.name, { permissions: editModal.value, reason: reason.trim() }, reauthToken);
      } else {
        await adminApi.updateConfig(editModal.item.settingKey, { settingValue: editModal.value, reason: reason.trim() }, reauthToken);
      }
      setEditModal(null);
      setToast({ type: 'success', message: 'Setting updated and audited.' });
      await load();
    } catch (err) {
      setToast({ type: 'error', message: err.response?.data?.message || 'Update failed.' });
    }
  };

  if (loading) return <div className="admin-card h-48 animate-pulse bg-slate-100" />;
  if (error) return <ErrorState message={error} onRetry={load} />;

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-xl font-semibold text-[#17212b] font-sans">Platform Settings & RBAC</h1>
        <p className="text-xs text-[#475569]">Feature flags, platform configuration, and role-permission matrix.</p>
      </div>

      {toast && <Toast message={toast.message} type={toast.type} onDismiss={() => setToast(null)} />}

      <div className="admin-card p-5 space-y-3">
        <h2 className="text-sm font-semibold font-sans">Feature Flags</h2>
        <div className="divide-y divide-[#e2e8f0]">
          {flags.map(f => (
            <div key={f.flagKey} className="py-3 flex items-center justify-between gap-4 text-xs">
              <div>
                <div className="font-mono font-semibold text-[#17212b]">{f.flagKey}</div>
                <div className="text-[#475569]">{f.description}</div>
              </div>
              {hasPermission('flags.manage') && (
                <button
                  type="button"
                  onClick={() => { setEditModal({ kind: 'flag', item: f, value: !f.enabled }); setReason(''); setReauthCode(''); }}
                  className={`px-3 py-1.5 rounded font-semibold border ${
                    f.enabled ? 'bg-emerald-50 text-[#15803d] border-emerald-200' : 'bg-slate-100 text-[#475569] border-slate-300'
                  }`}
                >
                  {f.enabled ? 'Enabled' : 'Disabled'}
                </button>
              )}
            </div>
          ))}
        </div>
      </div>

      {hasPermission('settings.manage') && (
        <div className="admin-card p-5 space-y-3">
          <h2 className="text-sm font-semibold font-sans">Platform Configuration</h2>
          <div className="divide-y divide-[#e2e8f0]">
            {config.map(s => (
              <div key={s.settingKey} className="py-3 flex items-center justify-between gap-4 text-xs">
                <div>
                  <div className="font-mono font-semibold text-[#17212b]">{s.settingKey}</div>
                  <div className="text-[#475569]">{s.description}</div>
                </div>
                <div className="flex items-center gap-3">
                  <code className="font-mono bg-slate-100 px-2 py-1 rounded">{s.settingValue}</code>
                  <button
                    type="button"
                    onClick={() => { setEditModal({ kind: 'config', item: s, value: s.settingValue }); setReason(''); setReauthCode(''); }}
                    className="text-[#2563eb] font-semibold hover:underline"
                  >
                    Edit
                  </button>
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {hasPermission('roles.manage') && (
        <div className="admin-card p-5 space-y-3">
          <h2 className="text-sm font-semibold font-sans">Admin Roles & Permissions Matrix</h2>
          <div className="space-y-3">
            {roles.map(r => (
              <div key={r.name} className="p-3 rounded border border-[#e2e8f0] text-xs space-y-1.5">
                <div className="flex items-center justify-between gap-2">
                  <div className="font-mono font-semibold text-[#17365d]">{r.name}</div>
                  <button
                    type="button"
                    onClick={() => { setEditModal({ kind: 'role', item: r, value: [...r.permissions] }); setReason(''); setReauthCode(''); }}
                    className="text-[#2563eb] font-semibold hover:underline"
                  >
                    Edit Permissions
                  </button>
                </div>
                <div className="text-[#475569]">{r.description}</div>
                <div className="flex flex-wrap gap-1.5 pt-1">
                  {r.permissions.map(p => (
                    <span key={p} className="px-2 py-0.5 rounded bg-slate-100 font-mono text-xs text-[#17212b]">{p}</span>
                  ))}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      <Modal isOpen={Boolean(editModal)} onClose={() => setEditModal(null)} title="Update Configuration">
        <form onSubmit={handleSave} className="space-y-3">
          {editModal?.kind === 'config' && (
            <Field label="Setting Value" required>
              <input type="text" required value={editModal.value} onChange={e => setEditModal({ ...editModal, value: e.target.value })} className="w-full rounded border border-slate-300 px-3 py-2 text-sm font-mono" />
            </Field>
          )}
          {editModal?.kind === 'flag' && (
            <p className="text-sm text-[#17212b]">
              Set <code className="font-mono">{editModal.item.flagKey}</code> to <strong>{editModal.value ? 'ENABLED' : 'DISABLED'}</strong>.
            </p>
          )}
          {editModal?.kind === 'role' && (
            <div className="space-y-2">
              <p className="text-xs font-semibold text-[#17212b]">Permissions for <code className="font-mono">{editModal.item.name}</code></p>
              <div className="grid grid-cols-2 gap-2 max-h-48 overflow-y-auto p-2 border border-slate-200 rounded">
                {allPermissions.map(perm => {
                  const checked = editModal.value.includes(perm);
                  return (
                    <label key={perm} className="flex items-center gap-2 text-xs font-mono cursor-pointer">
                      <input
                        type="checkbox"
                        checked={checked}
                        onChange={() => {
                          const next = checked
                            ? editModal.value.filter(p => p !== perm)
                            : [...editModal.value, perm];
                          setEditModal({ ...editModal, value: next });
                        }}
                      />
                      <span>{perm}</span>
                    </label>
                  );
                })}
              </div>
            </div>
          )}
          <Field label="Reason (min 10 chars)" required>
            <textarea rows={3} required minLength={10} value={reason} onChange={e => setReason(e.target.value)} className="w-full rounded border border-slate-300 px-3 py-2 text-sm" />
          </Field>
          <Field label="TOTP MFA Code (required if MFA enabled)">
            <input type="text" value={reauthCode} onChange={e => setReauthCode(e.target.value)} className="w-full rounded border border-slate-300 px-3 py-2 text-sm font-mono" placeholder="6-digit code" />
          </Field>
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setEditModal(null)} className="px-4 py-2 text-sm border border-slate-300 rounded">Cancel</button>
            <button type="submit" className="px-4 py-2 text-sm bg-[#2563eb] text-white rounded font-medium">Confirm Change</button>
          </div>
        </form>
      </Modal>
    </div>
  );
};

export default AdminSettingsPage;
