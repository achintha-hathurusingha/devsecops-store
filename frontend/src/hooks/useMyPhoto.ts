import { useEffect, useState } from 'react';
import { api } from '../api/client';

/** Loads one of the seller's own photos. An img tag cannot send the sign-in token, so it goes through a blob. */
export function useMyPhoto(token: string, listingId: number, photoId: number | undefined) {
  const [src, setSrc] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    setSrc(null);
    setFailed(false);
    if (photoId === undefined) return;
    let active = true;
    let objectUrl: string | null = null;
    api
      .getMyListingPhoto(token, listingId, photoId)
      .then((blob) => {
        if (!active) return;
        objectUrl = URL.createObjectURL(blob);
        setSrc(objectUrl);
      })
      .catch(() => {
        if (active) setFailed(true);
      });
    return () => {
      active = false;
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [token, listingId, photoId]);

  return { src, failed };
}
