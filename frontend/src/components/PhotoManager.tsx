import { useEffect, useState, type ChangeEvent } from 'react';
import { api } from '../api/client';
import { MAX_LISTING_PHOTOS, type MyListing } from '../types';
import { shrinkPhoto } from '../utils/photo';

export interface PhotoManagerProps {
  token: string;
  listing: MyListing;
  onChange: (listing: MyListing) => void;
}

interface PhotoTileProps {
  token: string;
  listingId: number;
  photoId: number;
  number: number;
  busy: boolean;
  onDelete: (photoId: number) => void;
}

function PhotoTile({ token, listingId, photoId, number, busy, onDelete }: Readonly<PhotoTileProps>) {
  const [src, setSrc] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    let active = true;
    let objectUrl: string | null = null;
    setSrc(null);
    setFailed(false);
    api
      .getMyListingPhoto(token, listingId, photoId)
      .then((blob) => {
        if (!active) return;
        objectUrl = URL.createObjectURL(blob);
        setSrc(objectUrl);
      })
      .catch(() => {
        if (!active) return;
        setFailed(true);
      });
    return () => {
      active = false;
      if (objectUrl) {
        URL.revokeObjectURL(objectUrl);
      }
    };
  }, [token, listingId, photoId]);

  return (
    <div className="flex flex-col overflow-hidden rounded-xl border border-slate-200 bg-slate-50">
      <div className="flex h-32 items-center justify-center bg-slate-100">
        {failed ? (
          <p className="px-2 text-center text-xs text-slate-600">Photo {number} could not be loaded</p>
        ) : src ? (
          <img src={src} alt={`Photo ${number}`} className="h-full w-full object-cover" />
        ) : (
          <span className="text-xs text-slate-400">Loading...</span>
        )}
      </div>
      <button
        type="button"
        disabled={busy}
        aria-label={`Delete photo ${number}`}
        onClick={() => onDelete(photoId)}
        className="border-t border-slate-200 bg-white px-3 py-1.5 text-xs font-semibold text-rose-700 hover:bg-rose-50 disabled:text-slate-300"
      >
        Delete
      </button>
    </div>
  );
}

export function PhotoManager({ token, listing, onChange }: Readonly<PhotoManagerProps>) {
  const [uploading, setUploading] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const busy = uploading || deleting;
  const photoCount = listing.photoIds.length;
  const atLimit = photoCount >= MAX_LISTING_PHOTOS;

  const handleFileChange = async (e: ChangeEvent<HTMLInputElement>) => {
    const input = e.currentTarget;
    const file = input.files?.[0];
    input.value = '';
    if (!file) return;

    setError(null);
    setUploading(true);
    try {
      const shrunk = await shrinkPhoto(file);
      const updated = await api.uploadListingPhoto(token, listing.id, shrunk);
      onChange(updated);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to upload photo');
    } finally {
      setUploading(false);
    }
  };

  const handleDelete = async (photoId: number) => {
    setError(null);
    setDeleting(true);
    try {
      const updated = await api.deleteListingPhoto(token, listing.id, photoId);
      onChange(updated);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to delete photo');
    } finally {
      setDeleting(false);
    }
  };

  return (
    <div>
      <h2 className="text-lg font-bold text-slate-900">
        Photos ({photoCount} of {MAX_LISTING_PHOTOS})
      </h2>
      <p className="mt-1 text-xs text-slate-600">The first photo is the cover buyers see in search.</p>

      {error && (
        <div
          role="alert"
          className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700"
        >
          {error}
        </div>
      )}

      {photoCount > 0 && (
        <div className="mt-4 grid grid-cols-2 gap-3 sm:grid-cols-3">
          {listing.photoIds.map((photoId, index) => (
            <PhotoTile
              key={photoId}
              token={token}
              listingId={listing.id}
              photoId={photoId}
              number={index + 1}
              busy={busy}
              onDelete={(id) => void handleDelete(id)}
            />
          ))}
        </div>
      )}

      {atLimit ? (
        <p className="mt-4 text-sm font-medium text-slate-600">
          You have added the maximum of {MAX_LISTING_PHOTOS} photos.
        </p>
      ) : (
        <div className="mt-4">
          <label htmlFor="listing-photo-upload" className="mb-1 block text-xs font-semibold text-slate-700">
            Add a photo
          </label>
          <input
            id="listing-photo-upload"
            type="file"
            accept="image/jpeg,image/png"
            disabled={busy}
            onChange={(e) => void handleFileChange(e)}
            className="block w-full text-sm text-slate-600 file:mr-3 file:rounded-xl file:border-0 file:bg-indigo-50 file:px-4 file:py-2 file:text-xs file:font-semibold file:text-indigo-700 hover:file:bg-indigo-100 disabled:opacity-50"
          />
          {uploading && <p className="mt-2 text-xs font-medium text-slate-600">Uploading...</p>}
        </div>
      )}
    </div>
  );
}
