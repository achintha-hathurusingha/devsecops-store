const MAX_SIDE = 1600;

/**
 * Shrinks a photo before upload. Phone photos are often larger than the 2 MB limit. Drawing it also turns
 * it the right way up and drops hidden details such as the GPS position.
 */
export async function shrinkPhoto(file: Blob): Promise<Blob> {
  let image: ImageBitmap;
  try {
    image = await createImageBitmap(file);
  } catch {
    throw new Error('This file could not be read as a photo. Use a JPEG or PNG.');
  }
  const scale = Math.min(1, MAX_SIDE / Math.max(image.width, image.height));
  const canvas = document.createElement('canvas');
  canvas.width = Math.max(1, Math.round(image.width * scale));
  canvas.height = Math.max(1, Math.round(image.height * scale));
  const context = canvas.getContext('2d');
  if (!context) {
    image.close();
    throw new Error('This browser cannot prepare photos for upload.');
  }
  // JPEG has no transparency, so clear areas would otherwise turn black.
  context.fillStyle = '#ffffff';
  context.fillRect(0, 0, canvas.width, canvas.height);
  context.drawImage(image, 0, 0, canvas.width, canvas.height);
  image.close();
  return new Promise((resolve, reject) => {
    canvas.toBlob(
      (blob) => (blob ? resolve(blob) : reject(new Error('This photo could not be prepared for upload.'))),
      'image/jpeg',
      0.85,
    );
  });
}
