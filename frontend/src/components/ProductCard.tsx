import { ShoppingBag, Star } from 'lucide-react';
import type { Product } from '../types';

interface ProductCardProps {
  product: Product;
  onAddToCart: (product: Product) => void;
  onSelect: (product: Product) => void;
  busy?: boolean;
}

export function ProductCard({ product, onAddToCart, onSelect, busy = false }: ProductCardProps) {
  const outOfStock = product.stockQuantity <= 0;
  const lowStock = product.lowStock ?? (product.stockQuantity > 0 && product.stockQuantity <= 5);

  let stockLabel = `${product.stockQuantity} in stock`;
  let stockClass = 'text-emerald-700';
  if (outOfStock) {
    stockLabel = 'Out of stock';
    stockClass = 'font-semibold text-rose-600';
  } else if (lowStock) {
    stockLabel = `Low stock (${product.stockQuantity} left)`;
    stockClass = 'font-semibold text-amber-700';
  }

  return (
    <article
      data-testid={`product-card-${product.sku}`}
      className="group flex flex-col overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-xs transition hover:-translate-y-0.5 hover:shadow-md"
    >
      <button
        type="button"
        onClick={() => onSelect(product)}
        className="relative aspect-4/3 w-full overflow-hidden bg-slate-100 text-left"
      >
        {product.imageUrl ? (
          <img
            src={product.imageUrl}
            alt={product.name}
            className="h-full w-full object-cover transition duration-300 group-hover:scale-105"
            loading="lazy"
          />
        ) : (
          <div className="flex h-full items-center justify-center text-sm font-medium text-slate-400">
            {product.sku}
          </div>
        )}
        <span className="absolute left-3 top-3 rounded-full bg-white/90 px-2.5 py-1 text-xs font-medium text-slate-700 backdrop-blur">
          {product.categoryName}
        </span>
        {product.featured && (
          <span className="absolute right-3 top-3 inline-flex items-center gap-1 rounded-full bg-amber-500/95 px-2.5 py-1 text-xs font-semibold text-white shadow-xs">
            <Star className="h-3 w-3 fill-current" />
            Featured
          </span>
        )}
      </button>

      <div className="flex flex-1 flex-col p-4">
        <div className="mb-1 flex items-center justify-between gap-2 text-xs text-slate-500">
          <span className="font-mono">{product.sku}</span>
          <span className={stockClass}>{stockLabel}</span>
        </div>

        <button
          type="button"
          onClick={() => onSelect(product)}
          className="text-left text-base font-semibold text-slate-900 hover:text-indigo-600"
        >
          {product.name}
        </button>

        <p className="mt-1.5 line-clamp-2 flex-1 text-sm text-slate-600">{product.description}</p>

        <div className="mt-4 flex items-center justify-between border-t border-slate-100 pt-3">
          <span className="text-lg font-bold text-slate-900">${product.price.toFixed(2)}</span>
          <button
            type="button"
            disabled={outOfStock || busy}
            onClick={() => onAddToCart(product)}
            className="inline-flex items-center gap-1.5 rounded-lg bg-indigo-600 px-3 py-2 text-xs font-semibold text-white transition hover:bg-indigo-500 disabled:cursor-not-allowed disabled:bg-slate-300"
          >
            <ShoppingBag className="h-3.5 w-3.5" />
            {outOfStock ? 'Unavailable' : 'Add to cart'}
          </button>
        </div>
      </div>
    </article>
  );
}
