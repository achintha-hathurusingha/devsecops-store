import type { ChangeEvent } from 'react';
import { Camera } from 'lucide-react';
import type { usePickedPhotos } from '../hooks/usePickedPhotos';
import { MAX_LISTING_PHOTOS } from '../types';

interface PhotoPickerProps {
  picked: ReturnType<typeof usePickedPhotos>;
  disabled: boolean;
}

/** Chooses photos before the listing exists. PhotoManager takes over once it has been published. */
export function PhotoPicker({ picked, disabled }: Readonly<PhotoPickerProps>) {
  const { photos, preparing, error, add, remove, makeCover } = picked;
  const busy = disabled || preparing;

  const handleChange = (e: ChangeEvent<HTMLInputElement>) => {
    const files = Array.from(e.currentTarget.files ?? []);
    // Cleared so that the same file can be chosen again after removing it.
    e.currentTarget.value = '';
    if (files.length > 0) void add(files);
  };

  return (
    <div>
      <h2 className="text-lg font-semibold text-ink-900">
        Photos ({photos.length} of {MAX_LISTING_PHOTOS})
      </h2>
      <p className="mt-1 text-sm text-ink-600">
        Show the front, the back, the screen switched on, and any damage. The first photo is the cover.
      </p>

      {error && (
        <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
          {error}
        </div>
      )}

      <ul className="mt-4 grid grid-cols-2 gap-3 sm:grid-cols-3">
        {photos.map((photo, index) => (
          <li key={photo.id} className="overflow-hidden rounded-xl border border-ink-200 bg-white">
            <div className="relative aspect-[4/3] bg-ink-100">
              <img src={photo.url} alt={`Photo ${index + 1}`} className="absolute inset-0 h-full w-full object-cover" />
              {index === 0 && <CoverBadge />}
            </div>
            <div className="flex divide-x divide-ink-200 border-t border-ink-200 text-sm font-semibold">
              {index > 0 && (
                <button
                  type="button"
                  disabled={busy}
                  aria-label={`Make photo ${index + 1} the cover`}
                  onClick={() => makeCover(photo)}
                  className="flex-1 py-2.5 text-brand-700 hover:bg-brand-50 disabled:text-ink-500"
                >
                  Cover
                </button>
              )}
              <button
                type="button"
                disabled={busy}
                aria-label={`Remove photo ${index + 1}`}
                onClick={() => remove(photo)}
                className="flex-1 py-2.5 text-rose-700 hover:bg-rose-50 disabled:text-ink-500"
              >
                Remove
              </button>
            </div>
          </li>
        ))}
        {photos.length < MAX_LISTING_PHOTOS && (
          <li className={photos.length === 0 ? 'col-span-full' : ''}>
            <label
              className={`flex h-full min-h-36 flex-col items-center justify-center gap-2 rounded-xl border-2 border-dashed border-ink-300 bg-ink-50 p-4 text-center font-semibold text-brand-700 focus-within:border-brand-600 focus-within:ring-2 focus-within:ring-brand-200 ${
                busy ? 'cursor-not-allowed opacity-60' : 'cursor-pointer hover:border-brand-600'
              }`}
            >
              <Camera aria-hidden="true" strokeWidth={1.5} className="h-8 w-8" />
              {preparing ? 'Preparing...' : 'Add photos'}
              <input
                type="file"
                multiple
                accept="image/jpeg,image/png"
                aria-label="Add photos"
                disabled={busy}
                onChange={handleChange}
                className="sr-only"
              />
            </label>
          </li>
        )}
      </ul>
    </div>
  );
}

export function CoverBadge() {
  return (
    <span className="absolute left-0 top-0 rounded-br-xl bg-ink-900 px-2.5 py-1 text-xs font-semibold text-white">
      Cover
    </span>
  );
}
