import type { DealAction, DealRole, DealStatus } from '../types';

export const DEAL_STATUS_LABELS: Record<DealStatus, string> = {
  RESERVED: 'Waiting for payment',
  EXPIRED: 'Ended without payment',
  FUNDED: 'Paid, waiting to be sent',
  SHIPPED: 'On its way',
  DELIVERED: 'Being checked',
  DISPUTED: 'With a moderator',
  COMPLETED: 'Completed',
  REFUND_PENDING: 'Refund on its way',
  REFUNDED: 'Refunded',
};

/** What each status means for the person looking at it. */
const EXPLANATIONS: Record<DealStatus, Record<DealRole, string>> = {
  RESERVED: {
    BUYER: 'The item is reserved for you. Pay to keep it.',
    SELLER: 'Someone reserved your item. Wait until they have paid before you send anything.',
    MODERATOR: 'The buyer has not paid yet.',
  },
  EXPIRED: {
    BUYER: 'The item was not paid for, so it is back on sale.',
    SELLER: 'The buyer did not pay, so your item is back on sale.',
    MODERATOR: 'The buyer did not pay.',
  },
  FUNDED: {
    BUYER: 'The site is holding your money. The seller must now send the item, or you are refunded.',
    SELLER: 'The buyer has paid, and the site is holding the money. Send the item and add its tracking number.',
    MODERATOR: 'Paid, and waiting for the seller.',
  },
  SHIPPED: {
    BUYER: 'Tell us when it arrives, so you get time to check it.',
    SELLER: 'Waiting for the buyer to say it arrived. If they do not answer, ask a moderator to look.',
    MODERATOR: 'On its way to the buyer.',
  },
  DELIVERED: {
    BUYER: 'Check the item against the listing. If you do nothing, the seller is paid when the time ends.',
    SELLER: 'The buyer is checking the item. You are paid when they accept it or the time ends.',
    MODERATOR: 'The buyer is checking the item.',
  },
  DISPUTED: {
    BUYER: 'A moderator will decide. The site keeps holding the money until then.',
    SELLER: 'A moderator will decide. The site keeps holding the money until then.',
    MODERATOR: 'Compare what the listing promised with what each side says, then decide.',
  },
  COMPLETED: {
    BUYER: 'The deal is finished, and the seller has been credited.',
    SELLER: 'The deal is finished, and the money is in your balance.',
    MODERATOR: 'The money was released to the seller.',
  },
  REFUND_PENDING: {
    BUYER: 'Your money is on its way back to you.',
    SELLER: 'The buyer is being refunded.',
    MODERATOR: 'The buyer is being refunded.',
  },
  REFUNDED: {
    BUYER: 'You have your money back.',
    SELLER: 'The buyer was refunded. Your listing is paused, so you can check it before selling again.',
    MODERATOR: 'The buyer was refunded.',
  },
};

export function explainDeal(status: DealStatus, role: DealRole): string {
  return EXPLANATIONS[status][role];
}

const DEADLINES: Partial<Record<DealStatus, string>> = {
  RESERVED: 'Pay before',
  FUNDED: 'Send before',
  SHIPPED: 'Goes to a moderator on',
  DELIVERED: 'Seller is paid on',
};

/** Such as "Pay before 29 Dec, 15:45", or null when nothing happens by itself. */
export function describeDeadline(status: DealStatus, deadlineAt: string | null): string | null {
  const label = DEADLINES[status];
  return label && deadlineAt ? `${label} ${formatDateTime(deadlineAt)}` : null;
}

export function formatDateTime(value: string): string {
  return new Date(value).toLocaleString('en-GB', {
    day: 'numeric',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  });
}

export interface ActionInfo {
  label: string;
  /** Asked before anything that cannot be undone. */
  confirm?: string;
  /** Asks for an explanation, which both sides can read. */
  noteLabel?: string;
  danger?: boolean;
}

/** In the order they are shown. The server decides which of them a person may use. */
export const DEAL_ACTIONS: [DealAction, ActionInfo][] = [
  ['PAY', { label: 'Pay with test money' }],
  ['SHIP', { label: 'I have sent it' }],
  ['CONFIRM_DELIVERY', { label: 'It has arrived' }],
  [
    'ACCEPT',
    { label: 'Everything is right', confirm: 'This releases the money to the seller and cannot be undone.' },
  ],
  ['REPORT_PROBLEM', { label: 'Report a problem', noteLabel: 'What is wrong?', danger: true }],
  ['REPORT_DELIVERED', { label: 'Ask a moderator to look', noteLabel: 'How do you know it arrived?' }],
  ['RELEASE', { label: 'Pay the seller', noteLabel: 'Why should the seller be paid?' }],
  ['REFUND', { label: 'Refund the buyer', noteLabel: 'Why should the buyer be refunded?' }],
  ['CANCEL', { label: 'Cancel', confirm: 'This cancels the deal. Any payment is refunded.', danger: true }],
];
