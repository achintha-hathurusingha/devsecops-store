import { useMemo } from 'react';
import { api } from '../api/client';
import { usePhotoBlob } from './usePhotoBlob';

/** Loads one of the seller's own photos. */
export function useMyPhoto(token: string, listingId: number, photoId: number | undefined) {
  const load = useMemo(
    () => (photoId === undefined ? null : () => api.getMyListingPhoto(token, listingId, photoId)),
    [token, listingId, photoId],
  );
  return usePhotoBlob(load);
}
