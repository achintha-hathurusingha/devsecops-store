import { useEffect, useState, type ReactNode } from 'react';
import { Link, useParams } from 'react-router-dom';
import { ApiError, api } from '../api/client';
import { DealActions } from '../components/DealActions';
import { DealPhoto } from '../components/DealPhoto';
import { useAuth } from '../context/AuthContext';
import type { DealAction, DealActionBody, DealDetails, DealEvent } from '../types';
import { DEAL_STATUS_LABELS, describeDeadline, explainDeal, formatDateTime } from '../utils/deals';
import { formatLkr, humanize } from '../utils/format';

const boxClass = 'rounded-2xl border border-ink-200 bg-white p-5';

/** One deal, as its buyer or seller sees it, or a moderator while it is disputed. */
export function DealPage({ asModerator = false }: Readonly<{ asModerator?: boolean }>) {
  const { id } = useParams<{ id: string }>();
  const dealId = Number(id);
  const { token, loading: authLoading } = useAuth();
  const [deal, setDeal] = useState<DealDetails | null>(null);
  const [reloads, setReloads] = useState(0);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!token) return;
    let active = true;
    api
      .getDeal(token, dealId, asModerator)
      .then((loaded) => {
        if (!active) return;
        setDeal(loaded);
        setLoadError(null);
      })
      .catch((err: unknown) => {
        if (!active) return;
        const gone = err instanceof ApiError && err.status === 404;
        setLoadError(gone ? 'This deal does not exist, or it is not yours to see.' : errorText(err));
      });
    return () => {
      active = false;
    };
  }, [token, dealId, asModerator, reloads]);

  const backTo = asModerator ? '/moderation' : '/deals';
  const backLink = (
    <Link to={backTo} className="inline-block py-2 font-semibold text-brand-700 underline underline-offset-4">
      {asModerator ? 'Back to disputes' : 'Back to my deals'}
    </Link>
  );

  if (!authLoading && !token) {
    return (
      <Centered>
        <Link to="/auth" state={{ from: `/deals/${id}` }} className="font-semibold text-brand-700 underline">
          Sign in to see this deal
        </Link>
      </Centered>
    );
  }
  // After a decision a moderator can no longer load the deal, but the answer is still on screen.
  if (loadError && !deal) {
    return (
      <Centered>
        <p role="alert" className="mb-2 font-medium text-ink-900">
          {loadError}
        </p>
        {backLink}
      </Centered>
    );
  }
  if (!deal || !token) return <Centered>Loading...</Centered>;

  const act = async (action: DealAction, body?: DealActionBody) => {
    setActionError(null);
    setBusy(true);
    try {
      setDeal(await api.actOnDeal(token, dealId, action, body));
    } catch (err) {
      setActionError(errorText(err));
      // The other side may have acted first, so show what is true now.
      if (err instanceof ApiError && err.status === 409) setReloads((count) => count + 1);
    } finally {
      setBusy(false);
    }
  };

  const { summary } = deal;
  const deadline = describeDeadline(summary.status, summary.deadlineAt);

  return (
    <div className="mx-auto max-w-6xl px-4 py-6 sm:px-6 lg:px-8">
      {backLink}
      <h1 className="mt-1 break-words text-2xl font-bold tracking-tight text-ink-900 sm:text-3xl">{summary.title}</h1>
      <p className="mt-1 text-xl font-bold text-ink-900">{formatLkr(summary.priceLkr)}</p>

      <div className="mt-6 grid gap-6 lg:grid-cols-[minmax(0,5fr)_minmax(0,4fr)] lg:gap-8">
        <div className="space-y-6">
          <section aria-labelledby="status-heading" className="rounded-2xl border border-ink-900 bg-white p-5">
            <h2 id="status-heading" className="text-xl font-semibold text-ink-900">
              {DEAL_STATUS_LABELS[summary.status]}
            </h2>
            <p className="mt-1 text-ink-700">{explainDeal(summary.status, summary.role)}</p>
            {deadline && <p className="mt-2 font-semibold text-ink-900">{deadline}</p>}
            {actionError && (
              <div role="alert" className="mt-4 rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm text-rose-700">
                {actionError}
              </div>
            )}
            <div className="mt-4">
              {/* The key closes an open form as soon as the status changes. */}
              <DealActions key={summary.status} allowed={summary.actions} busy={busy} onAct={(a, b) => void act(a, b)} />
            </div>
          </section>

          <section aria-labelledby="details-heading" className={boxClass}>
            <h2 id="details-heading" className="text-lg font-semibold text-ink-900">
              Details
            </h2>
            <dl className="mt-3 divide-y divide-dashed divide-ink-300">
              <Row label="Seller" value={deal.sellerName} />
              <Row label="Buyer" value={deal.buyerName} />
              <Row label="Deliver to" value={deal.deliveryAddress} />
              <Row label="Courier" value={deal.carrier} />
              <Row label="Tracking number" value={deal.trackingNumber} />
              <Row label="Site commission" value={money(deal.commissionLkr)} />
              <Row label="Seller receives" value={money(deal.sellerReceivesLkr)} />
            </dl>
          </section>

          <History events={deal.history} />
        </div>

        <section aria-labelledby="item-heading">
          <h2 id="item-heading" className="text-lg font-semibold text-ink-900">
            What the listing promised
          </h2>
          <ItemPhotos token={token} deal={deal} />
          <dl className="mt-4 grid grid-cols-3 gap-2 text-sm">
            <Fact label="Condition" value={humanize(deal.condition)} />
            <Fact label="Battery" value={deal.batteryHealth === null ? 'Not stated' : `${deal.batteryHealth}%`} />
            <Fact label="Storage" value={`${deal.storageGb} GB`} />
          </dl>
          <p className="mt-4 whitespace-pre-line break-words text-ink-800">{deal.description}</p>
        </section>
      </div>
    </div>
  );
}

function errorText(err: unknown): string {
  const details = err instanceof ApiError && err.fieldErrors && Object.values(err.fieldErrors).join('. ');
  return details || (err instanceof Error ? err.message : 'Something went wrong');
}

const money = (amount: number | null) => (amount === null ? null : formatLkr(amount));

function Centered({ children }: Readonly<{ children: ReactNode }>) {
  return <div className="mx-auto max-w-xl px-4 py-16 text-center text-ink-600">{children}</div>;
}

/** Leaves out what this person is not allowed to see. */
function Row({ label, value }: Readonly<{ label: string; value: string | null }>) {
  if (!value) return null;
  return (
    <div className="flex justify-between gap-4 py-2.5">
      <dt className="text-ink-600">{label}</dt>
      <dd className="min-w-0 whitespace-pre-line break-words text-right font-semibold text-ink-900">{value}</dd>
    </div>
  );
}

function Fact({ label, value }: Readonly<{ label: string; value: string }>) {
  return (
    <div>
      <dt className="text-ink-600">{label}</dt>
      <dd className="font-semibold text-ink-900">{value}</dd>
    </div>
  );
}

function ItemPhotos({ token, deal }: Readonly<{ token: string; deal: DealDetails }>) {
  const { photoIds, title } = deal.summary;
  const [selected, setSelected] = useState(0);
  const index = selected < photoIds.length ? selected : 0;
  return (
    <>
      <div className="relative mt-3 aspect-[4/3] overflow-hidden rounded-2xl bg-ink-100">
        <DealPhoto
          token={token}
          deal={deal.summary}
          photoId={photoIds[index]}
          alt={`Photo ${index + 1} of ${title}`}
          fit="contain"
        />
      </div>
      {photoIds.length > 1 && (
        <div className="mt-3 flex flex-wrap gap-2">
          {photoIds.map((photoId, number) => (
            <button
              key={photoId}
              type="button"
              aria-label={`Show photo ${number + 1}`}
              aria-pressed={number === index}
              onClick={() => setSelected(number)}
              className={`min-h-11 min-w-11 rounded-xl border-2 font-semibold ${
                number === index ? 'border-ink-900 text-ink-900' : 'border-ink-200 text-ink-600 hover:border-ink-500'
              }`}
            >
              {number + 1}
            </button>
          ))}
        </div>
      )}
    </>
  );
}

function History({ events }: Readonly<{ events: DealEvent[] }>) {
  return (
    <section aria-labelledby="history-heading" className={boxClass}>
      <h2 id="history-heading" className="text-lg font-semibold text-ink-900">
        What happened
      </h2>
      <ol className="mt-3 space-y-4 border-l-2 border-ink-200 pl-4">
        {events.map((event) => (
          <li key={`${event.status}-${event.createdAt}-${event.note ?? ''}`}>
            <p className="font-semibold text-ink-900">{DEAL_STATUS_LABELS[event.status]}</p>
            <p className="text-sm text-ink-600">
              {event.actor === 'SYSTEM' ? 'Automatic' : humanize(event.actor)}, {formatDateTime(event.createdAt)}
            </p>
            {event.note && <p className="mt-1 whitespace-pre-line break-words text-ink-800">{event.note}</p>}
          </li>
        ))}
      </ol>
    </section>
  );
}
