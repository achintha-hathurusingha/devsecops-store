import { Link } from 'react-router-dom';
import { BRAND } from '../brand';

export function Footer() {
  return (
    <footer className="border-t border-ink-200 bg-white">
      <div className="mx-auto flex max-w-7xl flex-col gap-3 px-4 py-8 text-sm text-ink-600 sm:flex-row sm:items-center sm:justify-between sm:px-6 lg:px-8">
        <p>{BRAND} is a student project. Please don&apos;t use real money or real personal details.</p>
        <Link to="/gear" className="py-1 font-medium text-ink-800 underline underline-offset-4">
          Old gear shop
        </Link>
      </div>
    </footer>
  );
}
