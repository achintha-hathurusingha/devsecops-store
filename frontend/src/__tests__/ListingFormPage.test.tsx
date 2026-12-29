import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Link, MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { ListingFormPage } from '../pages/ListingFormPage';
import type { MyListing } from '../types';

const existingListing: MyListing = {
  id: 5,
  deviceType: 'PHONE',
  title: 'Galaxy S23 Ultra',
  brand: 'Samsung',
  model: 'SM-S918B',
  description: 'Mint condition with case',
  condition: 'GOOD',
  storageGb: 256,
  batteryHealth: 91,
  imei: '123456789012345',
  priceLkr: 210000,
  newPriceLkr: null,
  status: 'ACTIVE',
  saleState: 'FOR_SALE',
  photoIds: [],
  createdAt: '2026-12-28T10:00:00Z',
  updatedAt: '2026-12-28T10:00:00Z',
};

function renderPage(initialEntry = '/sell/listings/new', signedIn = true) {
  if (signedIn) {
    localStorage.setItem('devops_store_token', 'jwt');
    vi.spyOn(api, 'me').mockResolvedValue({
      id: 7,
      email: 'nimali@devopsstore.local',
      fullName: 'Nimali Perera',
      role: 'CUSTOMER',
    });
  }
  render(
    <MemoryRouter initialEntries={[initialEntry]}>
      <AuthProvider>
        <Routes>
          <Route path="/sell/listings" element={<p>My listings page</p>} />
          <Route path="/sell/listings/new" element={<ListingFormPage />} />
          <Route path="/sell/listings/:id/edit" element={<ListingFormPage />} />
        </Routes>
      </AuthProvider>
    </MemoryRouter>,
  );
}

describe('ListingFormPage', () => {
  const originalCreateObjectURL = URL.createObjectURL;
  const originalRevokeObjectURL = URL.revokeObjectURL;

  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
    URL.createObjectURL = originalCreateObjectURL;
    URL.revokeObjectURL = originalRevokeObjectURL;
  });

  it('asks guests to sign in', () => {
    const load = vi.spyOn(api, 'getMyListing');
    renderPage('/sell/listings/new', false);

    expect(screen.getByRole('link', { name: /sign in to continue/i })).toHaveAttribute('href', '/auth');
    expect(load).not.toHaveBeenCalled();
  });

  it('creates a phone listing with the exact payload and disables submit while sending', async () => {
    const user = userEvent.setup();
    let finishCreate: (value: MyListing) => void = () => {};
    const create = vi.spyOn(api, 'createListing').mockImplementation(
      () =>
        new Promise((resolve) => {
          finishCreate = resolve;
        }),
    );
    const get = vi.spyOn(api, 'getMyListing').mockResolvedValue(existingListing);
    renderPage();

    expect(await screen.findByRole('heading', { name: 'New listing' })).toBeInTheDocument();
    expect(screen.getByText('This is a demo. Use a made-up listing and IMEI.')).toBeInTheDocument();
    expect(screen.getByText('Dial *#06# to find it. Buyers never see the full number.')).toBeInTheDocument();

    expect(screen.getByRole('radio', { name: 'Phone' })).toBeChecked();
    await user.type(screen.getByLabelText('Title'), 'iPhone 15 Pro');
    await user.type(screen.getByLabelText('Brand'), 'Apple');
    await user.type(screen.getByLabelText('Model'), 'A3102');
    await user.selectOptions(screen.getByLabelText('Condition'), 'GOOD');
    await user.type(screen.getByLabelText('Storage (GB)'), '256');
    await user.type(screen.getByLabelText('Battery health (%), optional'), '95');
    await user.type(screen.getByLabelText('IMEI'), '111222333444555');
    await user.type(screen.getByLabelText('Price (LKR)'), '315000');
    await user.type(screen.getByLabelText('Price when new (LKR), optional'), '260000');
    await user.type(screen.getByLabelText('Description'), 'Unlocked and clean');

    const submit = screen.getByRole('button', { name: 'Publish listing' });
    await user.click(submit);
    expect(submit).toBeDisabled();

    await act(async () => finishCreate(existingListing));

    expect(await screen.findByRole('heading', { name: 'Edit listing' })).toBeInTheDocument();
    expect(get).toHaveBeenCalledWith('jwt', 5);
    expect(screen.getByRole('status')).toHaveTextContent(
      'Your listing is live. Add photos so buyers can see it.',
    );
    expect(screen.getByLabelText('Title')).toHaveValue('Galaxy S23 Ultra');
    expect(screen.getByLabelText('Price (LKR)')).toHaveValue(210000);
    expect(screen.getByRole('button', { name: 'Save changes' })).toBeEnabled();
    expect(screen.getByRole('heading', { name: 'Photos (0 of 5)' })).toBeInTheDocument();
    expect(create).toHaveBeenCalledWith('jwt', {
      deviceType: 'PHONE',
      title: 'iPhone 15 Pro',
      brand: 'Apple',
      model: 'A3102',
      condition: 'GOOD',
      storageGb: 256,
      batteryHealth: 95,
      imei: '111222333444555',
      priceLkr: 315000,
      newPriceLkr: 260000,
      description: 'Unlocked and clean',
    });
  });

  it('hides the IMEI field and sends imei null for laptops', async () => {
    const user = userEvent.setup();
    const createdLaptop: MyListing = {
      ...existingListing,
      deviceType: 'LAPTOP',
      imei: null,
    };
    const create = vi.spyOn(api, 'createListing').mockResolvedValue(createdLaptop);
    vi.spyOn(api, 'getMyListing').mockResolvedValue(createdLaptop);
    renderPage();

    await user.click(await screen.findByRole('radio', { name: 'Laptop' }));
    expect(screen.queryByLabelText('IMEI')).not.toBeInTheDocument();

    await user.type(screen.getByLabelText('Title'), 'MacBook Air M2');
    await user.type(screen.getByLabelText('Brand'), 'Apple');
    await user.type(screen.getByLabelText('Model'), 'A2681');
    await user.type(screen.getByLabelText('Storage (GB)'), '512');
    await user.type(screen.getByLabelText('Battery health (%), optional'), '92');
    await user.type(screen.getByLabelText('Price (LKR)'), '280000');
    await user.type(screen.getByLabelText('Description'), 'Lightly used');
    await user.click(screen.getByRole('button', { name: 'Publish listing' }));

    expect(await screen.findByRole('heading', { name: 'Edit listing' })).toBeInTheDocument();
    expect(create).toHaveBeenCalledWith('jwt', {
      deviceType: 'LAPTOP',
      title: 'MacBook Air M2',
      brand: 'Apple',
      model: 'A2681',
      condition: 'LIKE_NEW',
      storageGb: 512,
      batteryHealth: 92,
      imei: null,
      priceLkr: 280000,
      newPriceLkr: null,
      description: 'Lightly used',
    });
  });

  it('sends batteryHealth null when battery health is left empty', async () => {
    const user = userEvent.setup();
    const create = vi.spyOn(api, 'createListing').mockResolvedValue(existingListing);
    vi.spyOn(api, 'getMyListing').mockResolvedValue(existingListing);
    renderPage();

    await user.type(await screen.findByLabelText('Title'), 'Pixel 7a');
    await user.type(screen.getByLabelText('Brand'), 'Google');
    await user.type(screen.getByLabelText('Model'), 'GWKK3');
    await user.type(screen.getByLabelText('Storage (GB)'), '128');
    await user.type(screen.getByLabelText('IMEI'), '999888777666555');
    await user.type(screen.getByLabelText('Price (LKR)'), '98000');
    await user.type(screen.getByLabelText('Description'), 'Good condition');
    await user.click(screen.getByRole('button', { name: 'Publish listing' }));

    expect(await screen.findByRole('heading', { name: 'Edit listing' })).toBeInTheDocument();
    expect(create).toHaveBeenCalledWith(
      'jwt',
      expect.objectContaining({
        batteryHealth: null,
      }),
    );
  });

  it('preloads fields in edit mode and calls updateListing', async () => {
    const user = userEvent.setup();
    const get = vi.spyOn(api, 'getMyListing').mockResolvedValue(existingListing);
    const update = vi.spyOn(api, 'updateListing').mockResolvedValue(existingListing);
    renderPage('/sell/listings/5/edit');

    expect(await screen.findByRole('heading', { name: 'Edit listing' })).toBeInTheDocument();
    expect(get).toHaveBeenCalledWith('jwt', 5);
    expect(screen.getByRole('radio', { name: 'Phone' })).toBeChecked();
    expect(screen.getByLabelText('Title')).toHaveValue('Galaxy S23 Ultra');
    expect(screen.getByLabelText('Brand')).toHaveValue('Samsung');
    expect(screen.getByLabelText('Model')).toHaveValue('SM-S918B');
    expect(screen.getByLabelText('Condition')).toHaveValue('GOOD');
    expect(screen.getByLabelText('Storage (GB)')).toHaveValue(256);
    expect(screen.getByLabelText('Battery health (%), optional')).toHaveValue(91);
    expect(screen.getByLabelText('IMEI')).toHaveValue('123456789012345');
    expect(screen.getByLabelText('Price (LKR)')).toHaveValue(210000);
    expect(screen.getByLabelText('Description')).toHaveValue('Mint condition with case');

    await user.clear(screen.getByLabelText('Price (LKR)'));
    await user.type(screen.getByLabelText('Price (LKR)'), '199000');
    await user.click(screen.getByRole('button', { name: 'Save changes' }));

    expect(await screen.findByText('My listings page')).toBeInTheDocument();
    expect(update).toHaveBeenCalledWith('jwt', 5, {
      deviceType: 'PHONE',
      title: 'Galaxy S23 Ultra',
      brand: 'Samsung',
      model: 'SM-S918B',
      condition: 'GOOD',
      storageGb: 256,
      batteryHealth: 91,
      imei: '123456789012345',
      priceLkr: 199000,
      newPriceLkr: null,
      description: 'Mint condition with case',
    });
  });

  it('shows server field errors and keeps typed input', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'createListing').mockRejectedValue(
      new ApiError(400, 'Validation failed', {
        title: 'Title is too short',
        imei: 'IMEI already exists',
      }),
    );
    renderPage();

    await user.type(await screen.findByLabelText('Title'), 'Phone');
    await user.type(screen.getByLabelText('Brand'), 'Sony');
    await user.type(screen.getByLabelText('Model'), 'Xperia 1');
    await user.type(screen.getByLabelText('Storage (GB)'), '128');
    await user.type(screen.getByLabelText('IMEI'), '123456789012345');
    await user.type(screen.getByLabelText('Price (LKR)'), '85000');
    await user.type(screen.getByLabelText('Description'), 'Works well');
    await user.click(screen.getByRole('button', { name: 'Publish listing' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Title is too short. IMEI already exists');
    expect(screen.getByLabelText('Title')).toHaveValue('Phone');
    expect(screen.getByLabelText('Description')).toHaveValue('Works well');
    expect(screen.getByRole('button', { name: 'Publish listing' })).toBeEnabled();
  });

  it('updates stored listing from PhotoManager without overwriting typed form fields', async () => {
    const user = userEvent.setup();
    URL.createObjectURL = vi.fn(() => 'blob:photo-1');
    URL.revokeObjectURL = vi.fn();
    vi.spyOn(api, 'getMyListing').mockResolvedValue({ ...existingListing, photoIds: [101] });
    vi.spyOn(api, 'getMyListingPhoto').mockResolvedValue(new Blob(['img'], { type: 'image/jpeg' }));
    vi.spyOn(api, 'deleteListingPhoto').mockResolvedValue({ ...existingListing, photoIds: [] });

    renderPage('/sell/listings/5/edit');

    expect(await screen.findByRole('img', { name: 'Photo 1' })).toBeInTheDocument();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();

    const titleInput = screen.getByLabelText('Title');
    await user.clear(titleInput);
    await user.type(titleInput, 'Edited Galaxy S23 Ultra');

    await user.click(screen.getByRole('button', { name: 'Delete photo 1' }));

    expect(await screen.findByRole('heading', { name: 'Photos (0 of 5)' })).toBeInTheDocument();
    expect(titleInput).toHaveValue('Edited Galaxy S23 Ultra');
  });

  it('hides the form when loading the listing fails in edit mode', async () => {
    vi.spyOn(api, 'getMyListing').mockRejectedValue(new ApiError(404, 'Listing not found'));
    renderPage('/sell/listings/5/edit');

    expect(await screen.findByRole('alert')).toHaveTextContent('Listing not found');
    expect(screen.queryByRole('button', { name: 'Save changes' })).not.toBeInTheDocument();
  });

  it('starts with an empty form after going back from a new listing', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'getMyListing').mockResolvedValue(existingListing);
    localStorage.setItem('devops_store_token', 'jwt');
    vi.spyOn(api, 'me').mockResolvedValue({ id: 7, email: 'n@devopsstore.local', fullName: 'N', role: 'CUSTOMER' });
    render(
      <MemoryRouter initialEntries={['/sell/listings/5/edit']}>
        <AuthProvider>
          <Link to="/sell/listings/new">Another one</Link>
          <Routes>
            <Route path="/sell/listings/new" element={<ListingFormPage />} />
            <Route path="/sell/listings/:id/edit" element={<ListingFormPage />} />
          </Routes>
        </AuthProvider>
      </MemoryRouter>,
    );

    expect(await screen.findByLabelText('IMEI')).toHaveValue('123456789012345');
    await user.click(screen.getByRole('link', { name: 'Another one' }));

    expect(await screen.findByRole('heading', { name: 'New listing' })).toBeInTheDocument();
    expect(screen.getByLabelText('IMEI')).toHaveValue('');
    expect(screen.getByLabelText('Title')).toHaveValue('');
  });
});
