import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ApiError, api, listingPhotoUrl } from '../api/client';
import { NoPhoto } from '../components/ListingCard';
import type { PublicListing } from '../types';
import { formatLkr, humanize, savingOf } from '../utils/format';

function isPositiveWholeNumber(value: string | undefined): value is string {
  if (!value || !/^\d+$/.test(value)) return false;
  const parsed = Number(value);
  return Number.isSafeInteger(parsed) && parsed > 0;
}

export function ListingDetailsPage() {
  const { id } = useParams<{ id?: string }>();
  const validId = isPositiveWholeNumber(id);
  const numericId = validId ? Number(id) : 0;

  const [listing, setListing] = useState<PublicListing | null>(null);
  const [selectedPhoto, setSelectedPhoto] = useState(0);
  const [loading, setLoading] = useState(validId);
  const [notFound, setNotFound] = useState(!validId);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setSelectedPhoto(0);
    if (!validId) {
      setListing(null);
      setLoading(false);
      setNotFound(true);
      setError(null);
      return;
    }
    let active = true;
    setLoading(true);
    setNotFound(false);
    setError(null);
    api
      .getListing(numericId)
      .then((loaded) => {
        if (!active) return;
        setListing(loaded);
        setLoading(false);
      })
      .catch((err: unknown) => {
        if (!active) return;
        if (err instanceof ApiError && err.status === 404) {
          setNotFound(true);
        } else {
          setError(err instanceof Error ? err.message : 'Failed to load listing');
        }
        setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [validId, numericId]);

  if (loading) {
    return <p className="p-10 text-center text-sm text-ink-500">Loading...</p>;
  }

  if (error) {
    return (
      <div className="mx-auto max-w-2xl px-4 py-10">
        <div role="alert" className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
        <Link to="/listings" className="mt-4 inline-block text-sm font-semibold text-brand-700 hover:underline">
          Back to listings
        </Link>
      </div>
    );
  }

  if (notFound || !listing) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <p className="text-base font-semibold text-ink-900">This listing is no longer available.</p>
        <Link
          to="/listings"
          className="mt-6 inline-block rounded-xl bg-brand-600 px-5 py-2.5 text-sm font-semibold text-white hover:bg-brand-500"
        >
          Back to listings
        </Link>
      </div>
    );
  }

  const listedDate = new Date(listing.createdAt).toLocaleDateString('en-GB', {
    day: 'numeric',
    month: 'long',
    year: 'numeric',
  });
  const activeIndex = selectedPhoto < listing.photoIds.length ? selectedPhoto : 0;
  const saving = savingOf(listing);

  return (
    <div className="mx-auto max-w-7xl px-4 py-6 sm:px-6 lg:px-8">
      <Link to="/listings" className="inline-block py-2 font-semibold text-brand-700 underline underline-offset-4">
        Back to listings
      </Link>

      <article className="mt-2 grid gap-8 lg:grid-cols-[minmax(0,3fr)_minmax(0,2fr)]">
        <div>
          <div className="relative aspect-[4/3] overflow-hidden rounded-2xl bg-ink-100">
            {listing.photoIds.length === 0 ? (
              <NoPhoto deviceType={listing.deviceType} />
            ) : (
              <img
                src={listingPhotoUrl(listing.id, listing.photoIds[activeIndex])}
                alt={`Photo ${activeIndex + 1} of ${listing.title}`}
                className="absolute inset-0 h-full w-full object-contain"
              />
            )}
          </div>
          {listing.photoIds.length > 1 && (
            <div className="mt-3 flex flex-wrap gap-2">
              {listing.photoIds.map((photoId, index) => (
                <button
                  key={photoId}
                  type="button"
                  aria-label={`Show photo ${index + 1}`}
                  aria-pressed={index === activeIndex}
                  onClick={() => setSelectedPhoto(index)}
                  className={`overflow-hidden rounded-xl border-2 ${
                    index === activeIndex ? 'border-ink-900' : 'border-ink-200 hover:border-ink-500'
                  }`}
                >
                  <img src={listingPhotoUrl(listing.id, photoId)} alt="" className="h-16 w-16 object-cover sm:h-20 sm:w-20" />
                </button>
              ))}
            </div>
          )}
        </div>

        <div>
          <h1 className="text-2xl font-semibold text-ink-900">{listing.title}</h1>
          <p className="mt-1 text-4xl font-bold tracking-tight text-ink-900">{formatLkr(listing.priceLkr)}</p>
          {saving && listing.newPriceLkr !== null && (
            <div className="mt-3">
              <p className="inline-block rounded-xl bg-saving px-3 py-1.5 font-bold text-ink-900">
                {formatLkr(saving.amount)} less than new ({saving.percent}%)
              </p>
              <p className="mt-1.5 text-sm text-ink-600">
                The seller says it costs {formatLkr(listing.newPriceLkr)} new. Compare it with a shop price.
              </p>
            </div>
          )}

          <p className="mt-5 rounded-2xl border border-ink-900 bg-white px-4 py-3 font-medium text-ink-900">
            Buying is coming soon. Never pay a seller outside this site.
          </p>

          <section aria-labelledby="report-heading" className="mt-6 rounded-2xl border border-ink-200 bg-white p-5">
            <h2 id="report-heading" className="text-lg font-semibold text-ink-900">
              Seller&apos;s report
            </h2>
            <dl className="mt-3 divide-y divide-dashed divide-ink-300">
              <Row label="Condition" value={humanize(listing.condition)} />
              <Row
                label="Battery health"
                value={listing.batteryHealth === null ? 'Not stated' : `${listing.batteryHealth}%`}
              />
              <Row label="Storage" value={`${listing.storageGb} GB`} />
              <Row label="Device type" value={humanize(listing.deviceType)} />
              <Row label="Brand" value={listing.brand} />
              <Row label="Model" value={listing.model} />
            </dl>
            <p className="mt-3 text-sm text-ink-600">
              These details come from the seller. Nobody from this site has inspected the item.
            </p>
          </section>
        </div>

        <div className="lg:col-start-1">
          <h2 className="text-lg font-semibold text-ink-900">In the seller&apos;s words</h2>
          <p className="mt-2 max-w-prose whitespace-pre-line break-words text-ink-800">{listing.description}</p>
          <p className="mt-6 border-t border-ink-200 pt-4 font-medium text-ink-900">
            Sold by {listing.sellerName}, {humanize(listing.sellerDistrict)}
          </p>
          <p className="mt-1 text-sm text-ink-600">Listed on {listedDate}</p>
          {listing.deviceType === 'PHONE' && (
            <p className="mt-1 text-sm text-ink-600">
              The seller gave this phone&apos;s IMEI. It is kept private to protect the owner.
            </p>
          )}
        </div>
      </article>
    </div>
  );
}

function Row({ label, value }: Readonly<{ label: string; value: string }>) {
  return (
    <div className="flex justify-between gap-4 py-2.5">
      <dt className="text-ink-600">{label}</dt>
      <dd className="break-words text-right font-semibold text-ink-900">{value}</dd>
    </div>
  );
}
