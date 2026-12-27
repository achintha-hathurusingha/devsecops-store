import { useEffect, useState, type FormEvent } from 'react';
import { ShieldAlert } from 'lucide-react';
import { api } from '../api/client';
import { useAuth } from '../context/AuthContext';
import type { PagedResponse, SellerReview, SellerStatus } from '../types';
import { humanize } from '../utils/format';

const TABS: SellerStatus[] = ['PENDING', 'APPROVED', 'REJECTED'];
const PAGE_SIZE = 20;

export function AdminSellersPage() {
  const { token, isAdmin, loading } = useAuth();
  const [status, setStatus] = useState<SellerStatus>('PENDING');
  const [page, setPage] = useState(0);
  const [result, setResult] = useState<PagedResponse<SellerReview> | null>(null);
  const [reloads, setReloads] = useState(0);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!token || !isAdmin) return;
    // A slow answer for a tab or page the admin already left must not replace the current one.
    let active = true;
    api
      .adminListSellers(token, { status, page, size: PAGE_SIZE })
      .then((loaded) => {
        if (!active) return;
        // Deciding the last application on a page leaves that page empty.
        if (loaded.items.length === 0 && page > 0) {
          setPage(page - 1);
        } else {
          setResult(loaded);
        }
      })
      .catch((err: unknown) => {
        if (active) setError(err instanceof Error ? err.message : 'Failed to load seller applications');
      });
    return () => {
      active = false;
    };
  }, [token, isAdmin, status, page, reloads]);

  if (loading) {
    return <p className="p-10 text-center text-sm text-slate-500">Loading...</p>;
  }

  if (!isAdmin || !token) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <ShieldAlert className="mx-auto h-12 w-12 text-amber-500" />
        <h1 className="mt-4 text-2xl font-bold text-slate-900">Administrator Access Required</h1>
        <p className="mt-2 text-sm text-slate-600">
          Sign in with an administrator account to review seller applications.
        </p>
      </div>
    );
  }

  const decide = async (action: () => Promise<SellerReview>) => {
    setError(null);
    setMessage(null);
    try {
      const decided = await action();
      setMessage(`${decided.profile.displayName} was ${decided.profile.status.toLowerCase()}.`);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to save the decision');
    }
    // Reload after a failure too, because another administrator may have decided first.
    setReloads((count) => count + 1);
  };

  const goTo = (nextStatus: SellerStatus, nextPage: number) => {
    if (nextStatus !== status) setResult(null);
    setStatus(nextStatus);
    setPage(nextPage);
    setReloads((count) => count + 1);
    setError(null);
    setMessage(null);
  };

  return (
    <div className="mx-auto max-w-4xl px-4 py-8 sm:px-6">
      <h1 className="text-2xl font-bold text-slate-900">Seller applications</h1>
      <p className="text-sm text-slate-500">Oldest first. Every decision is recorded in the audit log.</p>

      <div className="mt-6 flex gap-2">
        {TABS.map((tab) => (
          <button
            key={tab}
            type="button"
            aria-pressed={status === tab}
            onClick={() => goTo(tab, 0)}
            className={`rounded-lg px-3 py-2 text-sm font-medium ${
              status === tab ? 'bg-indigo-600 text-white' : 'bg-white text-slate-600 hover:bg-slate-100'
            }`}
          >
            {humanize(tab)}
          </button>
        ))}
      </div>

      {message && (
        <div role="status" className="mt-4 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-800">
          {message}
        </div>
      )}
      {error && (
        <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}

      {!result && !error && <p className="mt-6 text-sm text-slate-500">Loading applications...</p>}
      {result?.items.length === 0 && (
        <p className="mt-6 rounded-2xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
          No {status.toLowerCase()} applications.
        </p>
      )}
      <ul className="mt-6 space-y-4">
        {result?.items.map((review) => (
          <ApplicationCard
            key={review.profile.id}
            review={review}
            onApprove={() => decide(() => api.adminApproveSeller(token, review.profile.id))}
            onReject={(reason) => decide(() => api.adminRejectSeller(token, review.profile.id, reason))}
          />
        ))}
      </ul>

      {result && result.totalPages > 1 && (
        <div className="mt-6 flex items-center justify-between text-sm">
          <button type="button" disabled={!result.hasPrevious} onClick={() => goTo(status, result.page - 1)} className="font-semibold text-indigo-700 disabled:text-slate-300">
            Previous
          </button>
          <span className="text-slate-500">
            Page {result.page + 1} of {result.totalPages}
          </span>
          <button type="button" disabled={!result.hasNext} onClick={() => goTo(status, result.page + 1)} className="font-semibold text-indigo-700 disabled:text-slate-300">
            Next
          </button>
        </div>
      )}
    </div>
  );
}

interface ApplicationCardProps {
  review: SellerReview;
  onApprove: () => Promise<void>;
  onReject: (reason: string) => Promise<void>;
}

function ApplicationCard({ review, onApprove, onReject }: Readonly<ApplicationCardProps>) {
  const { profile } = review;
  const [reason, setReason] = useState('');
  const [busy, setBusy] = useState(false);

  const run = async (action: () => Promise<void>) => {
    setBusy(true);
    await action();
    setBusy(false);
  };

  const handleReject = (e: FormEvent) => {
    e.preventDefault();
    void run(() => onReject(reason));
  };

  return (
    <li className="rounded-2xl border border-slate-200 bg-white p-6">
      <h2 className="font-bold text-slate-900">{profile.displayName}</h2>
      <p className="text-xs text-slate-500">
        {review.applicantName} · {review.applicantEmail} · {humanize(profile.district)} · {profile.phone}
      </p>
      <p className="mt-3 whitespace-pre-line break-words text-sm text-slate-700">{profile.bio}</p>
      {profile.rejectionReason && (
        <p className="mt-3 break-words text-sm text-rose-700">Reason given: {profile.rejectionReason}</p>
      )}
      {profile.status === 'PENDING' && (
        <div className="mt-4 flex flex-wrap items-center gap-3 border-t border-slate-100 pt-4">
          <button
            type="button"
            disabled={busy}
            aria-label={`Approve ${profile.displayName}`}
            onClick={() => void run(onApprove)}
            className="rounded-xl bg-emerald-600 px-4 py-2 text-sm font-semibold text-white hover:bg-emerald-500 disabled:bg-emerald-300"
          >
            Approve
          </button>
          <form onSubmit={handleReject} className="flex flex-1 gap-2">
            <input
              required
              maxLength={300}
              aria-label={`Reason for rejecting ${profile.displayName}`}
              placeholder="Reason the applicant will see"
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              className="min-w-0 flex-1 rounded-xl border border-slate-200 px-3 py-2 text-sm"
            />
            <button
              type="submit"
              disabled={busy}
              aria-label={`Reject ${profile.displayName}`}
              className="rounded-xl border border-rose-200 px-4 py-2 text-sm font-semibold text-rose-700 hover:bg-rose-50 disabled:text-rose-300"
            >
              Reject
            </button>
          </form>
        </div>
      )}
    </li>
  );
}
