import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ShieldAlert } from 'lucide-react';
import { api } from '../api/client';
import { useAuth } from '../context/AuthContext';
import type { TrialBalance } from '../types';
import { formatLkr } from '../utils/format';

export function AdminLedgerPage() {
  const { token, isAdmin, loading } = useAuth();
  const [books, setBooks] = useState<TrialBalance | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!token || !isAdmin) return;
    let active = true;
    api
      .adminGetLedger(token)
      .then((loaded) => {
        if (active) setBooks(loaded);
      })
      .catch((err: unknown) => {
        if (active) setError(err instanceof Error ? err.message : 'Failed to load the ledger');
      });
    return () => {
      active = false;
    };
  }, [token, isAdmin]);

  if (loading) return <p className="p-10 text-center text-ink-600">Loading...</p>;
  if (!isAdmin) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <ShieldAlert aria-hidden="true" strokeWidth={1.5} className="mx-auto h-12 w-12 text-amber-600" />
        <h1 className="mt-4 text-3xl font-bold tracking-tight text-ink-900">Administrators only</h1>
      </div>
    );
  }
  return (
    <div className="mx-auto max-w-3xl px-4 py-6 sm:px-6 sm:py-8">
      <Link to="/admin" className="inline-block py-2 font-semibold text-brand-700 underline underline-offset-4">
        Back to admin
      </Link>
      <h1 className="mt-1 text-2xl font-bold tracking-tight text-ink-900 sm:text-3xl">Money</h1>
      <p className="mt-1 text-ink-700">Added up from every ledger entry. Test money only.</p>
      {error && (
        <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}
      {books && (
        <>
          <p
            role="status"
            className={`mt-4 rounded-xl border px-4 py-3 font-medium ${
              books.balanced ? 'border-brand-200 bg-brand-50 text-brand-900' : 'border-rose-300 bg-rose-50 text-rose-800'
            }`}
          >
            {books.balanced
              ? `The books balance: ${formatLkr(books.totalDebitsLkr)} on each side.`
              : `The books do not balance. ${books.unbalancedTransactions} transaction(s) are wrong.`}
          </p>
          <dl className="mt-4 divide-y divide-ink-200 rounded-2xl border border-ink-200 bg-white px-5">
            {books.accounts.map((account) => (
              <div key={account.code} className="flex justify-between gap-4 py-4">
                <dt className="text-ink-700">{account.name}</dt>
                <dd className="font-bold text-ink-900">{formatLkr(account.balanceLkr)}</dd>
              </div>
            ))}
          </dl>
        </>
      )}
    </div>
  );
}
