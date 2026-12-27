import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { AdminDashboardPage } from '../pages/AdminDashboardPage';
import type { Order, Product } from '../types';

const initialProduct: Product = {
  id: 1,
  sku: 'HW-K8S-NODE',
  name: 'Mini K8s Node',
  description: 'Compact x86_64 node',
  price: 499,
  stockQuantity: 4,
  imageUrl: null,
  active: true,
  featured: false,
  lowStock: true,
  categoryId: 1,
  categoryName: 'Cloud Hardware',
  categorySlug: 'cloud-hardware',
};

const initialOrder: Order = {
  id: 100,
  orderNumber: 'ORD-99887766',
  customerEmail: 'cust@devopsstore.local',
  status: 'PAID',
  totalAmount: 499,
  shippingAddress: '42 Cloud Blvd',
  trackingNumber: 'TRK-1122',
  createdAt: '2026-12-08T10:00:00Z',
  updatedAt: '2026-12-08T10:00:00Z',
  items: [],
};

describe('AdminDashboardPage', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('blocks non-admin access', () => {
    render(
      <MemoryRouter>
        <AuthProvider>
          <AdminDashboardPage />
        </AuthProvider>
      </MemoryRouter>,
    );

    expect(screen.getByRole('heading', { name: /administrator access required/i })).toBeInTheDocument();
  });

  it('manages product creation, stock, featured/active toggles, order fulfillment, and audit logs', async () => {
    const user = userEvent.setup();
    localStorage.setItem('devops_store_token', 'admin-jwt');
    vi.spyOn(api, 'me').mockResolvedValue({
      id: 1,
      email: 'admin@devopsstore.local',
      fullName: 'Store Admin',
      role: 'ADMIN',
    });
    vi.spyOn(api, 'adminListProducts').mockResolvedValue([initialProduct]);
    vi.spyOn(api, 'listCategories').mockResolvedValue([
      { id: 1, name: 'Cloud Hardware', slug: 'cloud-hardware', description: 'Nodes' },
    ]);
    vi.spyOn(api, 'adminListOrders').mockResolvedValue([initialOrder]);
    vi.spyOn(api, 'adminListAuditLogs').mockResolvedValue({
      items: [
        {
          id: 1,
          actorEmail: 'admin@devopsstore.local',
          action: 'PRODUCT_CREATED',
          entityType: 'PRODUCT',
          entityId: 1,
          correlationId: 'corr-1',
          details: 'sku=HW-K8S-NODE',
          createdAt: '2026-12-08T10:00:00Z',
        },
      ],
      page: 0,
      size: 10,
      totalElements: 1,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
      sort: 'created_at_desc',
    });
    const createSpy = vi.spyOn(api, 'adminCreateProduct').mockResolvedValue({
      ...initialProduct,
      id: 2,
      sku: 'HW-RPI5-8G',
      name: 'Raspberry Pi 5',
      featured: true,
    });
    vi.spyOn(api, 'adminUpdateStock').mockResolvedValue({
      ...initialProduct,
      stockQuantity: 9,
      lowStock: false,
    });
    const featuredSpy = vi.spyOn(api, 'adminUpdateFeatured').mockResolvedValue({
      ...initialProduct,
      featured: true,
    });
    vi.spyOn(api, 'adminUpdateProduct').mockResolvedValue({
      ...initialProduct,
      active: false,
    });
    vi.spyOn(api, 'adminUpdateOrderStatus').mockResolvedValue({
      ...initialOrder,
      status: 'SHIPPED',
    });

    render(
      <MemoryRouter>
        <AuthProvider>
          <AdminDashboardPage />
        </AuthProvider>
      </MemoryRouter>,
    );

    await waitFor(() => {
      expect(screen.getByText('Mini K8s Node')).toBeInTheDocument();
    });
    expect(screen.getByText('$499.00', { selector: 'p' })).toBeInTheDocument();
    expect(screen.getByText('PRODUCT_CREATED')).toBeInTheDocument();

    // Create product with featured checkbox
    await user.type(screen.getByPlaceholderText(/sku/i), 'HW-RPI5-8G');
    await user.type(screen.getByPlaceholderText(/product name/i), 'Raspberry Pi 5');
    await user.type(screen.getByPlaceholderText(/short product description/i), 'ARM64 edge board');
    await user.click(screen.getByLabelText(/featured product/i));
    await user.click(screen.getByRole('button', { name: /create product/i }));
    await waitFor(() => {
      expect(createSpy).toHaveBeenCalledWith(
        'admin-jwt',
        expect.objectContaining({ sku: 'HW-RPI5-8G', featured: true }),
      );
      expect(screen.getByRole('status')).toHaveTextContent('Product created and cache refreshed.');
    });

    // Adjust stock +5
    await user.click(screen.getByRole('button', { name: '+5' }));
    expect(await screen.findByRole('status')).toHaveTextContent('Updated stock for HW-K8S-NODE to 9.');

    // Toggle featured status
    await user.click(screen.getByRole('button', { name: /toggle featured status for hw-k8s-node/i }));
    await waitFor(() => {
      expect(featuredSpy).toHaveBeenCalledWith('admin-jwt', 1, true);
      expect(screen.getByRole('status')).toHaveTextContent('Product HW-K8S-NODE featured.');
    });

    // Toggle product active status
    await user.click(screen.getByRole('button', { name: /toggle active status for hw-k8s-node/i }));
    expect(await screen.findByRole('status')).toHaveTextContent('Product HW-K8S-NODE marked inactive.');

    // Update order status
    await user.selectOptions(
      screen.getByLabelText('Order status for ORD-99887766'),
      'SHIPPED',
    );
    expect(await screen.findByRole('status')).toHaveTextContent('Order ORD-99887766 marked as SHIPPED.');
  });

  it('excludes cancelled orders from revenue, refreshes stock on cancel, and offers only valid statuses', async () => {
    const user = userEvent.setup();
    localStorage.setItem('devops_store_token', 'admin-jwt');
    vi.spyOn(api, 'me').mockResolvedValue({
      id: 1,
      email: 'admin@devopsstore.local',
      fullName: 'Store Admin',
      role: 'ADMIN',
    });
    vi.spyOn(api, 'adminListProducts')
      .mockResolvedValueOnce([initialProduct])
      .mockResolvedValue([{ ...initialProduct, stockQuantity: 77 }]);
    vi.spyOn(api, 'listCategories').mockResolvedValue([]);
    vi.spyOn(api, 'adminListOrders').mockResolvedValue([
      { ...initialOrder, totalAmount: 100 },
      { ...initialOrder, id: 101, orderNumber: 'ORD-SHIPPED1', status: 'SHIPPED', totalAmount: 30 },
    ]);
    vi.spyOn(api, 'adminListAuditLogs').mockResolvedValue({
      items: [],
      page: 0,
      size: 10,
      totalElements: 0,
      totalPages: 0,
      hasNext: false,
      hasPrevious: false,
      sort: 'created_at_desc',
    });
    vi.spyOn(api, 'adminUpdateOrderStatus').mockResolvedValue({
      ...initialOrder,
      totalAmount: 100,
      status: 'CANCELLED',
    });

    render(
      <MemoryRouter>
        <AuthProvider>
          <AdminDashboardPage />
        </AuthProvider>
      </MemoryRouter>,
    );

    expect(await screen.findByText('$130.00')).toBeInTheDocument();
    const shipped = screen.getByLabelText<HTMLSelectElement>('Order status for ORD-SHIPPED1');
    expect([...shipped.options].map((o) => o.value)).toEqual(['SHIPPED', 'DELIVERED']);

    await user.selectOptions(screen.getByLabelText('Order status for ORD-99887766'), 'CANCELLED');

    expect(await screen.findByText('$30.00', { selector: 'p' })).toBeInTheDocument();
    expect(await screen.findByText('77')).toBeInTheDocument();
    expect(screen.getByLabelText('Order status for ORD-99887766')).toBeDisabled();
  });

  it('displays error banner when admin data fails to load', async () => {
    localStorage.setItem('devops_store_token', 'admin-jwt');
    vi.spyOn(api, 'me').mockResolvedValue({
      id: 1,
      email: 'admin@devopsstore.local',
      fullName: 'Store Admin',
      role: 'ADMIN',
    });
    vi.spyOn(api, 'adminListProducts').mockRejectedValue(new Error('Forbidden'));
    vi.spyOn(api, 'listCategories').mockResolvedValue([]);
    vi.spyOn(api, 'adminListOrders').mockResolvedValue([]);
    vi.spyOn(api, 'adminListAuditLogs').mockResolvedValue({
      items: [],
      page: 0,
      size: 10,
      totalElements: 0,
      totalPages: 0,
      hasNext: false,
      hasPrevious: false,
      sort: 'created_at_desc',
    });

    render(
      <MemoryRouter>
        <AuthProvider>
          <AdminDashboardPage />
        </AuthProvider>
      </MemoryRouter>,
    );

    expect(await screen.findByRole('alert')).toHaveTextContent('Forbidden');
  });
});
