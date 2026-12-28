import { useEffect, useRef, useState } from 'react';
import { MAX_LISTING_PHOTOS } from '../types';
import { shrinkPhoto } from '../utils/photo';

export interface PickedPhoto {
  id: number;
  blob: Blob;
  url: string;
}

/** Photos chosen for a listing that does not exist yet. They stay in the browser until it is published. */
export function usePickedPhotos() {
  const [photos, setPhotos] = useState<PickedPhoto[]>([]);
  const [preparing, setPreparing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const nextId = useRef(1);
  const mounted = useRef(true);
  const urls = useRef(new Set<string>());

  useEffect(() => {
    const openUrls = urls.current;
    mounted.current = true;
    return () => {
      mounted.current = false;
      openUrls.forEach((url) => URL.revokeObjectURL(url));
      openUrls.clear();
    };
  }, []);

  const add = async (files: File[]) => {
    const room = MAX_LISTING_PHOTOS - photos.length;
    const problems: string[] = [];
    if (files.length > room) {
      problems.push(`A listing can have ${MAX_LISTING_PHOTOS} photos, so some were left out.`);
    }
    setError(null);
    setPreparing(true);
    // One at a time, because full-size phone photos use a lot of memory.
    for (const file of files.slice(0, room)) {
      try {
        const blob = await shrinkPhoto(file);
        if (!mounted.current) return;
        const url = URL.createObjectURL(blob);
        urls.current.add(url);
        const photo = { id: nextId.current++, blob, url };
        setPhotos((current) => [...current, photo]);
      } catch (err) {
        problems.push(`${file.name}: ${err instanceof Error ? err.message : 'This photo could not be read.'}`);
      }
    }
    if (!mounted.current) return;
    setError(problems.length > 0 ? problems.join(' ') : null);
    setPreparing(false);
  };

  const remove = (photo: PickedPhoto) => {
    URL.revokeObjectURL(photo.url);
    urls.current.delete(photo.url);
    setError(null);
    setPhotos((current) => current.filter((item) => item.id !== photo.id));
  };

  const makeCover = (photo: PickedPhoto) =>
    setPhotos((current) => [photo, ...current.filter((item) => item.id !== photo.id)]);

  return { photos, preparing, error, add, remove, makeCover };
}
