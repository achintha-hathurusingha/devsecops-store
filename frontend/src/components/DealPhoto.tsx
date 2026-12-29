import { useMemo } from 'react';
import { api } from '../api/client';
import { usePhotoBlob } from '../hooks/usePhotoBlob';
import type { DealSummary } from '../types';
import { NoPhoto } from './ListingCard';

interface DealPhotoProps {
  token: string;
  deal: DealSummary;
  photoId: number | undefined;
  alt: string;
  fit?: 'cover' | 'contain';
}

/** Fills its parent, which must be positioned. The public address stops working once an item is reserved. */
export function DealPhoto({ token, deal, photoId, alt, fit = 'cover' }: Readonly<DealPhotoProps>) {
  const asModerator = deal.role === 'MODERATOR';
  const load = useMemo(
    () => (photoId === undefined ? null : () => api.getDealPhoto(token, deal.id, photoId, asModerator)),
    [token, deal.id, photoId, asModerator],
  );
  const { src, failed } = usePhotoBlob(load);

  if (photoId === undefined) return <NoPhoto deviceType={deal.deviceType} />;
  if (failed) {
    return (
      <p className="absolute inset-0 flex items-center justify-center p-2 text-center text-sm text-ink-600">
        Photo could not be loaded
      </p>
    );
  }
  if (!src) return null;
  return (
    <img
      src={src}
      alt={alt}
      className={`absolute inset-0 h-full w-full ${fit === 'cover' ? 'object-cover' : 'object-contain'}`}
    />
  );
}
