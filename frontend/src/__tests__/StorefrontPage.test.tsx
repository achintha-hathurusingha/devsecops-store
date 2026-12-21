import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { CartProvider } from '../context/CartContext';
import { StorefrontPage } from '../pages/StorefrontPage';
import type { PagedResponse, Product } from '../types';

const sampleProducts: Product[] = [
  {
    id: 5,
    sku: 'SEC-FIDO2-KEY',
    name: 'FIDO2 Security Key',
    description: 'Phishing-resistant hardware MFA.',
    price: 55,
    stockQuantity: 3,
    imageUrl: 'https://example.com/key.png',
    active: true,
    featured: true,
    lowStock: true,
    categoryId: 1,
    categoryName: 'Security Tools',
    categorySlug: 'security-tools',
  },
];

function pageOf(items: Product[], page = 0, totalPages = 1, totalElements = items.length): PagedResponse<Product> {
  return {
    items,
    page,
    size: 8,
    totalElements,
    totalPages,
    hasNext: page + 1 < totalPages,
    hasPrevious: page > 0,
    sort: 'featured',
  };
}

describe('StorefrontPage', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('loads paginated products, applies filters/sorting/pagination, and opens accessible modal', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'listCategories').mockResolvedValue([
      { id: 1, name: 'Security Tools', slug: 'security-tools', description: 'MFA keys' },
    ]);
    const searchSpy = vi
      .spyOn(api, 'searchProducts')
      .mockResolvedValueOnce(pageOf(sampleProducts, 0, 2, 12))
      .mockResolvedValueOnce(pageOf(sampleProducts, 0, 2, 12))
      .mockResolvedValueOnce(pageOf(sampleProducts, 1, 2, 12))
      .mockResolvedValueOnce(pageOf(sampleProducts, 0, 1, 1))
      .mockResolvedValue(pageOf([], 0, 0, 0));

    render(
      <MemoryRouter>
        <AuthProvider>
          <CartProvider>
            <StorefrontPage />
          </CartProvider>
        </AuthProvider>
      </MemoryRouter>,
    );

    await waitFor(() => {
      expect(screen.getByText('FIDO2 Security Key')).toBeInTheDocument();
    });
    expect(screen.getByText('12 products')).toBeInTheDocument();
    expect(screen.getByText('Low stock (3 left)')).toBeInTheDocument();

    // Category filter
    await user.click(screen.getByRole('button', { name: 'Security Tools' }));
    expect(searchSpy).toHaveBeenCalledWith(
      expect.objectContaining({ category: 'security-tools', page: 0 }),
    );

    // Next page
    await user.click(screen.getByRole('button', { name: 'Next' }));
    await waitFor(() => {
      expect(searchSpy).toHaveBeenCalledWith(expect.objectContaining({ page: 1 }));
    });
    expect(screen.getByText('Page 2 of 2')).toBeInTheDocument();

    // Featured & In Stock toggles + Sort
    await user.click(screen.getByRole('button', { name: /featured only/i }));
    await waitFor(() => {
      expect(searchSpy).toHaveBeenCalledWith(
        expect.objectContaining({ featured: true, page: 0 }),
      );
    });
    await user.click(screen.getByRole('button', { name: /in stock only/i }));
    await user.selectOptions(screen.getByLabelText('Sort products'), 'price_asc');
    await waitFor(() => {
      expect(searchSpy).toHaveBeenCalledWith(
        expect.objectContaining({ inStock: true, sort: 'price_asc', page: 0 }),
      );
    });

    // Clear filters
    await user.click(screen.getByRole('button', { name: /clear filters/i }));
    await waitFor(() => {
      expect(searchSpy).toHaveBeenCalledWith(
        expect.objectContaining({ sort: 'featured', page: 0 }),
      );
    });

    // Search + price filters leading to empty state
    await user.type(screen.getByLabelText('Search products'), 'nonexistent');
    await user.type(screen.getByLabelText('Minimum price'), '10');
    await user.type(screen.getByLabelText('Maximum price'), '99');

    await waitFor(() => {
      expect(screen.getByText(/no matching products found/i)).toBeInTheDocument();
    });
  });

  it('opens accessible product detail modal with keyboard trap, Escape close, and add-to-cart flow', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'listCategories').mockResolvedValue([]);
    vi.spyOn(api, 'searchProducts').mockResolvedValue(pageOf(sampleProducts));

    // Guest click redirects to /auth
    const guestView = render(
      <MemoryRouter initialEntries={['/']}>
        <AuthProvider>
          <CartProvider>
            <Routes>
              <Route path="/" element={<StorefrontPage />} />
              <Route path="/auth" element={<div>Auth Redirect Page</div>} />
            </Routes>
          </CartProvider>
        </AuthProvider>
      </MemoryRouter>,
    );

    await waitFor(() => {
      expect(screen.getByText('FIDO2 Security Key')).toBeInTheDocument();
    });

    const triggerButton = screen.getByRole('button', { name: 'FIDO2 Security Key' });
    await user.click(triggerButton);

    const dialog = screen.getByRole('dialog');
    expect(dialog).toBeInTheDocument();
    expect(within(dialog).getByText('Featured')).toBeInTheDocument();
    expect(within(dialog).getByText(/Low stock/i)).toBeInTheDocument();

    const closeBtn = screen.getByRole('button', { name: 'Close modal' });
    expect(closeBtn).toHaveFocus();
    const modalAddBtn = within(dialog).getByRole('button', { name: /^add to cart$/i });
    await user.tab();
    expect(modalAddBtn).toHaveFocus();
    await user.tab();
    expect(closeBtn).toHaveFocus();
    await user.tab({ shift: true });
    expect(modalAddBtn).toHaveFocus();

    await user.keyboard('{Escape}');
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(triggerButton).toHaveFocus();

    await user.click(triggerButton);
    await user.click(screen.getByRole('button', { name: 'Close modal backdrop' }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /add to cart/i }));
    await waitFor(() => {
      expect(screen.getByText('Auth Redirect Page')).toBeInTheDocument();
    });
    guestView.unmount();

    // Signed-in user adds via modal
    localStorage.setItem('devops_store_token', 'cust-jwt');
    vi.spyOn(api, 'me').mockResolvedValue({
      id: 2,
      email: 'cust@test.local',
      fullName: 'Cust',
      role: 'CUSTOMER',
    });
    vi.spyOn(api, 'getCart').mockResolvedValue({ items: [], totalItems: 0, subtotal: 0 });
    vi.spyOn(api, 'addCartItem').mockResolvedValue({ items: [], totalItems: 1, subtotal: 55 });

    render(
      <MemoryRouter>
        <AuthProvider>
          <CartProvider>
            <StorefrontPage />
          </CartProvider>
        </AuthProvider>
      </MemoryRouter>,
    );

    await waitFor(() => {
      expect(screen.getByText('FIDO2 Security Key')).toBeInTheDocument();
    });
    await user.click(screen.getByRole('button', { name: 'FIDO2 Security Key' }));
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: /^add to cart$/i }));

    expect(await screen.findByRole('status')).toHaveTextContent(
      'Added "FIDO2 Security Key" to your cart.',
    );
  });
});
