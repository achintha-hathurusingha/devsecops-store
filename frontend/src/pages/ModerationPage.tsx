import { useCallback } from 'react';
import { ShieldAlert } from 'lucide-react';
import { api } from '../api/client';
import { DealList } from '../components/DealList';
import { useAuth } from '../context/AuthContext';

const PAGE_SIZE = 20;

export function ModerationPage() {
  const { token, isModerator, loading } = useAuth();
  const load = useCallback((page: number) => api.listDisputes(token ?? '', page, PAGE_SIZE), [token]);

  if (loading) return <p className="p-10 text-center text-ink-600">Loading...</p>;
  if (!isModerator || !token) {
    return (
      <div className="mx-auto max-w-xl px-4 py-16 text-center">
        <ShieldAlert aria-hidden="true" strokeWidth={1.5} className="mx-auto h-12 w-12 text-amber-600" />
        <h1 className="mt-4 text-3xl font-bold tracking-tight text-ink-900">Moderators only</h1>
        <p className="mt-2 text-ink-600">Sign in with a moderator account to settle disputes.</p>
      </div>
    );
  }
  return (
    <div className="mx-auto max-w-4xl px-4 py-6 sm:px-6 sm:py-8">
      <h1 className="text-2xl font-bold tracking-tight text-ink-900 sm:text-3xl">Disputes</h1>
      <p className="mt-1 text-ink-700">Longest waiting first. The site holds the money until you decide.</p>
      <DealList token={token} load={load} basePath="/moderation/deals" emptyText="No disputes are waiting." />
    </div>
  );
}
