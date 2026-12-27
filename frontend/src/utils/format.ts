/** Formats a price such as 125000 as "LKR 125,000". */
export function formatLkr(amount: number): string {
  return `LKR ${amount.toLocaleString('en-US', { maximumFractionDigits: 2 })}`;
}

/** Turns an API constant such as NUWARA_ELIYA into "Nuwara Eliya". */
export function humanize(value: string): string {
  return value
    .toLowerCase()
    .split('_')
    .map((word) => word.charAt(0).toUpperCase() + word.slice(1))
    .join(' ');
}
