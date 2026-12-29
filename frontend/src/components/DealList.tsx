import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import type { DealSummary, PagedResponse } from '../types';
import { DEAL_STATUS_LABELS, describeDeadline } from '../utils/deals';
import { formatLkr } from '../utils/format';
import { secondaryButtonClass } from '../utils/styles';
import { DealPhoto } from './DealPhoto';

interface DealListProps {
  token: string;
  /** Wrap this in useCallback, because a new function loads the list again. */
  load: (page: number) => Promise<PagedResponse<DealSummary>>;
  /** Such as "/deals", to which the deal's number is added. */
  basePath: string;
  emptyText: string;
}

export function DealList({ token, load, basePath, emptyText }: Readonly<DealListProps>) {
  const [page, setPage] = useState(0);
  const [result, setResult] = useState<PagedResponse<DealSummary> | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    load(page)
      .then((loaded) => {
        if (!active) return;
        setResult(loaded);
        setError(null);
      })
      .catch((err: unknown) => {
        if (active) setError(err instanceof Error ? err.message : 'Failed to load deals');
      });
    return () => {
      active = false;
    };
  }, [load, page]);

  if (error) {
    return (
      <div role="alert" className="mt-6 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
        {error}
      </div>
    );
  }
  if (!result) return <p className="mt-6 text-ink-600">Loading deals...</p>;
  if (result.items.length === 0) {
    return (
      <p className="mt-6 rounded-2xl border border-ink-200 bg-white px-6 py-12 text-center text-ink-700">{emptyText}</p>
    );
  }
  return (
    <>
      <ul className="mt-6 space-y-3">
        {result.items.map((deal) => (
          <li key={deal.id}>
            <Link
              to={`${basePath}/${deal.id}`}
              className="flex gap-4 overflow-hidden rounded-2xl border border-ink-200 bg-white pr-4 hover:border-ink-900"
            >
              <div className="relative w-28 shrink-0 bg-ink-100 sm:w-40">
                <DealPhoto token={token} deal={deal} photoId={deal.photoIds[0]} alt="" />
              </div>
              <div className="min-w-0 py-4">
                <p className="text-lg font-bold text-ink-900">{formatLkr(deal.priceLkr)}</p>
                <h2 className="break-words text-ink-800">{deal.title}</h2>
                <p className="mt-2 font-semibold text-brand-700">{DEAL_STATUS_LABELS[deal.status]}</p>
                <p className="text-sm text-ink-600">{describeDeadline(deal.status, deal.deadlineAt)}</p>
              </div>
            </Link>
          </li>
        ))}
      </ul>
      {result.totalPages > 1 && (
        <div className="mt-6 flex items-center justify-between text-sm">
          <button type="button" disabled={!result.hasPrevious} onClick={() => setPage(page - 1)} className={secondaryButtonClass}>
            Previous
          </button>
          <span className="text-ink-600">
            Page {result.page + 1} of {result.totalPages}
          </span>
          <button type="button" disabled={!result.hasNext} onClick={() => setPage(page + 1)} className={secondaryButtonClass}>
            Next
          </button>
        </div>
      )}
    </>
  );
}
