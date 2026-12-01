import React, { useState, useEffect, useCallback } from 'react';
import { Outlet, NavLink, useLocation, useNavigate } from 'react-router-dom';
import {
  LayoutDashboard, Users, Building2, Briefcase, ShieldAlert,
  ClipboardCheck, Activity, FileText, Settings, LogOut,
  Menu, X, ShieldCheck, PanelLeftClose, PanelLeftOpen
} from 'lucide-react';
import { adminApi } from '../api/adminApi';
import { useAuth } from '../context/AuthContext';
import { Modal } from '../components/common/Modal';
import { Field } from '../components/common/Field';
import { ErrorState, StatusBadge } from './components/AdminShared';
import './admin.css';

const NAV_ITEMS = [
  { to: '/admin', label: 'Overview', icon: LayoutDashboard, end: true, perm: null },
  { to: '/admin/users', label: 'Users', icon: Users, perm: 'users.read' },
  { to: '/admin/organizations', label: 'Org Verification', icon: Building2, perm: 'recruiters.verify' },
  { to: '/admin/opportunities', label: 'Opportunities', icon: Briefcase, perm: 'opportunities.moderate' },
  { to: '/admin/cases', label: 'Trust & Safety', icon: ShieldAlert, perm: 'cases.manage' },
  { to: '/admin/assessments', label: 'Assessments', icon: ClipboardCheck, perm: 'assessments.monitor' },
  { to: '/admin/health', label: 'Platform Health', icon: Activity, perm: 'health.read' },
  { to: '/admin/audit', label: 'Audit Log', icon: FileText, perm: 'audit.read' },
  { to: '/admin/settings', label: 'Settings', icon: Settings, perm: 'flags.manage' },
];

export const AdminLayout = () => {
  const { logout } = useAuth();
  const location = useLocation();
  const navigate = useNavigate();

  const [session, setSession] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [collapsed, setCollapsed] = useState(false);
  const [mobileOpen, setMobileOpen] = useState(false);

  // MFA Setup Modal
  const [mfaModalOpen, setMfaModalOpen] = useState(false);
  const [mfaSetup, setMfaSetup] = useState(null);
  const [mfaCode, setMfaCode] = useState('');
  const [recoveryCodes, setRecoveryCodes] = useState([]);
  const [mfaError, setMfaError] = useState('');

  // Change Password Modal
  const [pwModalOpen, setPwModalOpen] = useState(false);
  const [pwForm, setPwForm] = useState({ currentPassword: '', newPassword: '', totpCode: '' });
  const [pwError, setPwError] = useState('');
  const [pwSuccess, setPwSuccess] = useState('');

  const handleChangePassword = async (e) => {
    e.preventDefault();
    setPwError('');
    setPwSuccess('');
    try {
      await adminApi.changePassword({
        currentPassword: pwForm.currentPassword,
        newPassword: pwForm.newPassword,
        totpCode: pwForm.totpCode.trim() || undefined,
      });
      setPwSuccess('Password updated. Signing out so you can re-authenticate...');
      setTimeout(() => {
        logout();
        navigate('/admin/login');
      }, 1500);
    } catch (err) {
      setPwError(err.response?.data?.message || 'Failed to update password.');
    }
  };

  const loadSession = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const data = await adminApi.getSession();
      setSession(data);
    } catch (err) {
      setError(err.response?.data?.message || 'Unable to load admin session.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadSession();
  }, [loadSession]);

  const hasPermission = useCallback((perm) => {
    if (!perm) return true;
    return session?.permissions?.includes(perm) || false;
  }, [session]);

  const handleStartMfa = async () => {
    setMfaError('');
    setRecoveryCodes([]);
    setMfaCode('');
    try {
      const res = await adminApi.initiateMfaSetup();
      setMfaSetup(res);
      setMfaModalOpen(true);
    } catch (err) {
      setMfaError(err.response?.data?.message || 'Failed to initiate MFA setup.');
    }
  };

  const handleConfirmMfa = async (e) => {
    e.preventDefault();
    setMfaError('');
    try {
      const res = await adminApi.confirmMfaSetup(mfaCode.trim());
      setRecoveryCodes(res.recoveryCodes || []);
      await loadSession();
    } catch (err) {
      setMfaError(err.response?.data?.message || 'Invalid verification code.');
    }
  };

  const segments = location.pathname.split('/').filter(Boolean);

  if (loading) {
    return (
      <div className="admin-shell min-h-screen flex items-center justify-center">
        <div className="h-8 w-8 animate-spin rounded-full border-2 border-[#17365d] border-t-transparent" />
      </div>
    );
  }

  if (error) {
    return (
      <div className="admin-shell min-h-screen p-8 max-w-2xl mx-auto">
        <ErrorState message={error} onRetry={loadSession} />
      </div>
    );
  }

  const visibleNav = NAV_ITEMS.filter(item => hasPermission(item.perm));

  return (
    <div className="admin-shell min-h-screen flex">
      {/* Desktop & Mobile Sidebar */}
      <aside
        className={`fixed inset-y-0 left-0 z-40 flex flex-col bg-[#111827] text-slate-100 transition-all duration-150 ${
          collapsed ? 'lg:w-16' : 'lg:w-60'
        } ${mobileOpen ? 'w-60 translate-x-0' : '-translate-x-full lg:translate-x-0'}`}
        aria-label="Admin Navigation"
      >
        <div className="h-14 px-4 flex items-center justify-between border-b border-[#1f2937]">
          {!collapsed && (
            <span className="font-semibold tracking-tight text-sm text-white">
              KASUMIO <span className="text-sky-400 font-mono text-xs">ADMIN</span>
            </span>
          )}
          <button
            type="button"
            onClick={() => setCollapsed(!collapsed)}
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
            className="hidden lg:inline-flex p-1.5 rounded hover:bg-[#1f2937] text-slate-300"
          >
            {collapsed ? <PanelLeftOpen className="w-4 h-4" /> : <PanelLeftClose className="w-4 h-4" />}
          </button>
          <button
            type="button"
            onClick={() => setMobileOpen(false)}
            aria-label="Close navigation"
            className="lg:hidden p-1.5 rounded hover:bg-[#1f2937] text-slate-300"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <nav className="flex-1 py-3 px-2 space-y-1 overflow-y-auto">
          {visibleNav.map(item => {
            const Icon = item.icon;
            return (
              <NavLink
                key={item.to}
                to={item.to}
                end={item.end}
                onClick={() => setMobileOpen(false)}
                className={({ isActive }) =>
                  `flex items-center gap-3 px-3 py-2 rounded-md text-xs font-medium transition-colors ${
                    isActive
                      ? 'bg-[#2563eb] text-white'
                      : 'text-slate-300 hover:bg-[#1f2937] hover:text-white'
                  }`
                }
              >
                <Icon className="w-4 h-4 shrink-0" aria-hidden="true" />
                {!collapsed && <span>{item.label}</span>}
              </NavLink>
            );
          })}
        </nav>

        <div className="p-3 border-t border-[#1f2937] space-y-2">
          {!collapsed && session && (
            <div className="px-2 py-1.5 rounded bg-[#1f2937] text-xs">
              <div className="font-medium text-white truncate">{session.email}</div>
              <div className="text-slate-400 font-mono text-xs">{session.roleName}</div>
            </div>
          )}
          <button
            type="button"
            onClick={() => { setPwError(''); setPwSuccess(''); setPwForm({ currentPassword: '', newPassword: '', totpCode: '' }); setPwModalOpen(true); }}
            className="w-full flex items-center gap-2.5 px-3 py-2 rounded-md text-xs font-medium text-slate-300 hover:bg-[#1f2937] hover:text-white"
          >
            <ShieldCheck className="w-4 h-4 shrink-0" aria-hidden="true" />
            {!collapsed && <span>Change Password</span>}
          </button>
          <button
            type="button"
            onClick={() => { logout(); navigate('/admin/login'); }}
            className="w-full flex items-center gap-2.5 px-3 py-2 rounded-md text-xs font-medium text-slate-300 hover:bg-[#1f2937] hover:text-white"
          >
            <LogOut className="w-4 h-4 shrink-0" aria-hidden="true" />
            {!collapsed && <span>Sign Out</span>}
          </button>
        </div>
      </aside>

      {/* Main Content */}
      <div className={`flex-1 flex flex-col min-w-0 transition-all duration-150 ${collapsed ? 'lg:pl-16' : 'lg:pl-60'}`}>
        <header className="h-14 bg-white border-b border-[#e2e8f0] px-4 lg:px-6 flex items-center justify-between gap-4">
          <div className="flex items-center gap-3">
            <button
              type="button"
              onClick={() => setMobileOpen(true)}
              aria-label="Open navigation"
              className="lg:hidden p-1.5 rounded border border-[#e2e8f0] text-[#17212b]"
            >
              <Menu className="w-4 h-4" />
            </button>
            <nav aria-label="Breadcrumb" className="flex items-center gap-1.5 text-xs text-[#475569]">
              {segments.map((seg, i) => (
                <React.Fragment key={seg}>
                  {i > 0 && <span>/</span>}
                  <span className={i === segments.length - 1 ? 'font-semibold text-[#17212b] capitalize' : 'capitalize'}>
                    {seg}
                  </span>
                </React.Fragment>
              ))}
            </nav>
          </div>

          <div className="flex items-center gap-3">
            {session?.mfaEnabled ? (
              <span className="inline-flex items-center gap-1.5 text-xs font-medium text-[#15803d] bg-emerald-50 border border-emerald-200 px-2.5 py-1 rounded-full">
                <ShieldCheck className="w-3.5 h-3.5" aria-hidden="true" />
                MFA Active
              </span>
            ) : (
              <button
                type="button"
                onClick={handleStartMfa}
                className="inline-flex items-center gap-1.5 text-xs font-semibold text-[#b45309] bg-amber-50 border border-amber-200 px-2.5 py-1 rounded-full hover:bg-amber-100"
              >
                Enable TOTP MFA
              </button>
            )}
          </div>
        </header>

        <main className="flex-1 p-4 lg:p-6 max-w-[1440px] w-full mx-auto">
          <Outlet context={{ session, hasPermission, reloadSession: loadSession }} />
        </main>
      </div>

      {/* TOTP MFA Setup Modal */}
      <Modal
        isOpen={mfaModalOpen}
        onClose={() => setMfaModalOpen(false)}
        title="Configure TOTP Multi-Factor Authentication"
        description="Scan or enter this secret in your authenticator app, then enter the 6-digit code."
      >
        {recoveryCodes.length > 0 ? (
          <div className="space-y-4">
            <p className="text-sm text-[#15803d] font-medium">MFA is now enabled. Save these one-time recovery codes securely:</p>
            <div className="grid grid-cols-2 gap-2 p-3 bg-slate-50 border border-slate-200 rounded font-mono text-xs">
              {recoveryCodes.map(c => <div key={c}>{c}</div>)}
            </div>
            <div className="flex justify-end">
              <button type="button" onClick={() => setMfaModalOpen(false)} className="px-4 py-2 bg-[#2563eb] text-white text-sm rounded-md">
                Done
              </button>
            </div>
          </div>
        ) : (
          <form onSubmit={handleConfirmMfa} className="space-y-4">
            {mfaSetup && (
              <div className="p-3 bg-slate-50 border border-slate-200 rounded space-y-1 text-xs">
                <div className="font-semibold text-[#17212b]">TOTP Secret (Base32):</div>
                <code className="block font-mono text-sm break-all text-[#17365d]">{mfaSetup.secret}</code>
              </div>
            )}
            <Field label="6-Digit Verification Code" required error={mfaError}>
              <input
                type="text"
                inputMode="numeric"
                maxLength={6}
                value={mfaCode}
                onChange={(e) => setMfaCode(e.target.value)}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm font-mono"
                placeholder="123456"
              />
            </Field>
            <div className="flex justify-end gap-2">
              <button type="button" onClick={() => setMfaModalOpen(false)} className="px-4 py-2 text-sm border border-slate-300 rounded-md">
                Cancel
              </button>
              <button type="submit" className="px-4 py-2 text-sm font-medium bg-[#2563eb] text-white rounded-md">
                Verify & Enable
              </button>
            </div>
          </form>
        )}
      </Modal>

      {/* Self-Service Admin Password Change Modal */}
      <Modal
        isOpen={pwModalOpen}
        onClose={() => setPwModalOpen(false)}
        title="Change Administrator Password"
        description="Minimum 12 characters with uppercase, lowercase, and a number or symbol. Revokes all active sessions."
      >
        <form onSubmit={handleChangePassword} className="space-y-3">
          {pwError && <p className="text-xs text-[#b91c1c] font-medium">{pwError}</p>}
          {pwSuccess && <p className="text-xs text-[#15803d] font-medium">{pwSuccess}</p>}
          <Field label="Current Password" required>
            <input type="password" required value={pwForm.currentPassword} onChange={e => setPwForm({ ...pwForm, currentPassword: e.target.value })} className="w-full rounded border border-slate-300 px-3 py-2 text-sm" />
          </Field>
          <Field label="New Password" required>
            <input type="password" required minLength={12} value={pwForm.newPassword} onChange={e => setPwForm({ ...pwForm, newPassword: e.target.value })} className="w-full rounded border border-slate-300 px-3 py-2 text-sm" />
          </Field>
          {session?.mfaEnabled && (
            <Field label="TOTP MFA Code" required>
              <input type="text" required value={pwForm.totpCode} onChange={e => setPwForm({ ...pwForm, totpCode: e.target.value })} className="w-full rounded border border-slate-300 px-3 py-2 text-sm font-mono" placeholder="123456" />
            </Field>
          )}
          <div className="flex justify-end gap-2 pt-2">
            <button type="button" onClick={() => setPwModalOpen(false)} className="px-4 py-2 text-sm border border-slate-300 rounded">Cancel</button>
            <button type="submit" className="px-4 py-2 text-sm bg-[#111827] text-white rounded font-medium">Update Password</button>
          </div>
        </form>
      </Modal>
    </div>
  );
};

export default AdminLayout;
