import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ShieldCheck, Lock, Mail, KeyRound } from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import { Alert } from '../../components/common/Alert';
import { Field } from '../../components/common/Field';
import '../admin.css';

export const AdminLoginPage = () => {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [totpCode, setTotpCode] = useState('');
  const [mfaPrompted, setMfaPrompted] = useState(false);
  const [error, setError] = useState(null);
  const [submitting, setSubmitting] = useState(false);

  const { login, logout } = useAuth();
  const navigate = useNavigate();

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError(null);
    if (!email || !password) {
      setError('Email and password are required.');
      return;
    }

    try {
      setSubmitting(true);
      const user = await login(email.trim(), password, totpCode.trim() || undefined);
      if ((user?.role || '').toUpperCase() !== 'ADMIN') {
        logout();
        setError('This login is restricted to authorized platform administrators.');
        return;
      }
      navigate('/admin', { replace: true });
    } catch (err) {
      const msg = err.response?.data?.message || 'Authentication failed.';
      if (msg.toLowerCase().includes('mfa')) {
        setMfaPrompted(true);
      }
      setError(msg);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="admin-shell min-h-screen flex flex-col justify-center py-12 px-4 sm:px-6 lg:px-8">
      <div className="sm:mx-auto sm:w-full sm:max-w-md text-center">
        <div className="w-12 h-12 rounded-xl bg-[#111827] flex items-center justify-center text-sky-400 mx-auto mb-3 shadow-sm">
          <ShieldCheck className="w-7 h-7" aria-hidden="true" />
        </div>
        <h1 className="text-2xl font-semibold text-[#17212b] font-sans">KASUMIO Control Room</h1>
        <p className="mt-1 text-xs text-[#475569]">Restricted Administrator Access</p>
      </div>

      <div className="mt-6 sm:mx-auto sm:w-full sm:max-w-md">
        <div className="admin-card p-6 sm:p-8 space-y-5 shadow-sm">
          <Alert type="error" message={error} onClose={() => setError(null)} />

          <form onSubmit={handleSubmit} className="space-y-4">
            <Field label="Administrator Email" required>
              <div className="relative">
                <Mail className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" aria-hidden="true" />
                <input
                  type="email"
                  required
                  autoComplete="username"
                  value={email}
                  onChange={e => setEmail(e.target.value)}
                  className="w-full pl-9 pr-3 py-2 text-sm border border-[#e2e8f0] rounded-md"
                  placeholder="owner@yourdomain.com"
                />
              </div>
            </Field>

            <Field label="Password" required>
              <div className="relative">
                <Lock className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" aria-hidden="true" />
                <input
                  type="password"
                  required
                  autoComplete="current-password"
                  value={password}
                  onChange={e => setPassword(e.target.value)}
                  className="w-full pl-9 pr-3 py-2 text-sm border border-[#e2e8f0] rounded-md"
                />
              </div>
            </Field>

            <Field
              label={mfaPrompted ? 'TOTP MFA / Recovery Code (Required)' : 'TOTP MFA Code (if enrolled)'}
              required={mfaPrompted}
              hint="6-digit authenticator code or one-time recovery code."
            >
              <div className="relative">
                <KeyRound className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" aria-hidden="true" />
                <input
                  type="text"
                  autoComplete="one-time-code"
                  value={totpCode}
                  onChange={e => setTotpCode(e.target.value)}
                  className="w-full pl-9 pr-3 py-2 text-sm font-mono border border-[#e2e8f0] rounded-md"
                  placeholder="123456"
                />
              </div>
            </Field>

            <button
              type="submit"
              disabled={submitting}
              className="w-full py-2.5 px-4 rounded-md bg-[#111827] hover:bg-[#1f2937] text-white text-sm font-semibold disabled:opacity-50"
            >
              {submitting ? 'Verifying...' : 'Sign in to Admin Portal'}
            </button>
          </form>
        </div>
      </div>
    </div>
  );
};

export default AdminLoginPage;
