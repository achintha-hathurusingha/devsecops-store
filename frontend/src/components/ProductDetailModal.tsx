import { useEffect, useRef } from 'react';
import { X } from 'lucide-react';
import type { Product } from '../types';

interface ProductDetailModalProps {
  product: Product | null;
  onClose: () => void;
  onAddToCart: (product: Product) => void;
}

export function ProductDetailModal({ product, onClose, onAddToCart }: ProductDetailModalProps) {
  const dialogRef = useRef<HTMLDialogElement>(null);
  const closeButtonRef = useRef<HTMLButtonElement>(null);
  const previousFocusRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!product || !dialog) {
      return;
    }

    previousFocusRef.current =
      document.activeElement instanceof HTMLElement ? document.activeElement : null;

    if (typeof dialog.showModal === 'function') {
      if (!dialog.open) {
        dialog.showModal();
      }
    } else {
      dialog.setAttribute('open', '');
    }

    closeButtonRef.current?.focus();

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        onClose();
        return;
      }

      if (event.key === 'Tab') {
        const focusable = Array.from(
          dialog.querySelectorAll<HTMLElement>(
            'button:not([disabled]):not([tabindex="-1"]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
          ),
        );
        if (focusable.length === 0) {
          return;
        }
        const first = focusable[0];
        const last = focusable[focusable.length - 1];

        if (event.shiftKey && document.activeElement === first) {
          event.preventDefault();
          last.focus();
        } else if (!event.shiftKey && document.activeElement === last) {
          event.preventDefault();
          first.focus();
        }
      }
    };

    document.addEventListener('keydown', handleKeyDown);
    return () => {
      document.removeEventListener('keydown', handleKeyDown);
      if (typeof dialog.close === 'function' && dialog.open) {
        dialog.close();
      } else {
        dialog.removeAttribute('open');
      }
      previousFocusRef.current?.focus();
    };
  }, [product, onClose]);

  if (!product) {
    return null;
  }

  return (
    <dialog
      ref={dialogRef}
      aria-modal="true"
      aria-labelledby="product-detail-title"
      onCancel={(event) => {
        event.preventDefault();
        onClose();
      }}
      className="fixed inset-0 z-50 m-0 h-full max-h-none w-full max-w-none bg-slate-900/60 p-4 backdrop-blur-xs backdrop:bg-slate-900/60 backdrop:backdrop-blur-xs"
    >
      <button
        type="button"
        aria-label="Close modal backdrop"
        tabIndex={-1}
        onClick={onClose}
        className="fixed inset-0 h-full w-full cursor-default bg-transparent"
      />
      <div className="pointer-events-none relative z-10 flex min-h-full items-center justify-center">
        <div className="pointer-events-auto relative w-full max-w-lg overflow-hidden rounded-2xl bg-white shadow-xl">
          <button
            ref={closeButtonRef}
            type="button"
            onClick={onClose}
            aria-label="Close modal"
            className="absolute right-3 top-3 rounded-full bg-white/90 p-1.5 text-slate-600 hover:bg-slate-100"
          >
            <X className="h-4 w-4" />
          </button>
          {product.imageUrl && (
            <img src={product.imageUrl} alt={product.name} className="h-56 w-full object-cover" />
          )}
          <div className="p-6">
            <div className="flex items-center justify-between text-xs text-slate-500">
              <div className="flex items-center gap-2">
                <span className="font-semibold text-indigo-600">{product.categoryName}</span>
                {product.featured && (
                  <span className="rounded-full bg-amber-100 px-2 py-0.5 text-[11px] font-semibold text-amber-800">
                    Featured
                  </span>
                )}
              </div>
              <span className="font-mono">{product.sku}</span>
            </div>
            <h2 id="product-detail-title" className="mt-1 text-xl font-bold text-slate-900">
              {product.name}
            </h2>
            <p className="mt-2 text-sm leading-relaxed text-slate-600">{product.description}</p>
            <div className="mt-6 flex items-center justify-between border-t border-slate-100 pt-4">
              <div>
                <span className="text-2xl font-bold text-slate-900">
                  ${product.price.toFixed(2)}
                </span>
                <span className="ml-2 text-xs text-slate-500">
                  ({product.stockQuantity} available
                  {(product.lowStock ?? (product.stockQuantity > 0 && product.stockQuantity <= 5))
                    ? ' · Low stock'
                    : ''}
                  )
                </span>
              </div>
              <button
                type="button"
                disabled={product.stockQuantity <= 0}
                onClick={() => {
                  onAddToCart(product);
                  onClose();
                }}
                className="rounded-xl bg-indigo-600 px-5 py-2.5 text-sm font-semibold text-white hover:bg-indigo-500 disabled:bg-slate-300"
              >
                Add to Cart
              </button>
            </div>
          </div>
        </div>
      </div>
    </dialog>
  );
}
