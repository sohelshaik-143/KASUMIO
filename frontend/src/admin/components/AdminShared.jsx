import React, { useState, useEffect } from 'react';
import {
  CheckCircle2, AlertTriangle, XCircle, Clock, ShieldAlert,
  ChevronLeft, ChevronRight, ArrowUpDown, RefreshCw, X
} from 'lucide-react';
import { Modal } from '../../components/common/Modal';
import { Field } from '../../components/common/Field';
import { EmptyState } from '../../components/common/EmptyState';

export const StatusBadge = ({ status }) => {
  const s = String(status || 'UNKNOWN').toUpperCase();
  let Icon = Clock;
  let cls = 'bg-slate-100 text-slate-700 border-slate-300';

  if (['ACTIVE', 'VERIFIED', 'APPROVED', 'PUBLISHED', 'HEALTHY', 'RESOLVED', 'SUCCESS', 'NORMAL'].includes(s)) {
    Icon = CheckCircle2;
    cls = 'bg-emerald-50 text-[#15803d] border-emerald-200';
  } else if (['PENDING', 'SUBMITTED', 'UNDER_REVIEW', 'TRIAGED', 'INVESTIGATING', 'RETRYING', 'DEGRADED', 'MORE_INFO_REQUIRED', 'NEEDS_CHANGES', 'MINOR_ANOMALY'].includes(s)) {
    Icon = AlertTriangle;
    cls = 'bg-amber-50 text-[#b45309] border-amber-200';
  } else if (['SUSPENDED', 'REJECTED', 'ARCHIVED', 'UNAVAILABLE', 'DEAD_LETTER', 'FAILED', 'DISMISSED', 'STRONG_ANOMALY_PATTERN', 'TERMINATED_INTEGRITY_PENDING_REVIEW'].includes(s)) {
    Icon = XCircle;
    cls = 'bg-red-50 text-[#b91c1c] border-red-200';
  }

  return (
    <span className={`inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-xs font-semibold border ${cls}`}>
      <Icon className="w-3.5 h-3.5 shrink-0" aria-hidden="true" />
      <span>{s.replace(/_/g, ' ')}</span>
    </span>
  );
};

export const DataTable = ({
  columns,
  rows,
  loading,
  page = 0,
  totalPages = 1,
  totalElements = 0,
  onPageChange,
  sortBy,
  sortDir,
  onSort,
  emptyTitle = 'No records found',
  emptyDescription = 'Try adjusting your filters or search query.',
}) => {
  if (loading) {
    return (
      <div className="admin-card p-6 space-y-3" aria-busy="true">
        {[1, 2, 3, 4, 5].map(i => (
          <div key={i} className="h-10 bg-slate-100 rounded animate-pulse" />
        ))}
      </div>
    );
  }

  if (!rows || rows.length === 0) {
    return (
      <div className="admin-card p-8">
        <EmptyState title={emptyTitle} description={emptyDescription} />
      </div>
    );
  }

  return (
    <div className="admin-card overflow-hidden">
      <div className="overflow-x-auto">
        <table className="w-full admin-table">
          <thead>
            <tr>
              {columns.map(col => (
                <th key={col.key}>
                  {col.sortable && onSort ? (
                    <button
                      type="button"
                      onClick={() => onSort(col.key)}
                      className="inline-flex items-center gap-1 hover:text-[#17212b] focus-visible:outline-2"
                    >
                      <span>{col.label}</span>
                      <ArrowUpDown className="w-3.5 h-3.5" aria-hidden="true" />
                      {sortBy === col.key && <span className="sr-only">({sortDir})</span>}
                    </button>
                  ) : (
                    col.label
                  )}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row, idx) => (
              <tr key={row.id ?? idx} className="hover:bg-slate-50">
                {columns.map(col => (
                  <td key={col.key}>{col.render ? col.render(row) : row[col.key]}</td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {totalPages > 1 && onPageChange && (
        <div className="flex items-center justify-between px-4 py-3 border-t border-[#e2e8f0] bg-white text-xs text-[#475569]">
          <span>
            Page {page + 1} of {totalPages} ({totalElements} total)
          </span>
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={page <= 0}
              onClick={() => onPageChange(page - 1)}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded border border-[#e2e8f0] bg-white text-[#17212b] disabled:opacity-40"
            >
              <ChevronLeft className="w-3.5 h-3.5" aria-hidden="true" />
              Prev
            </button>
            <button
              type="button"
              disabled={page + 1 >= totalPages}
              onClick={() => onPageChange(page + 1)}
              className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded border border-[#e2e8f0] bg-white text-[#17212b] disabled:opacity-40"
            >
              Next
              <ChevronRight className="w-3.5 h-3.5" aria-hidden="true" />
            </button>
          </div>
        </div>
      )}
    </div>
  );
};

export const Drawer = ({ isOpen, onClose, title, children }) => {
  useEffect(() => {
    if (!isOpen) return;
    const onKey = (e) => { if (e.key === 'Escape') onClose(); };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [isOpen, onClose]);

  if (!isOpen) return null;
  return (
    <div className="fixed inset-0 z-50 flex justify-end bg-slate-900/40" role="dialog" aria-modal="true" aria-label={title}>
      <div className="w-full max-w-xl bg-white h-full shadow-xl flex flex-col border-l border-[#e2e8f0]">
        <div className="flex items-center justify-between px-5 py-4 border-b border-[#e2e8f0]">
          <h2 className="text-base font-semibold text-[#17212b] font-sans">{title}</h2>
          <button type="button" onClick={onClose} aria-label="Close panel" className="p-1.5 rounded hover:bg-slate-100 text-[#475569]">
            <X className="w-4 h-4" />
          </button>
        </div>
        <div className="flex-1 overflow-y-auto p-5">{children}</div>
      </div>
    </div>
  );
};

export const ConfirmWithReasonModal = ({
  isOpen,
  onClose,
  onConfirm,
  title,
  description,
  confirmLabel = 'Confirm',
  isDanger = false,
  loading = false,
}) => {
  const [reason, setReason] = useState('');
  const [error, setError] = useState('');

  useEffect(() => {
    if (isOpen) {
      setReason('');
      setError('');
    }
  }, [isOpen]);

  const handleSubmit = (e) => {
    e.preventDefault();
    if (reason.trim().length < 10) {
      setError('Please enter a reason of at least 10 characters.');
      return;
    }
    onConfirm(reason.trim());
  };

  return (
    <Modal isOpen={isOpen} onClose={onClose} title={title} description={description} maxWidth="max-w-lg">
      <form onSubmit={handleSubmit} className="space-y-4">
        <Field label="Administrative Reason" required error={error} hint="Recorded permanently in the append-only audit log.">
          <textarea
            rows={3}
            value={reason}
            onChange={(e) => { setReason(e.target.value); setError(''); }}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm text-[#17212b] focus:border-[#2563eb] focus:outline-none"
            placeholder="Describe why this action is being taken..."
          />
        </Field>
        <div className="flex justify-end gap-2 pt-2 border-t border-slate-100">
          <button type="button" onClick={onClose} disabled={loading} className="px-4 py-2 text-sm rounded-md border border-slate-300 text-[#17212b] hover:bg-slate-50">
            Cancel
          </button>
          <button
            type="submit"
            disabled={loading}
            className={`px-4 py-2 text-sm font-medium text-white rounded-md disabled:opacity-50 ${
              isDanger ? 'bg-[#b91c1c] hover:bg-red-800' : 'bg-[#2563eb] hover:bg-blue-700'
            }`}
          >
            {loading ? 'Processing...' : confirmLabel}
          </button>
        </div>
      </form>
    </Modal>
  );
};

export const Toast = ({ message, type = 'success', onDismiss }) => {
  if (!message) return null;
  const cls = type === 'error'
    ? 'bg-red-50 border-red-200 text-[#b91c1c]'
    : 'bg-emerald-50 border-emerald-200 text-[#15803d]';
  return (
    <div role="status" className={`flex items-center justify-between px-4 py-3 rounded-md border text-sm font-medium ${cls}`}>
      <span>{message}</span>
      <button type="button" onClick={onDismiss} aria-label="Dismiss message" className="ml-4 p-1 rounded hover:bg-black/5">
        <X className="w-4 h-4" />
      </button>
    </div>
  );
};

export const ErrorState = ({ message, onRetry }) => (
  <div className="admin-card p-6 border-red-200 bg-red-50/40 flex items-center justify-between gap-4">
    <div className="flex items-center gap-3 text-[#b91c1c]">
      <ShieldAlert className="w-5 h-5 shrink-0" aria-hidden="true" />
      <p className="text-sm font-medium">{message || 'Failed to load data.'}</p>
    </div>
    {onRetry && (
      <button type="button" onClick={onRetry} className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-md bg-white border border-slate-300 text-xs font-semibold text-[#17212b] hover:bg-slate-50">
        <RefreshCw className="w-3.5 h-3.5" aria-hidden="true" />
        Retry
      </button>
    )}
  </div>
);

export const PermissionDenied = ({ permission }) => (
  <div className="admin-card p-8 text-center space-y-2">
    <ShieldAlert className="w-8 h-8 text-[#b91c1c] mx-auto" aria-hidden="true" />
    <h2 className="text-base font-semibold text-[#17212b] font-sans">Permission Required</h2>
    <p className="text-sm text-[#475569]">
      Your admin role does not include <code className="font-mono text-xs bg-slate-100 px-1.5 py-0.5 rounded">{permission}</code>.
    </p>
  </div>
);
