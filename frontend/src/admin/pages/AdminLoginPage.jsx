import React, { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ShieldCheck, Lock, Mail, Fingerprint, KeyRound, Camera } from 'lucide-react';
import api, { wakeBackend } from '../../api/client';
import { useAuth } from '../../context/AuthContext';
import { Alert } from '../../components/common/Alert';
import { Field } from '../../components/common/Field';
import '../admin.css';

function b64UrlToBytes(b64url) {
  const pad = '='.repeat((4 - (b64url.length % 4)) % 4);
  const base64 = (b64url + pad).replace(/-/g, '+').replace(/_/g, '/');
  const bin = atob(base64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i += 1) bytes[i] = bin.charCodeAt(i);
  return bytes;
}

function bytesToB64Url(buffer) {
  const bytes = buffer instanceof Uint8Array ? buffer : new Uint8Array(buffer);
  let bin = '';
  for (let i = 0; i < bytes.byteLength; i += 1) bin += String.fromCharCode(bytes[i]);
  return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

export const AdminLoginPage = () => {
  const [step, setStep] = useState('PASSWORD'); // PASSWORD | WEBAUTHN | WEBAUTHN_ENROLL | RECOVERY | FACE
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [recoveryCode, setRecoveryCode] = useState('');
  const [preAuthToken, setPreAuthToken] = useState(null);
  const [faceEnabled, setFaceEnabled] = useState(false);
  const [faceChallenge, setFaceChallenge] = useState(null);
  const [error, setError] = useState(null);
  const [submitting, setSubmitting] = useState(false);

  const videoRef = useRef(null);
  const streamRef = useRef(null);
  const { setAdminAuthenticated } = useAuth();
  const navigate = useNavigate();

  useEffect(() => {
    api.get('/admin/auth/csrf').catch(() => {});
    return () => {
      if (streamRef.current) {
        streamRef.current.getTracks().forEach(t => t.stop());
      }
    };
  }, []);

  const preAuthHeaders = (tokenOverride) => ({
    headers: { 'X-Admin-PreAuth': tokenOverride || preAuthToken },
  });

  const handlePasswordSubmit = async (e) => {
    e.preventDefault();
    setError(null);
    if (!email || !password) {
      setError('Email and password are required.');
      return;
    }

    try {
      setSubmitting(true);
      await wakeBackend();
      const res = await api.post('/admin/auth/login', {
        email: email.trim(),
        password,
      });
      setPreAuthToken(res.data.preAuthToken);
      setFaceEnabled(Boolean(res.data.faceVerificationEnabled));
      setStep(res.data.nextStep || 'WEBAUTHN');
    } catch (err) {
      setError(err.response?.data?.message || 'Authentication failed.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleWebAuthnAuth = async () => {
    setError(null);
    if (!window.PublicKeyCredential) {
      setError('WebAuthn passkeys are not supported in this browser.');
      return;
    }
    try {
      setSubmitting(true);
      const optRes = await api.post('/admin/auth/webauthn/options', {}, preAuthHeaders());
      const opts = optRes.data;
      const publicKey = {
        challenge: b64UrlToBytes(opts.challenge),
        rpId: opts.rpId,
        timeout: opts.timeout || 60000,
        userVerification: 'required',
        allowCredentials: (opts.allowCredentials || []).map(c => ({
          type: 'public-key',
          id: b64UrlToBytes(c.id),
        })),
      };
      const credential = await navigator.credentials.get({ publicKey });
      const verifyRes = await api.post('/admin/auth/webauthn/verify', {
        credentialId: credential.id,
        clientDataJSON: bytesToB64Url(credential.response.clientDataJSON),
        authenticatorData: bytesToB64Url(credential.response.authenticatorData),
        signature: bytesToB64Url(credential.response.signature),
      }, preAuthHeaders());

      handlePostSecondFactor(verifyRes.data);
    } catch (err) {
      setError(err.response?.data?.message || err.message || 'Passkey verification failed.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleWebAuthnEnroll = async () => {
    setError(null);
    if (!window.PublicKeyCredential) {
      setError('WebAuthn passkeys are not supported in this browser.');
      return;
    }
    try {
      setSubmitting(true);
      const optRes = await api.post('/admin/auth/webauthn/register/options', {}, preAuthHeaders());
      const opts = optRes.data;
      const publicKey = {
        rp: opts.rp,
        user: {
          id: b64UrlToBytes(opts.user.id),
          name: opts.user.name,
          displayName: opts.user.displayName,
        },
        challenge: b64UrlToBytes(opts.challenge),
        pubKeyCredParams: opts.pubKeyCredParams,
        timeout: opts.timeout || 60000,
        authenticatorSelection: opts.authenticatorSelection,
        attestation: 'none',
        excludeCredentials: (opts.excludeCredentials || []).map(c => ({
          type: 'public-key',
          id: b64UrlToBytes(c.id),
        })),
      };
      const credential = await navigator.credentials.create({ publicKey });
      const authData = credential.response.getAuthenticatorData();
      const spki = credential.response.getPublicKey();
      const coseAlg = credential.response.getPublicKeyAlgorithm();

      const verifyRes = await api.post('/admin/auth/webauthn/register/verify', {
        credentialId: credential.id,
        clientDataJSON: bytesToB64Url(credential.response.clientDataJSON),
        authenticatorData: bytesToB64Url(authData),
        publicKeySpki: bytesToB64Url(spki),
        coseAlg,
        label: 'Owner Passkey',
      }, preAuthHeaders());

      handlePostSecondFactor(verifyRes.data);
    } catch (err) {
      setError(err.response?.data?.message || err.message || 'Passkey enrollment failed.');
    } finally {
      setSubmitting(false);
    }
  };

  const handleRecoverySubmit = async (e) => {
    e.preventDefault();
    setError(null);
    try {
      setSubmitting(true);
      const res = await api.post('/admin/auth/recovery', {
        recoveryCode: recoveryCode.trim(),
      }, preAuthHeaders());
      handlePostSecondFactor(res.data);
    } catch (err) {
      setError(err.response?.data?.message || 'Verification failed.');
    } finally {
      setSubmitting(false);
    }
  };

  const handlePostSecondFactor = async (data) => {
    if (data.authenticated) {
      setAdminAuthenticated({ email: data.email || email.trim(), amr: data.amr });
      navigate('/admin', { replace: true });
      return;
    }
    if (data.nextStep === 'FACE' && faceEnabled) {
      const nextToken = data.preAuthToken;
      setPreAuthToken(nextToken);
      setStep('FACE');
      await startFaceChallenge(nextToken);
    }
  };

  const startFaceChallenge = async (tokenOverride) => {
    try {
      const chRes = await api.post('/admin/auth/face/challenge', {}, preAuthHeaders(tokenOverride));
      setFaceChallenge(chRes.data);
      const stream = await navigator.mediaDevices.getUserMedia({ video: true });
      streamRef.current = stream;
      if (videoRef.current) {
        videoRef.current.srcObject = stream;
      }
    } catch {
      setError('Verification failed');
    }
  };

  const handleFaceVerify = async () => {
    if (!videoRef.current || !faceChallenge) return;
    setError(null);
    try {
      setSubmitting(true);
      const canvas = document.createElement('canvas');
      canvas.width = videoRef.current.videoWidth || 320;
      canvas.height = videoRef.current.videoHeight || 240;
      const ctx = canvas.getContext('2d');
      ctx.drawImage(videoRef.current, 0, 0, canvas.width, canvas.height);
      const frame = canvas.toDataURL('image/jpeg', 0.85);

      const res = await api.post('/admin/auth/face/verify', {
        nonce: faceChallenge.nonce,
        framesBase64: [frame],
      }, preAuthHeaders());

      if (streamRef.current) {
        streamRef.current.getTracks().forEach(t => t.stop());
      }
      if (res.data.authenticated) {
        setAdminAuthenticated({ email: res.data.email || email.trim(), amr: res.data.amr });
        navigate('/admin', { replace: true });
      }
    } catch {
      setError('Verification failed');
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
        <p className="mt-1 text-xs text-[#475569]">Restricted Owner Administrator Access</p>
      </div>

      <div className="mt-6 sm:mx-auto sm:w-full sm:max-w-md">
        <div className="admin-card p-6 sm:p-8 space-y-5 shadow-sm">
          <Alert type="error" message={error} onClose={() => setError(null)} />

          {step === 'PASSWORD' && (
            <form onSubmit={handlePasswordSubmit} className="space-y-4">
              <Field label="Owner Administrator Email" required>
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

              <button
                type="submit"
                disabled={submitting}
                className="w-full py-2.5 px-4 rounded-md bg-[#111827] hover:bg-[#1f2937] text-white text-sm font-semibold disabled:opacity-50"
              >
                {submitting ? 'Verifying...' : 'Continue to Passkey Verification'}
              </button>
            </form>
          )}

          {step === 'WEBAUTHN_ENROLL' && (
            <div className="space-y-4 text-center">
              <Fingerprint className="w-10 h-10 text-sky-600 mx-auto" aria-hidden="true" />
              <h2 className="text-base font-semibold text-slate-900">Enroll Your Owner Passkey</h2>
              <p className="text-xs text-slate-600">
                A hardware or platform passkey with user verification is required before accessing the Control Room.
              </p>
              <button
                type="button"
                onClick={handleWebAuthnEnroll}
                disabled={submitting}
                className="w-full py-2.5 px-4 rounded-md bg-[#111827] hover:bg-[#1f2937] text-white text-sm font-semibold disabled:opacity-50"
              >
                {submitting ? 'Waiting for passkey...' : 'Register Passkey & Sign In'}
              </button>
            </div>
          )}

          {step === 'WEBAUTHN' && (
            <div className="space-y-4 text-center">
              <Fingerprint className="w-10 h-10 text-sky-600 mx-auto" aria-hidden="true" />
              <h2 className="text-base font-semibold text-slate-900">Passkey Verification Required</h2>
              <p className="text-xs text-slate-600">
                Confirm your identity with your enrolled passkey (PIN / biometric user verification required).
              </p>
              <button
                type="button"
                onClick={handleWebAuthnAuth}
                disabled={submitting}
                className="w-full py-2.5 px-4 rounded-md bg-[#111827] hover:bg-[#1f2937] text-white text-sm font-semibold disabled:opacity-50"
              >
                {submitting ? 'Verifying Passkey...' : 'Verify with Passkey'}
              </button>
              <button
                type="button"
                onClick={() => setStep('RECOVERY')}
                className="text-xs text-slate-500 hover:text-slate-800 underline"
              >
                Use offline recovery code
              </button>
            </div>
          )}

          {step === 'RECOVERY' && (
            <form onSubmit={handleRecoverySubmit} className="space-y-4">
              <Field label="Single-Use Recovery Code" required>
                <div className="relative">
                  <KeyRound className="w-4 h-4 text-slate-400 absolute left-3 top-2.5" aria-hidden="true" />
                  <input
                    type="text"
                    required
                    value={recoveryCode}
                    onChange={e => setRecoveryCode(e.target.value)}
                    className="w-full pl-9 pr-3 py-2 text-sm font-mono border border-[#e2e8f0] rounded-md"
                    placeholder="XXXX-XXXX"
                  />
                </div>
              </Field>
              <button
                type="submit"
                disabled={submitting}
                className="w-full py-2.5 px-4 rounded-md bg-[#111827] hover:bg-[#1f2937] text-white text-sm font-semibold disabled:opacity-50"
              >
                {submitting ? 'Verifying...' : 'Verify Recovery Code'}
              </button>
              <button
                type="button"
                onClick={() => setStep('WEBAUTHN')}
                className="w-full text-xs text-slate-500 hover:text-slate-800 underline"
              >
                Back to passkey verification
              </button>
            </form>
          )}

          {step === 'FACE' && faceEnabled && (
            <div className="space-y-4 text-center">
              <Camera className="w-8 h-8 text-sky-600 mx-auto" aria-hidden="true" />
              <h2 className="text-base font-semibold text-slate-900">Live Face Verification</h2>
              {faceChallenge && (
                <p className="text-xs font-medium text-slate-700">
                  Challenge: <span className="font-mono">{faceChallenge.challengePrompt}</span>
                </p>
              )}
              <video ref={videoRef} autoPlay playsInline muted className="w-full rounded-md border border-slate-200 bg-black" />
              <button
                type="button"
                onClick={handleFaceVerify}
                disabled={submitting}
                className="w-full py-2.5 px-4 rounded-md bg-[#111827] hover:bg-[#1f2937] text-white text-sm font-semibold disabled:opacity-50"
              >
                {submitting ? 'Verifying...' : 'Capture & Complete Verification'}
              </button>
            </div>
          )}
        </div>
      </div>
    </div>
  );
};

export default AdminLoginPage;
