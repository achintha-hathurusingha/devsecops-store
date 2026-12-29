import { useEffect, useState } from 'react';
import { Link, useLocation } from 'react-router-dom';
import { Camera, Store } from 'lucide-react';
import { ApiError, api } from '../api/client';
import { NoPhoto } from '../components/ListingCard';
import { SignInToSell } from '../components/SignInToSell';
import { useAuth } from '../context/AuthContext';
import { useMyPhoto } from '../hooks/useMyPhoto';
import type { MyListing, PagedResponse } from '../types';
import { formatLkr, humanize, savingOf } from '../utils/format';
import { primaryButtonClass, secondaryButtonClass } from '../utils/styles';

const PAGE_SIZE = 10;

export function MyListingsPage() {
  const { token, loading: authLoading } = useAuth();
  // Set by the listing form after it publishes a listing with its photos.
  const published = (useLocation().state as { published?: string } | null)?.published;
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
    return <p className="p-10 text-center text-sm text-ink-500">Loading...</p>;
  }

  if (!token) {
    return <SignInToSell title="Manage your listings" />;
  }

  if (forbidden) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <Store aria-hidden="true" strokeWidth={1.5} className="mx-auto h-12 w-12 text-brand-600" />
        <h1 className="mt-4 text-3xl font-bold tracking-tight text-ink-900">Seller approval required</h1>
        <p className="mt-2 text-ink-600">You need to be an approved seller first.</p>
        <Link
          to="/sell"
          className={`mt-6 ${primaryButtonClass}`}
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
    <div className="mx-auto max-w-5xl px-4 py-6 sm:px-6 sm:py-8 lg:px-8">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <h1 className="text-2xl font-bold tracking-tight text-ink-900 sm:text-3xl">My listings</h1>
        <Link to="/sell/listings/new" className={primaryButtonClass}>
          New listing
        </Link>
      </div>

      {published && (
        <div role="status" className="mt-4 rounded-xl border border-brand-200 bg-brand-50 px-4 py-3 font-medium text-brand-900">
          &quot;{published}&quot; is live with its photos.
        </div>
      )}

      {error && (
        <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}

      {!result && !error && <p className="mt-6 text-sm text-ink-500">Loading listings...</p>}
      {result?.items.length === 0 && (
        <div className="mt-6 rounded-2xl border border-ink-200 bg-white px-6 py-12 text-center">
          <Camera aria-hidden="true" strokeWidth={1.5} className="mx-auto h-10 w-10 text-brand-600" />
          <p className="mt-3 text-lg font-semibold text-ink-900">You have no listings yet.</p>
          <p className="mt-1 text-ink-600">Take a few clear photos of your phone or laptop, then choose New listing.</p>
        </div>
      )}
      <ul className="mt-6 space-y-4">
        {result?.items.map((listing) => (
          <ListingRow key={listing.id} token={token} listing={listing} onToggle={toggleStatus} />
        ))}
      </ul>

      {result && result.totalPages > 1 && (
        <div className="mt-6 flex items-center justify-between text-sm">
          <button
            type="button"
            disabled={!result.hasPrevious}
            onClick={() => goTo(result.page - 1)}
            className="font-semibold text-brand-700 disabled:text-ink-400"
          >
            Previous
          </button>
          <span className="text-ink-500">
            Page {result.page + 1} of {result.totalPages}
          </span>
          <button
            type="button"
            disabled={!result.hasNext}
            onClick={() => goTo(result.page + 1)}
            className="font-semibold text-brand-700 disabled:text-ink-400"
          >
            Next
          </button>
        </div>
      )}
    </div>
  );
}

interface ListingRowProps {
  token: string;
  listing: MyListing;
  onToggle: (listing: MyListing) => Promise<void>;
}

function ListingRow({ token, listing, onToggle }: Readonly<ListingRowProps>) {
  const [busy, setBusy] = useState(false);
  const cover = useMyPhoto(token, listing.id, listing.photoIds[0]);
  const saving = savingOf(listing);
  const isActive = listing.status === 'ACTIVE';
  const hasBuyer = listing.saleState === 'RESERVED' || listing.saleState === 'SOLD';
  const stateLabel = hasBuyer ? humanize(listing.saleState) : humanize(listing.status);
  const actionLabel = isActive ? 'Pause' : 'Resume';
  const editPath = `/sell/listings/${listing.id}/edit`;

  const handleToggle = async () => {
    setBusy(true);
    try {
      await onToggle(listing);
    } finally {
      setBusy(false);
    }
  };

  return (
    <li className="flex flex-col overflow-hidden rounded-2xl border border-ink-200 bg-white sm:flex-row">
      <div className="relative aspect-[4/3] bg-ink-100 sm:w-56 sm:shrink-0">
        {listing.photoIds.length === 0 && <NoPhoto deviceType={listing.deviceType} />}
        {cover.src && (
          <img
            src={cover.src}
            alt=""
            className={`absolute inset-0 h-full w-full object-cover ${isActive ? '' : 'opacity-60 grayscale'}`}
          />
        )}
        {cover.failed && (
          <p className="absolute inset-0 flex items-center justify-center p-2 text-center text-sm text-ink-600">
            Photo could not be loaded
          </p>
        )}
      </div>
      <div className="flex min-w-0 flex-1 flex-col p-4 sm:p-5">
        <div className="flex items-start justify-between gap-3">
          <p className="text-xl font-bold tracking-tight text-ink-900">{formatLkr(listing.priceLkr)}</p>
          <span
            className={`rounded-xl px-2.5 py-1 text-xs font-semibold ${
              isActive ? 'bg-brand-100 text-brand-800' : 'bg-ink-100 text-ink-700'
            }`}
          >
            {stateLabel}
          </span>
        </div>
        <h2 className="mt-0.5 break-words text-ink-800">{listing.title}</h2>
        <p className="mt-1 break-words text-sm text-ink-600">
          {listing.brand} · {listing.model} · {humanize(listing.condition)} · {listing.storageGb} GB
        </p>
        {saving && (
          <p className="mt-2 self-start rounded-xl bg-saving px-2 py-0.5 text-sm font-semibold text-ink-900">
            {saving.percent}% less than new
          </p>
        )}
        {!isActive && !hasBuyer && <p className="mt-2 text-sm text-ink-600">Buyers cannot see this until you resume it.</p>}
        <div className="mt-4 flex flex-wrap gap-2 sm:mt-auto sm:pt-4">
          {hasBuyer ? (
            <Link to="/deals?role=SELLER" className={secondaryButtonClass}>
              See the deal
            </Link>
          ) : (
            <>
              <Link to={editPath} aria-label={`Edit ${listing.title}`} className={secondaryButtonClass}>
                {listing.photoIds.length === 0 ? 'Edit and add photos' : 'Edit'}
              </Link>
              <button
                type="button"
                disabled={busy}
                aria-label={`${actionLabel} ${listing.title}`}
                onClick={() => void handleToggle()}
                className={secondaryButtonClass}
              >
                {actionLabel}
              </button>
            </>
          )}
          {isActive && !hasBuyer && (
            <Link to={`/listings/${listing.id}`} aria-label={`View ${listing.title}`} className={secondaryButtonClass}>
              View
            </Link>
          )}
        </div>
      </div>
    </li>
  );
}
