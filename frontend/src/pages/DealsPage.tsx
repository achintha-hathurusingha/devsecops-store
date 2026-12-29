import { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { api } from '../api/client';
import { DealList } from '../components/DealList';
import { useAuth } from '../context/AuthContext';
import { formatLkr } from '../utils/format';
import { primaryButtonClass } from '../utils/styles';

const PAGE_SIZE = 10;
const TABS = [
  { role: 'BUYER', label: 'Buying', empty: 'You have not bought anything yet.' },
  { role: 'SELLER', label: 'Selling', empty: 'Nobody has bought from you yet.' },
] as const;

export function DealsPage() {
  const { token, loading } = useAuth();
  const [params, setParams] = useSearchParams();
  const tab = TABS.find(({ role }) => role === params.get('role')) ?? TABS[0];
  const load = useCallback(
    (page: number) => api.listDeals(token ?? '', tab.role, page, PAGE_SIZE),
    [token, tab.role],
  );

  if (loading) return <p className="p-10 text-center text-ink-600">Loading...</p>;
  if (!token) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <h1 className="text-3xl font-bold tracking-tight text-ink-900">Your deals</h1>
        <p className="mt-2 text-ink-600">Sign in to see what you are buying and selling.</p>
        <Link to="/auth" state={{ from: '/deals' }} className={`mt-6 ${primaryButtonClass}`}>
          Sign in to continue
        </Link>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-4xl px-4 py-6 sm:px-6 sm:py-8">
      <h1 className="text-2xl font-bold tracking-tight text-ink-900 sm:text-3xl">Your deals</h1>
      <div className="mt-4 flex gap-2">
        {TABS.map(({ role, label }) => (
          <button
            key={role}
            type="button"
            aria-pressed={role === tab.role}
            onClick={() => setParams({ role })}
            className={`min-h-11 rounded-xl border px-5 font-semibold ${
              role === tab.role
                ? 'border-ink-900 bg-ink-900 text-white'
                : 'border-ink-300 bg-white text-ink-800 hover:border-ink-900'
            }`}
          >
            {label}
          </button>
        ))}
      </div>
      {tab.role === 'SELLER' && <Balance token={token} />}
      {/* The key starts the other tab from its first page. */}
      <DealList key={tab.role} token={token} load={load} basePath="/deals" emptyText={tab.empty} />
    </div>
  );
}

function Balance({ token }: Readonly<{ token: string }>) {
  const [owed, setOwed] = useState<number | null>(null);

  useEffect(() => {
    let active = true;
    api
      .getSellerBalance(token)
      .then((balance) => {
        if (active) setOwed(balance.owedLkr);
      })
      .catch(() => {
        if (active) setOwed(null);
      });
    return () => {
      active = false;
    };
  }, [token]);

  if (owed === null) return null;
  return (
    <p className="mt-4 rounded-2xl border border-ink-200 bg-white p-4 text-ink-700">
      <span className="block text-2xl font-bold text-ink-900">{formatLkr(owed)}</span>
      Your balance from completed sales, in test money. Paying it out to a bank is not built yet.
    </p>
  );
}
