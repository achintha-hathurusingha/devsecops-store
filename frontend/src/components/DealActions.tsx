import { useState, type FormEvent } from 'react';
import type { DealAction, DealActionBody } from '../types';
import { DEAL_ACTIONS, type ActionInfo } from '../utils/deals';
import { fieldClass, primaryButtonClass, secondaryButtonClass } from '../utils/styles';
import { Field } from './Field';

interface DealActionsProps {
  allowed: DealAction[];
  busy: boolean;
  onAct: (action: DealAction, body?: DealActionBody) => void;
}

/** One button per allowed action. Those that need details or a second thought open first. */
export function DealActions({ allowed, busy, onAct }: Readonly<DealActionsProps>) {
  const [open, setOpen] = useState<DealAction | null>(null);
  const available = DEAL_ACTIONS.filter(([action]) => allowed.includes(action));
  const opened = available.find(([action]) => action === open);

  if (available.length === 0) return null;
  if (opened) {
    const [action, info] = opened;
    return (
      <ActionForm
        action={action}
        info={info}
        busy={busy}
        onCancel={() => setOpen(null)}
        onSubmit={(body) => onAct(action, body)}
      />
    );
  }
  return (
    <div className="flex flex-wrap gap-3">
      {available.map(([action, info], index) => {
        const needsMore = action === 'SHIP' || Boolean(info.confirm) || Boolean(info.noteLabel);
        return (
          <button
            key={action}
            type="button"
            disabled={busy}
            onClick={() => (needsMore ? setOpen(action) : onAct(action))}
            className={index === 0 && !info.danger ? primaryButtonClass : `${secondaryButtonClass} py-2.5`}
          >
            {info.label}
          </button>
        );
      })}
    </div>
  );
}

interface ActionFormProps {
  action: DealAction;
  info: ActionInfo;
  busy: boolean;
  onCancel: () => void;
  onSubmit: (body?: DealActionBody) => void;
}

function ActionForm({ action, info, busy, onCancel, onSubmit }: Readonly<ActionFormProps>) {
  const [note, setNote] = useState('');
  const [carrier, setCarrier] = useState('');
  const [trackingNumber, setTrackingNumber] = useState('');

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    if (action === 'SHIP') onSubmit({ carrier, trackingNumber });
    else onSubmit(info.noteLabel ? { note } : undefined);
  };

  return (
    <form onSubmit={handleSubmit} className="space-y-4">
      {info.confirm && <p className="font-medium text-ink-900">{info.confirm}</p>}
      {info.noteLabel && (
        <Field id="deal-note" label={info.noteLabel} hint="The buyer, the seller and the moderator can all read this.">
          <textarea
            id="deal-note"
            required
            minLength={10}
            maxLength={400}
            rows={3}
            value={note}
            onChange={(e) => setNote(e.target.value)}
            aria-describedby="deal-note-hint"
            className={fieldClass}
          />
        </Field>
      )}
      {action === 'SHIP' && (
        <>
          <Field id="deal-carrier" label="Courier">
            <input
              id="deal-carrier"
              required
              maxLength={80}
              value={carrier}
              onChange={(e) => setCarrier(e.target.value)}
              className={fieldClass}
            />
          </Field>
          <Field id="deal-tracking" label="Tracking number">
            <input
              id="deal-tracking"
              required
              maxLength={80}
              value={trackingNumber}
              onChange={(e) => setTrackingNumber(e.target.value)}
              className={fieldClass}
            />
          </Field>
        </>
      )}
      <div className="flex flex-wrap gap-3">
        <button type="submit" disabled={busy} className={primaryButtonClass}>
          {info.confirm ? `Yes, ${info.label.toLowerCase()}` : info.label}
        </button>
        <button type="button" disabled={busy} onClick={onCancel} className={`${secondaryButtonClass} py-2.5`}>
          Go back
        </button>
      </div>
    </form>
  );
}
