import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { CartProvider } from '../context/CartContext';
import { CartCheckoutPage } from '../pages/CartCheckoutPage';

describe('CartCheckoutPage', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });

  it('prompts unauthenticated visitors to sign in', () => {
    render(
      <MemoryRouter>
        <AuthProvider>
          <CartProvider>
            <CartCheckoutPage />
          </CartProvider>
        </AuthProvider>
      </MemoryRouter>,
    );

    expect(screen.getByRole('heading', { name: /sign in to view your cart/i })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /sign in/i })).toHaveAttribute('href', '/auth');
  });

  it('shows empty cart state and allows item updates, removal, and checkout', async () => {
    const user = userEvent.setup();
    localStorage.setItem('devops_store_token', 'cust-jwt');
    vi.spyOn(api, 'me').mockResolvedValue({
      id: 2,
      email: 'cust@test.local',
      fullName: 'Cust',
      role: 'CUSTOMER',
    });

    const initialCart = {
      items: [
        {
          id: 10,
          productId: 5,
          sku: 'SEC-FIDO2-KEY',
          productName: 'FIDO2 Security Key',
          imageUrl: null,
          unitPrice: 55,
          quantity: 2,
          availableStock: 10,
          lineTotal: 110,
        },
      ],
      totalItems: 2,
      subtotal: 110,
      cartSignature: 'sig-1',
    };
    const updatedCart = {
      items: [{ ...initialCart.items[0], quantity: 3, lineTotal: 165 }],
      totalItems: 3,
      subtotal: 165,
      cartSignature: 'sig-2',
    };

    const getCartSpy = vi
      .spyOn(api, 'getCart')
      .mockResolvedValueOnce(initialCart)
      .mockResolvedValueOnce({ items: [], totalItems: 0, subtotal: 0 });
    const updateSpy = vi.spyOn(api, 'updateCartItem').mockResolvedValue(updatedCart);
    const removeSpy = vi
      .spyOn(api, 'removeCartItem')
      .mockResolvedValue({ items: [], totalItems: 0, subtotal: 0 });

    render(
      <MemoryRouter initialEntries={['/cart']}>
        <AuthProvider>
          <CartProvider>
            <Routes>
              <Route path="/cart" element={<CartCheckoutPage />} />
              <Route path="/orders" element={<div>Orders Confirmed Page</div>} />
            </Routes>
          </CartProvider>
        </AuthProvider>
      </MemoryRouter>,
    );

    await waitFor(() => {
      expect(screen.getByText('FIDO2 Security Key')).toBeInTheDocument();
    });

    // Increase quantity
    await user.click(screen.getByRole('button', { name: /increase quantity for fido2 security key/i }));
    await waitFor(() => {
      expect(updateSpy).toHaveBeenCalledWith('cust-jwt', 10, 3);
      expect(screen.getByText('$165.00', { selector: 'div.text-base span:last-child' })).toBeInTheDocument();
    });

    // Checkout failure then retry reuses the same Idempotency-Key & cartSignature
    const checkoutSpy = vi
      .spyOn(api, 'checkout')
      .mockRejectedValueOnce(new Error('Insufficient stock'))
      .mockResolvedValueOnce({
        id: 1,
        orderNumber: 'ORD-ABC12345',
        customerEmail: 'cust@test.local',
        status: 'PAID',
        totalAmount: 165,
        shippingAddress: '42 Cloud Blvd',
        trackingNumber: 'TRK-999',
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
        items: [],
      });

    await user.type(screen.getByLabelText(/shipping address/i), '42 Cloud Blvd');
    await user.click(screen.getByRole('button', { name: /complete simulated checkout/i }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Insufficient stock');

    await user.click(screen.getByRole('button', { name: /complete simulated checkout/i }));
    await waitFor(() => {
      expect(screen.getByText('Orders Confirmed Page')).toBeInTheDocument();
    });
    const firstOpts = checkoutSpy.mock.calls[0][2];
    const secondOpts = checkoutSpy.mock.calls[1][2];
    expect(firstOpts?.idempotencyKey).toBeTruthy();
    expect(secondOpts?.idempotencyKey).toBe(firstOpts?.idempotencyKey);
    expect(firstOpts?.cartSignature).toBe('sig-2');
    expect(getCartSpy).toHaveBeenCalledTimes(2);

    // Verify empty cart and remove item separately
    vi.spyOn(api, 'getCart').mockResolvedValueOnce(initialCart);
    const secondView = render(
      <MemoryRouter>
        <AuthProvider>
          <CartProvider>
            <CartCheckoutPage />
          </CartProvider>
        </AuthProvider>
      </MemoryRouter>,
    );
    await waitFor(() => {
      expect(screen.getByText('FIDO2 Security Key')).toBeInTheDocument();
    });
    await user.click(screen.getByRole('button', { name: /remove fido2 security key/i }));
    await waitFor(() => {
      expect(removeSpy).toHaveBeenCalledWith('cust-jwt', 10);
      expect(screen.getByText(/your cart is empty/i)).toBeInTheDocument();
    });
    secondView.unmount();
  });

  it('creates a valid idempotency key over plain HTTP, where randomUUID is unavailable', async () => {
    const user = userEvent.setup();
    const realCrypto = globalThis.crypto;
    vi.stubGlobal('crypto', { getRandomValues: realCrypto.getRandomValues.bind(realCrypto) });
    localStorage.setItem('devops_store_token', 'cust-jwt');
    vi.spyOn(api, 'me').mockResolvedValue({
      id: 2,
      email: 'cust@test.local',
      fullName: 'Cust',
      role: 'CUSTOMER',
    });
    vi.spyOn(api, 'getCart').mockResolvedValue({
      items: [
        {
          id: 10,
          productId: 5,
          sku: 'SEC-FIDO2-KEY',
          productName: 'FIDO2 Security Key',
          imageUrl: null,
          unitPrice: 55,
          quantity: 1,
          availableStock: 10,
          lineTotal: 55,
        },
      ],
      totalItems: 1,
      subtotal: 55,
      cartSignature: 'sig-1',
    });
    const checkoutSpy = vi.spyOn(api, 'checkout').mockRejectedValue(new Error('Stop here'));

    render(
      <MemoryRouter>
        <AuthProvider>
          <CartProvider>
            <CartCheckoutPage />
          </CartProvider>
        </AuthProvider>
      </MemoryRouter>,
    );

    await user.type(await screen.findByLabelText(/shipping address/i), '42 Cloud Blvd');
    await user.click(screen.getByRole('button', { name: /complete simulated checkout/i }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Stop here');
    expect(checkoutSpy.mock.calls[0][2]?.idempotencyKey).toMatch(/^chk-[0-9a-f]{32}$/);
  });
});
