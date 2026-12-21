import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { ProductCard } from '../components/ProductCard';
import type { Product } from '../types';

const sampleProduct: Product = {
  id: 1,
  sku: 'HW-K8S-NODE',
  name: 'Mini Homelab K8s Node',
  description: 'Compact x86_64 node for homelabs.',
  price: 499,
  stockQuantity: 10,
  imageUrl: null,
  active: true,
  featured: false,
  lowStock: false,
  categoryId: 1,
  categoryName: 'Cloud Hardware',
  categorySlug: 'cloud-hardware',
};

describe('ProductCard', () => {
  it('renders product details and fires add-to-cart callback', async () => {
    const user = userEvent.setup();
    const onAdd = vi.fn();
    const onSelect = vi.fn();

    render(<ProductCard product={sampleProduct} onAddToCart={onAdd} onSelect={onSelect} />);

    expect(screen.getByText('Mini Homelab K8s Node')).toBeInTheDocument();
    expect(screen.getByText('$499.00')).toBeInTheDocument();
    expect(screen.getByText('10 in stock')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /add to cart/i }));
    expect(onAdd).toHaveBeenCalledWith(sampleProduct);
  });

  it('shows Featured and Low stock badges when applicable', () => {
    render(
      <ProductCard
        product={{ ...sampleProduct, featured: true, stockQuantity: 3, lowStock: true }}
        onAddToCart={vi.fn()}
        onSelect={vi.fn()}
      />,
    );

    expect(screen.getByText('Featured')).toBeInTheDocument();
    expect(screen.getByText('Low stock (3 left)')).toBeInTheDocument();
  });

  it('disables button when product is out of stock', () => {
    render(
      <ProductCard
        product={{ ...sampleProduct, stockQuantity: 0, lowStock: false }}
        onAddToCart={vi.fn()}
        onSelect={vi.fn()}
      />,
    );

    expect(screen.getByText('Out of stock')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /unavailable/i })).toBeDisabled();
  });
});
