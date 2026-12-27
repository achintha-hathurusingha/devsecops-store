import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Store } from 'lucide-react';
import { ApiError, api } from '../api/client';
import { useAuth } from '../context/AuthContext';
import type { MyListing, PagedResponse } from '../types';
import { formatLkr, humanize } from '../utils/format';

const PAGE_SIZE = 10;

export function MyListingsPage() {
  const { token, loading: authLoading } = useAuth();
  const [page, setPage] = useState(0);
  const [reloads, setReloads] = useState(0);
  const [result, setResult] = useState<PagedResponse<MyListing> | null>(null);
  const [forbidden, setForbidden] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!token) return;
    // Ignore responses from a page the user already navigated away from.
    let active = true;
    api
      .listMyListings(token, page, PAGE_SIZE)
      .then((loaded) => {
        if (!active) return;
        setResult(loaded);
        setForbidden(false);
      })
      .catch((err: unknown) => {
        if (!active) return;
        if (err instanceof ApiError && err.status === 403) {
          setForbidden(true);
          setError(null);
        } else {
          setError(err instanceof Error ? err.message : 'Failed to load your listings');
        }
      });
    return () => {
      active = false;
    };
  }, [token, page, reloads]);

  if (authLoading) {
    return <p className="p-10 text-center text-sm text-slate-500">Loading...</p>;
  }

  if (!token) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <Store className="mx-auto h-12 w-12 text-indigo-500" />
        <h1 className="mt-4 text-2xl font-bold text-slate-900">Manage your listings</h1>
        <p className="mt-2 text-sm text-slate-600">Sign in first. The same account can buy and sell.</p>
        <Link
          to="/auth"
          className="mt-6 inline-block rounded-xl bg-indigo-600 px-5 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500"
        >
          Sign in to continue
        </Link>
      </div>
    );
  }

  if (forbidden) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <Store className="mx-auto h-12 w-12 text-amber-500" />
        <h1 className="mt-4 text-2xl font-bold text-slate-900">Seller approval required</h1>
        <p className="mt-2 text-sm text-slate-600">You need to be an approved seller first.</p>
        <Link
          to="/sell"
          className="mt-6 inline-block rounded-xl bg-indigo-600 px-5 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500"
        >
          Go to seller page
        </Link>
      </div>
    );
  }

  const toggleStatus = async (listing: MyListing) => {
    setError(null);
    try {
      const updated =
        listing.status === 'ACTIVE'
          ? await api.pauseListing(token, listing.id)
          : await api.resumeListing(token, listing.id);
      setResult((prev) =>
        prev
          ? {
              ...prev,
              items: prev.items.map((item) => (item.id === updated.id ? updated : item)),
            }
          : prev,
      );
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to update listing status');
    }
  };

  const goTo = (nextPage: number) => {
    setPage(nextPage);
    setReloads((count) => count + 1);
    setError(null);
  };

  return (
    <div className="mx-auto max-w-4xl px-4 py-8 sm:px-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <h1 className="text-2xl font-bold text-slate-900">My listings</h1>
        <Link
          to="/sell/listings/new"
          className="rounded-xl bg-indigo-600 px-4 py-2 text-sm font-semibold text-white shadow-sm hover:bg-indigo-500"
        >
          New listing
        </Link>
      </div>

      {error && (
        <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}

      {!result && !error && <p className="mt-6 text-sm text-slate-500">Loading listings...</p>}
      {result?.items.length === 0 && (
        <p className="mt-6 rounded-2xl border border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
          You have no listings yet.
        </p>
      )}
      <ul className="mt-6 space-y-4">
        {result?.items.map((listing) => (
          <ListingCard key={listing.id} listing={listing} onToggle={toggleStatus} />
        ))}
      </ul>

      {result && result.totalPages > 1 && (
        <div className="mt-6 flex items-center justify-between text-sm">
          <button
            type="button"
            disabled={!result.hasPrevious}
            onClick={() => goTo(result.page - 1)}
            className="font-semibold text-indigo-700 disabled:text-slate-300"
          >
            Previous
          </button>
          <span className="text-slate-500">
            Page {result.page + 1} of {result.totalPages}
          </span>
          <button
            type="button"
            disabled={!result.hasNext}
            onClick={() => goTo(result.page + 1)}
            className="font-semibold text-indigo-700 disabled:text-slate-300"
          >
            Next
          </button>
        </div>
      )}
    </div>
  );
}

interface ListingCardProps {
  listing: MyListing;
  onToggle: (listing: MyListing) => Promise<void>;
}

function ListingCard({ listing, onToggle }: Readonly<ListingCardProps>) {
  const [busy, setBusy] = useState(false);

  const handleToggle = async () => {
    setBusy(true);
    try {
      await onToggle(listing);
    } finally {
      setBusy(false);
    }
  };

  const actionLabel = listing.status === 'ACTIVE' ? 'Pause' : 'Resume';

  return (
    <li className="rounded-2xl border border-slate-200 bg-white p-6">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <div className="flex flex-wrap items-center gap-2">
            <h2 className="font-bold text-slate-900">{listing.title}</h2>
            <span
              className={`rounded-full px-2.5 py-0.5 text-xs font-semibold ${
                listing.status === 'ACTIVE'
                  ? 'bg-emerald-50 text-emerald-700'
                  : 'bg-slate-100 text-slate-700'
              }`}
            >
              {humanize(listing.status)}
            </span>
          </div>
          <p className="mt-1 text-sm font-semibold text-slate-900">{formatLkr(listing.priceLkr)}</p>
          <p className="mt-1 text-xs text-slate-500">
            {listing.brand} · {listing.model} · {humanize(listing.condition)} · {listing.storageGb} GB
          </p>
        </div>
        <div className="flex items-center gap-2">
          <Link
            to={`/sell/listings/${listing.id}/edit`}
            aria-label={`Edit ${listing.title}`}
            className="rounded-xl border border-slate-200 px-4 py-2 text-sm font-semibold text-slate-700 hover:bg-slate-50"
          >
            Edit
          </Link>
          <button
            type="button"
            disabled={busy}
            aria-label={`${actionLabel} ${listing.title}`}
            onClick={() => void handleToggle()}
            className="rounded-xl border border-slate-200 px-4 py-2 text-sm font-semibold text-slate-700 hover:bg-slate-50 disabled:text-slate-300"
          >
            {actionLabel}
          </button>
        </div>
      </div>
    </li>
  );
}
