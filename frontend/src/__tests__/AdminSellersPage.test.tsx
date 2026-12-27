import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { AdminSellersPage } from '../pages/AdminSellersPage';
import type { PagedResponse, Role, SellerReview } from '../types';

const review: SellerReview = {
  applicantName: 'Nimali Perera',
  applicantEmail: 'nimali@devopsstore.local',
  profile: {
    id: 3,
    displayName: 'Nimali Mobiles',
    district: 'GALLE',
    phone: '0700000000',
    bio: 'Used phones',
    status: 'PENDING',
    rejectionReason: null,
    submittedAt: '2026-12-28T10:00:00Z',
    decidedAt: null,
  },
};

function paged(items: SellerReview[], page = 0, totalPages = 1): PagedResponse<SellerReview> {
  return {
    items,
    page,
    size: 20,
    totalElements: items.length,
    totalPages,
    hasNext: page + 1 < totalPages,
    hasPrevious: page > 0,
    sort: 'submitted_at_asc',
  };
}

function renderPage(role: Role = 'ADMIN') {
  localStorage.setItem('devops_store_token', 'jwt');
  vi.spyOn(api, 'me').mockResolvedValue({ id: 1, email: 'a@devopsstore.local', fullName: 'A', role });
  render(
    <MemoryRouter>
      <AuthProvider>
        <AdminSellersPage />
      </AuthProvider>
    </MemoryRouter>,
  );
}

describe('AdminSellersPage', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('blocks customers without asking the server', async () => {
    const list = vi.spyOn(api, 'adminListSellers');
    renderPage('CUSTOMER');

    expect(screen.queryByRole('heading', { name: /administrator access required/i })).not.toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: /administrator access required/i })).toBeInTheDocument();
    expect(list).not.toHaveBeenCalled();
  });

  it('approves an application and refreshes the list', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'adminListSellers').mockResolvedValueOnce(paged([review])).mockResolvedValue(paged([]));
    const approve = vi
      .spyOn(api, 'adminApproveSeller')
      .mockResolvedValue({ ...review, profile: { ...review.profile, status: 'APPROVED' } });
    renderPage();

    await user.click(await screen.findByRole('button', { name: 'Approve Nimali Mobiles' }));

    expect(await screen.findByRole('status')).toHaveTextContent('Nimali Mobiles was approved.');
    expect(await screen.findByText('No pending applications.')).toBeInTheDocument();
    expect(approve).toHaveBeenCalledWith('jwt', 3);
  });

  it('needs a reason to reject, and reports a decision someone else made first', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'adminListSellers').mockResolvedValue(paged([review]));
    const reject = vi
      .spyOn(api, 'adminRejectSeller')
      .mockRejectedValue(new ApiError(409, 'This application has already been decided'));
    renderPage();

    const button = await screen.findByRole('button', { name: 'Reject Nimali Mobiles' });
    await user.click(button);
    expect(reject).not.toHaveBeenCalled();

    await user.type(screen.getByLabelText('Reason for rejecting Nimali Mobiles'), 'Unclear');
    await user.click(button);
    expect(await screen.findByRole('alert')).toHaveTextContent('already been decided');
    expect(reject).toHaveBeenCalledWith('jwt', 3, 'Unclear');
  });

  it('switches status and moves between pages', async () => {
    const user = userEvent.setup();
    const list = vi
      .spyOn(api, 'adminListSellers')
      .mockImplementation(async (_token, params) => paged([review], params.page, 2));
    renderPage();

    await user.click(await screen.findByRole('button', { name: 'Next' }));
    expect(await screen.findByText('Page 2 of 2')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Previous' }));
    expect(await screen.findByText('Page 1 of 2')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Rejected' }));
    await waitFor(() =>
      expect(list).toHaveBeenLastCalledWith('jwt', { status: 'REJECTED', page: 0, size: 20 }),
    );
  });

  it('ignores a slow answer for a tab the admin already left', async () => {
    const user = userEvent.setup();
    let answerPending: (value: PagedResponse<SellerReview>) => void = () => {};
    vi.spyOn(api, 'adminListSellers').mockImplementation((_token, params) =>
      params.status === 'PENDING'
        ? new Promise((resolve) => {
            answerPending = resolve;
          })
        : Promise.resolve(paged([])),
    );
    renderPage();

    await user.click(await screen.findByRole('button', { name: 'Approved' }));
    expect(await screen.findByText('No approved applications.')).toBeInTheDocument();
    await act(async () => answerPending(paged([review])));

    expect(screen.queryByText('Nimali Mobiles')).not.toBeInTheDocument();
  });

  it('keeps the new tab when a decision finishes after the admin switched', async () => {
    const user = userEvent.setup();
    let finishApproval: (value: SellerReview) => void = () => {};
    vi.spyOn(api, 'adminListSellers').mockImplementation(async (_token, params) =>
      paged(params.status === 'PENDING' ? [review] : []),
    );
    vi.spyOn(api, 'adminApproveSeller').mockImplementation(
      () =>
        new Promise((resolve) => {
          finishApproval = resolve;
        }),
    );
    renderPage();

    await user.click(await screen.findByRole('button', { name: 'Approve Nimali Mobiles' }));
    await user.click(screen.getByRole('button', { name: 'Rejected' }));
    expect(await screen.findByText('No rejected applications.')).toBeInTheDocument();
    await act(async () => finishApproval({ ...review, profile: { ...review.profile, status: 'APPROVED' } }));

    expect(await screen.findByRole('status')).toHaveTextContent('was approved');
    expect(screen.getByText('No rejected applications.')).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Nimali Mobiles' })).not.toBeInTheDocument();
  });

  it('can retry the next page after it failed to load', async () => {
    const user = userEvent.setup();
    const list = vi
      .spyOn(api, 'adminListSellers')
      .mockResolvedValueOnce(paged([review], 0, 2))
      .mockRejectedValueOnce(new ApiError(500, 'Server is down'))
      .mockResolvedValue(paged([review], 1, 2));
    renderPage();

    await user.click(await screen.findByRole('button', { name: 'Next' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Server is down');
    await user.click(screen.getByRole('button', { name: 'Next' }));

    expect(await screen.findByText('Page 2 of 2')).toBeInTheDocument();
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
    expect(list).toHaveBeenLastCalledWith('jwt', { status: 'PENDING', page: 1, size: 20 });
  });
});
