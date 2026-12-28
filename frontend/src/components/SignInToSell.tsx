import { Link } from 'react-router-dom';
import { Store } from 'lucide-react';
import { primaryButtonClass } from '../utils/styles';

export function SignInToSell({ title }: Readonly<{ title: string }>) {
  return (
    <div className="mx-auto max-w-xl px-4 py-16 text-center">
      <Store aria-hidden="true" strokeWidth={1.5} className="mx-auto h-12 w-12 text-brand-600" />
      <h1 className="mt-4 text-3xl font-bold tracking-tight text-ink-900">{title}</h1>
      <p className="mt-2 text-ink-600">Sign in first. The same account can buy and sell.</p>
      <Link to="/auth" className={`mt-6 ${primaryButtonClass}`}>
        Sign in to continue
      </Link>
    </div>
  );
}
