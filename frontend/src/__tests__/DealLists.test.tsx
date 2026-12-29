import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import type { ReactElement } from 'react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { AdminLedgerPage } from '../pages/AdminLedgerPage';
import { DealsPage } from '../pages/DealsPage';
import { ModerationPage } from '../pages/ModerationPage';
import type { DealSummary, PagedResponse, Role } from '../types';

const bought: DealSummary = {
  id: 9,
  role: 'BUYER',
  status: 'SHIPPED',
  title: 'iPhone 13, blue',
  deviceType: 'PHONE',
  priceLkr: 100000,
  deadlineAt: null,
  actions: [],
  photoIds: [],
  createdAt: '2026-12-29T10:00:00Z',
};

function paged(items: DealSummary[], page = 0, totalPages = 1): PagedResponse<DealSummary> {
  return {
    items,
    page,
    size: 10,
    totalElements: items.length,
    totalPages,
    hasNext: page + 1 < totalPages,
    hasPrevious: page > 0,
    sort: 'newest',
  };
}

function renderAs(role: Role | null, page: ReactElement) {
  if (role) {
    localStorage.setItem('devops_store_token', 'jwt');
    vi.spyOn(api, 'me').mockResolvedValue({ id: 7, email: 'n@example.com', fullName: 'N', role });
  }
  render(
    <MemoryRouter>
      <AuthProvider>{page}</AuthProvider>
    </MemoryRouter>,
  );
}

describe('deal lists', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('shows what I am buying and selling, with my balance', async () => {
    const user = userEvent.setup();
    const list = vi
      .spyOn(api, 'listDeals')
      .mockImplementation(async (_token, role, page) => (role === 'BUYER' ? paged([bought], page, 2) : paged([])));
    vi.spyOn(api, 'getSellerBalance').mockResolvedValue({ owedLkr: 95000 });
    renderAs('CUSTOMER', <DealsPage />);

    expect(await screen.findByRole('link', { name: /iPhone 13, blue/ })).toHaveAttribute('href', '/deals/9');
    expect(screen.getByText('On its way')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Next' }));
    expect(await screen.findByText('Page 2 of 2')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Selling' }));
    expect(await screen.findByText('Nobody has bought from you yet.')).toBeInTheDocument();
    expect(await screen.findByText('LKR 95,000')).toBeInTheDocument();
    expect(list).toHaveBeenLastCalledWith('jwt', 'SELLER', 0, 10);
  });

  it('asks guests to sign in, and reports a failure', async () => {
    renderAs(null, <DealsPage />);
    expect(await screen.findByRole('link', { name: 'Sign in to continue' })).toHaveAttribute('href', '/auth');
  });

  it('reports a list that fails to load', async () => {
    vi.spyOn(api, 'listDeals').mockRejectedValue(new ApiError(500, 'Server is down'));
    renderAs('CUSTOMER', <DealsPage />);
    expect(await screen.findByRole('alert')).toHaveTextContent('Server is down');
  });

  it('shows disputes to moderators only', async () => {
    const list = vi
      .spyOn(api, 'listDisputes')
      .mockResolvedValue(paged([{ ...bought, role: 'MODERATOR', status: 'DISPUTED' }]));
    renderAs('MODERATOR', <ModerationPage />);
    expect(await screen.findByRole('link', { name: /iPhone 13, blue/ })).toHaveAttribute('href', '/moderation/deals/9');
    expect(list).toHaveBeenCalledWith('jwt', 0, 20);
  });

  it('keeps customers out of disputes and the ledger', async () => {
    const disputes = vi.spyOn(api, 'listDisputes');
    const ledger = vi.spyOn(api, 'adminGetLedger');
    renderAs(
      'CUSTOMER',
      <>
        <ModerationPage />
        <AdminLedgerPage />
      </>,
    );
    expect(await screen.findByRole('heading', { name: 'Moderators only' })).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: 'Administrators only' })).toBeInTheDocument();
    expect(disputes).not.toHaveBeenCalled();
    expect(ledger).not.toHaveBeenCalled();
  });

  it.each([
    [true, 'The books balance: LKR 200,000 on each side.'],
    [false, 'The books do not balance. 1 transaction(s) are wrong.'],
  ])('tells an administrator whether the books balance (%s)', async (balanced, message) => {
    vi.spyOn(api, 'adminGetLedger').mockResolvedValue({
      accounts: [{ code: 'COMMISSION', name: 'Commission earned', balanceLkr: 5000 }],
      totalDebitsLkr: 200000,
      totalCreditsLkr: 200000,
      unbalancedTransactions: balanced ? 0 : 1,
      balanced,
    });
    renderAs('ADMIN', <AdminLedgerPage />);
    expect(await screen.findByRole('status')).toHaveTextContent(message);
    expect(screen.getByText('LKR 5,000')).toBeInTheDocument();
  });
});
