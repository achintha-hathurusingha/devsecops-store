import { expect, test } from '@playwright/test';

test.describe('Modern DevOps Store E2E', () => {
  test('customer can browse, filter, register, add to cart, checkout, and track order', async ({
    page,
  }) => {
    const uniqueEmail = `e2e-${Date.now()}@devopsstore.local`;

    // 1. Load storefront and verify seeded catalogue
    await page.goto('/gear');
    await expect(page.getByText('Mini Homelab K8s Node (32GB RAM)')).toBeVisible();

    // 2. Search filter (matches name and SKU)
    await page.getByLabel('Search products').fill('DEV-MECH-75');
    await expect(page.getByText('Tactile 75% Mechanical Keyboard')).toBeVisible();
    await expect(page.getByText('Mini Homelab K8s Node (32GB RAM)')).toBeHidden();

    // 3. Register a new customer
    await page.getByRole('link', { name: /sign in/i }).click();
    await page.getByRole('button', { name: /create an account/i }).click();
    await page.getByLabel(/full name/i).fill('Playwright Tester');
    await page.getByLabel(/email address/i).fill(uniqueEmail);
    await page.getByLabel(/password/i).fill('PlaywrightPass123!');
    await page.getByRole('button', { name: /create account/i }).click();

    await expect(page.getByText('Playwright Tester')).toBeVisible();

    // 4. Add product to cart
    const card = page.getByTestId('product-card-DEV-MECH-75');
    await card.getByRole('button', { name: /add to cart/i }).click();
    await expect(page.getByTestId('cart-badge')).toHaveText('1');

    // 5. Checkout
    await page.getByRole('link', { name: /shopping cart/i }).click();
    await page.getByLabel(/shipping address/i).fill('100 Pipeline Street, Moratuwa');
    await page.getByRole('button', { name: /complete simulated checkout/i }).click();

    // 6. Verify order confirmation & tracking
    await expect(page.getByText(/order ord-/i)).toBeVisible();
    await page.getByRole('button', { name: /^track$/i }).click();
    await expect(page.getByText('PAID').first()).toBeVisible();
  });

  test('admin can manage inventory stock and update order status', async ({ page }) => {
    const adminEmail = process.env.E2E_ADMIN_EMAIL || 'admin@devopsstore.local';
    const adminPassword = process.env.E2E_ADMIN_PASSWORD;
    test.skip(!adminPassword, 'E2E_ADMIN_PASSWORD must be provided to run admin E2E test');

    // 1. Sign in as admin
    await page.goto('/auth');
    await page.getByLabel(/email address/i).fill(adminEmail);
    await page.getByLabel(/password/i).fill(adminPassword!);
    await page.getByRole('button', { name: /^sign in$/i }).click();

    // 2. Navigate to Admin Dashboard and verify KPI cards and tables
    await page.getByRole('link', { name: /^admin$/i }).click();
    await expect(page.getByRole('heading', { name: /admin operations dashboard/i })).toBeVisible();
    await expect(page.getByText('Catalog SKUs')).toBeVisible();
    await expect(page.getByText('Gross Revenue')).toBeVisible();

    // 3. Adjust stock for first product
    const firstRow = page.locator('tbody tr').first();
    const stockCell = firstRow.locator('td').nth(4);
    const initialStock = Number((await stockCell.locator('span').textContent())?.trim());
    await stockCell.getByRole('button', { name: '+5' }).click();
    await expect(stockCell.locator('span')).toHaveText(String(initialStock + 5));

    // 4. Update first order status to SHIPPED (if an order exists)
    const orderSelect = page.locator('select[aria-label^="Order status for "]').first();
    await expect(orderSelect).toBeVisible();
    await orderSelect.selectOption('SHIPPED');
    await expect(page.getByText(/marked as SHIPPED/i)).toBeVisible();
  });
});
