import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ApiError, api, listingPhotoUrl } from '../api/client';
import type { PublicListing } from '../types';
import { formatLkr, humanize } from '../utils/format';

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
    return <p className="p-10 text-center text-sm text-slate-500">Loading...</p>;
  }

  if (error) {
    return (
      <div className="mx-auto max-w-2xl px-4 py-10">
        <div role="alert" className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
        <Link to="/listings" className="mt-4 inline-block text-sm font-semibold text-indigo-700 hover:underline">
          Back to listings
        </Link>
      </div>
    );
  }

  if (notFound || !listing) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <p className="text-base font-semibold text-slate-900">This listing is no longer available.</p>
        <Link
          to="/listings"
          className="mt-6 inline-block rounded-xl bg-indigo-600 px-5 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500"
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

  return (
    <div className="mx-auto max-w-2xl px-4 py-10">
      <Link to="/listings" className="text-sm font-semibold text-indigo-700 hover:underline">
        Back to listings
      </Link>

      <section className="mt-4 rounded-2xl border border-slate-200 bg-white p-8 shadow-sm">
        <h1 className="text-2xl font-bold text-slate-900">{listing.title}</h1>
        <p className="mt-2 text-2xl font-bold text-indigo-700">{formatLkr(listing.priceLkr)}</p>

        {listing.photoIds.length > 0 && (
          <div className="mt-6">
            <img
              src={listingPhotoUrl(listing.id, listing.photoIds[activeIndex])}
              alt={`Photo ${activeIndex + 1} of ${listing.title}`}
              className="h-80 w-full rounded-xl bg-slate-100 object-contain"
            />
            {listing.photoIds.length > 1 && (
              <div className="mt-3 flex flex-wrap gap-2">
                {listing.photoIds.map((photoId, index) => (
                  <button
                    key={photoId}
                    type="button"
                    aria-label={`Show photo ${index + 1}`}
                    aria-pressed={index === activeIndex}
                    onClick={() => setSelectedPhoto(index)}
                    className={`overflow-hidden rounded-lg border-2 transition ${
                      index === activeIndex
                        ? 'border-indigo-600 ring-2 ring-indigo-100'
                        : 'border-slate-200 hover:border-slate-300'
                    }`}
                  >
                    <img
                      src={listingPhotoUrl(listing.id, photoId)}
                      alt=""
                      className="h-16 w-16 object-cover"
                    />
                  </button>
                ))}
              </div>
            )}
          </div>
        )}

        <dl className="mt-6 grid grid-cols-3 gap-y-3 text-sm">
          <dt className="text-slate-500">Device type</dt>
          <dd className="col-span-2 font-medium text-slate-900">{humanize(listing.deviceType)}</dd>
          <dt className="text-slate-500">Brand</dt>
          <dd className="col-span-2 text-slate-900">{listing.brand}</dd>
          <dt className="text-slate-500">Model</dt>
          <dd className="col-span-2 text-slate-900">{listing.model}</dd>
          <dt className="text-slate-500">Condition</dt>
          <dd className="col-span-2 text-slate-900">{humanize(listing.condition)}</dd>
          <dt className="text-slate-500">Storage</dt>
          <dd className="col-span-2 text-slate-900">{listing.storageGb} GB</dd>
          <dt className="text-slate-500">Battery health</dt>
          <dd className="col-span-2 text-slate-900">
            {listing.batteryHealth === null ? 'Not stated' : `${listing.batteryHealth}%`}
          </dd>
        </dl>

        <p className="mt-6 whitespace-pre-line break-words text-sm text-slate-700">{listing.description}</p>

        <div className="mt-6 border-t border-slate-100 pt-4 text-sm text-slate-600">
          <p>
            Sold by {listing.sellerName}, {humanize(listing.sellerDistrict)}
          </p>
          <p className="mt-1 text-xs text-slate-500">Listed on {listedDate}</p>
        </div>

        {listing.deviceType === 'PHONE' && (
          <p className="mt-4 rounded-xl border border-slate-200 bg-slate-50 px-4 py-3 text-xs text-slate-700">
            The seller gave this phone&apos;s IMEI. It is kept private to protect the owner.
          </p>
        )}

        <p className="mt-4 rounded-xl border border-indigo-200 bg-indigo-50 px-4 py-3 text-xs font-medium text-indigo-900">
          Buying is coming soon. Never pay a seller outside this site.
        </p>
      </section>
    </div>
  );
}
