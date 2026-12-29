import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { DealPage } from '../pages/DealPage';
import type { DealDetails, DealSummary } from '../types';

function deal(summary: Partial<DealSummary>, details: Partial<DealDetails> = {}): DealDetails {
  return {
    summary: {
      id: 9,
      role: 'BUYER',
      status: 'RESERVED',
      title: 'iPhone 13, blue',
      deviceType: 'PHONE',
      priceLkr: 100000,
      deadlineAt: '2026-12-29T10:30:00Z',
      actions: ['CANCEL', 'PAY'],
      photoIds: [],
      createdAt: '2026-12-29T10:00:00Z',
      ...summary,
    },
    condition: 'GOOD',
    storageGb: 128,
    batteryHealth: 87,
    description: 'Small mark on the frame',
    sellerName: 'Nimali Mobiles',
    buyerName: null,
    deliveryAddress: '12 Made-up Road',
    carrier: null,
    trackingNumber: null,
    commissionLkr: null,
    sellerReceivesLkr: null,
    history: [{ status: 'RESERVED', actor: 'BUYER', note: null, createdAt: '2026-12-29T10:00:00Z' }],
    ...details,
  };
}

function renderPage(path = '/deals/9', signedIn = true) {
  if (signedIn) {
    localStorage.setItem('devops_store_token', 'jwt');
    vi.spyOn(api, 'me').mockResolvedValue({ id: 7, email: 'n@example.com', fullName: 'N', role: 'CUSTOMER' });
  }
  render(
    <MemoryRouter initialEntries={[path]}>
      <AuthProvider>
        <Routes>
          <Route path="/deals/:id" element={<DealPage />} />
          <Route path="/moderation/deals/:id" element={<DealPage asModerator />} />
        </Routes>
      </AuthProvider>
    </MemoryRouter>,
  );
}

describe('DealPage', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('lets the buyer pay, and blocks a double click', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'getDeal').mockResolvedValue(deal({}));
    let finish: (value: DealDetails) => void = () => {};
    const pay = vi.spyOn(api, 'actOnDeal').mockImplementation(() => new Promise((resolve) => (finish = resolve)));
    renderPage();

    expect(await screen.findByRole('heading', { name: 'Waiting for payment', level: 2 })).toBeInTheDocument();
    expect(screen.getByText(/^Pay before 29 Dec/)).toBeInTheDocument();
    expect(screen.queryByText('Site commission')).not.toBeInTheDocument();
    const button = screen.getByRole('button', { name: 'Pay with test money' });
    await user.click(button);
    expect(button).toBeDisabled();
    expect(pay).toHaveBeenCalledExactlyOnceWith('jwt', 9, 'PAY', undefined);

    await act(async () => finish(deal({ status: 'FUNDED', actions: ['CANCEL'] })));
    expect(screen.getByRole('heading', { name: 'Paid, waiting to be sent', level: 2 })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Pay with test money' })).not.toBeInTheDocument();
  });

  it('asks again before releasing the money', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'getDeal').mockResolvedValue(deal({ status: 'DELIVERED', actions: ['ACCEPT', 'REPORT_PROBLEM'] }));
    const accept = vi.spyOn(api, 'actOnDeal').mockResolvedValue(deal({ status: 'COMPLETED', actions: [], deadlineAt: null }));
    renderPage();

    await user.click(await screen.findByRole('button', { name: 'Everything is right' }));
    expect(screen.getByText(/cannot be undone/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Go back' }));
    expect(accept).not.toHaveBeenCalled();

    await user.click(screen.getByRole('button', { name: 'Everything is right' }));
    await user.click(screen.getByRole('button', { name: 'Yes, everything is right' }));
    expect(await screen.findByRole('heading', { name: 'Completed', level: 2 })).toBeInTheDocument();
    expect(accept).toHaveBeenCalledExactlyOnceWith('jwt', 9, 'ACCEPT', undefined);
  });

  it('sends the tracking number and shows the seller what they receive', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'getDeal').mockResolvedValue(
      deal(
        { role: 'SELLER', status: 'FUNDED', actions: ['SHIP', 'CANCEL'] },
        { buyerName: 'Kamal Silva', commissionLkr: 5000, sellerReceivesLkr: 95000 },
      ),
    );
    const ship = vi.spyOn(api, 'actOnDeal').mockResolvedValue(deal({ role: 'SELLER', status: 'SHIPPED', actions: [] }));
    renderPage();

    expect(await screen.findByText('LKR 95,000')).toBeInTheDocument();
    expect(screen.getByText('Kamal Silva')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'I have sent it' }));
    await user.type(screen.getByLabelText('Courier'), 'Test Courier');
    await user.type(screen.getByLabelText('Tracking number'), 'TC-1');
    await user.click(screen.getByRole('button', { name: 'I have sent it' }));
    expect(ship).toHaveBeenCalledWith('jwt', 9, 'SHIP', { carrier: 'Test Courier', trackingNumber: 'TC-1' });
    expect(await screen.findByRole('heading', { name: 'On its way', level: 2 })).toBeInTheDocument();
  });

  it('shows the new status when the other side acted first', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'getDeal')
      .mockResolvedValueOnce(deal({ status: 'FUNDED', actions: ['CANCEL'] }))
      .mockResolvedValueOnce(deal({ status: 'SHIPPED', actions: ['CONFIRM_DELIVERY'] }));
    vi.spyOn(api, 'actOnDeal').mockRejectedValue(new ApiError(409, 'You cannot do this now.'));
    renderPage();

    await user.click(await screen.findByRole('button', { name: 'Cancel' }));
    await user.click(screen.getByRole('button', { name: 'Yes, cancel' }));
    expect(await screen.findByRole('heading', { name: 'On its way', level: 2 })).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('You cannot do this now.');
    expect(screen.getByRole('button', { name: 'It has arrived' })).toBeEnabled();
  });

  it('lets a moderator decide with a reason, using the moderation addresses', async () => {
    const user = userEvent.setup();
    const load = vi.spyOn(api, 'getDeal').mockResolvedValue(
      deal(
        { role: 'MODERATOR', status: 'DISPUTED', actions: ['REFUND', 'RELEASE'], deadlineAt: null, photoIds: [3, 4] },
        {
          deliveryAddress: null,
          history: [{ status: 'DISPUTED', actor: 'BUYER', note: 'The screen is cracked', createdAt: '2026-12-29T10:00:00Z' }],
        },
      ),
    );
    const photo = vi.spyOn(api, 'getDealPhoto').mockRejectedValue(new ApiError(500, 'No photo'));
    const decide = vi.spyOn(api, 'actOnDeal').mockResolvedValue(deal({ role: 'MODERATOR', status: 'REFUND_PENDING', actions: [] }));
    renderPage('/moderation/deals/9');

    expect(await screen.findByText('The screen is cracked')).toBeInTheDocument();
    expect(load).toHaveBeenCalledWith('jwt', 9, true);
    expect(screen.queryByText('Deliver to')).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Show photo 2' }));
    expect(photo).toHaveBeenLastCalledWith('jwt', 9, 4, true);
    expect(await screen.findByText('Photo could not be loaded')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Refund the buyer' }));
    await user.type(screen.getByLabelText('Why should the buyer be refunded?'), 'The photos show the damage');
    await user.click(screen.getByRole('button', { name: 'Refund the buyer' }));
    expect(decide).toHaveBeenCalledWith('jwt', 9, 'REFUND', { note: 'The photos show the damage' });
    expect(await screen.findByRole('heading', { name: 'Refund on its way', level: 2 })).toBeInTheDocument();
  });

  it('gives nothing away about a deal that is not theirs, and asks guests to sign in', async () => {
    vi.spyOn(api, 'getDeal').mockRejectedValue(new ApiError(404, 'Deal not found: 9'));
    renderPage();
    expect(await screen.findByRole('alert')).toHaveTextContent('it is not yours to see');
  });

  it('asks guests to sign in', async () => {
    renderPage('/deals/9', false);
    expect(await screen.findByRole('link', { name: 'Sign in to see this deal' })).toHaveAttribute('href', '/auth');
  });

  it('sends each action to its own address', async () => {
    const send = vi.spyOn(globalThis, 'fetch').mockImplementation(async () => new Response('{}', { status: 200 }));
    await api.actOnDeal('jwt', 9, 'REPORT_PROBLEM', { note: 'Something is wrong' });
    await api.actOnDeal('jwt', 9, 'RELEASE', { note: 'Something is wrong' });
    await api.startDeal('jwt', { listingId: 1, expectedPriceLkr: 5, deliveryAddress: 'x' }, 'key-12345');
    expect(send.mock.calls.map(([url]) => url)).toEqual([
      '/api/v1/deals/9/report-problem',
      '/api/v1/moderation/deals/9/release',
      '/api/v1/deals',
    ]);
    expect(new Headers(send.mock.calls[2][1]?.headers).get('Idempotency-Key')).toBe('key-12345');
  });
});
