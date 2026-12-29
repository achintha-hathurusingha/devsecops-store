import { useEffect, useState } from 'react';

/**
 * Shows a private photo. An img tag cannot send the sign-in token, so the photo is loaded as a blob. Wrap
 * `load` in useCallback, because a new function loads the photo again. Null means there is no photo.
 */
export function usePhotoBlob(load: (() => Promise<Blob>) | null) {
  const [src, setSrc] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    setSrc(null);
    setFailed(false);
    if (!load) return;
    let active = true;
    let objectUrl: string | null = null;
    load()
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
  }, [load]);

  return { src, failed };
}
