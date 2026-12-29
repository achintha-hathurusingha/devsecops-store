/** A key that lets the server recognise a repeated request, such as a double click. */
export function generateIdempotencyKey(): string {
  if (typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  // Browsers offer randomUUID only over HTTPS or on localhost. getRandomValues also works over HTTP.
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  return `chk-${Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')}`;
}
