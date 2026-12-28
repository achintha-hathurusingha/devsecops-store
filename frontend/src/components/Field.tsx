import type { ReactNode } from 'react';

interface FieldProps {
  /** The id of the input inside. A hint gets the id "{id}-hint", for aria-describedby. */
  id: string;
  label: string;
  hint?: ReactNode;
  children: ReactNode;
}

export function Field({ id, label, hint, children }: Readonly<FieldProps>) {
  return (
    <div>
      <label htmlFor={id} className="mb-1 block text-sm font-semibold text-ink-800">
        {label}
      </label>
      {children}
      {hint && (
        <p id={`${id}-hint`} className="mt-1 text-sm text-ink-600">
          {hint}
        </p>
      )}
    </div>
  );
}
