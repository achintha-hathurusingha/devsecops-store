import { act, fireEvent, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { ListingFormPage } from '../pages/ListingFormPage';
import { MyListingsPage } from '../pages/MyListingsPage';
import type { MyListing } from '../types';
import { shrinkPhoto } from '../utils/photo';

vi.mock('../utils/photo', () => ({ shrinkPhoto: vi.fn() }));

const created: MyListing = {
  id: 5,
  deviceType: 'PHONE',
  title: 'iPhone 13, blue',
  brand: 'Apple',
  model: 'A2633',
  description: 'Works well',
  condition: 'LIKE_NEW',
  storageGb: 128,
  batteryHealth: null,
  imei: '123456789012345',
  priceLkr: 60000,
  newPriceLkr: 100000,
  status: 'ACTIVE',
  saleState: 'FOR_SALE',
  photoIds: [],
  createdAt: '2026-12-28T10:00:00Z',
  updatedAt: '2026-12-28T10:00:00Z',
};

const photo = (name: string) => new File([name], name, { type: 'image/jpeg' });

async function renderForm() {
  localStorage.setItem('devops_store_token', 'jwt');
  vi.spyOn(api, 'me').mockResolvedValue({ id: 7, email: 'n@devopsstore.local', fullName: 'N', role: 'CUSTOMER' });
  const view = render(
    <MemoryRouter initialEntries={['/sell/listings/new']}>
      <AuthProvider>
        <Routes>
          <Route path="/sell/listings" element={<MyListingsPage />} />
          <Route path="/sell/listings/new" element={<ListingFormPage />} />
          <Route path="/sell/listings/:id/edit" element={<ListingFormPage />} />
        </Routes>
      </AuthProvider>
    </MemoryRouter>,
  );
  await screen.findByRole('heading', { name: 'New listing' });
  return view;
}

const type = (label: string, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } });

function fillIn() {
  type('Title', 'iPhone 13, blue');
  type('Brand', 'Apple');
  type('Model', 'A2633');
  type('Storage (GB)', '128');
  type('IMEI', '123456789012345');
  type('Description', 'Works well');
  type('Price (LKR)', '60000');
}

describe('listing form, photos first', () => {
  const originalCreateObjectURL = URL.createObjectURL;
  const originalRevokeObjectURL = URL.revokeObjectURL;

  beforeEach(() => {
    let index = 0;
    URL.createObjectURL = vi.fn(() => `blob:${++index}`);
    URL.revokeObjectURL = vi.fn();
    vi.mocked(shrinkPhoto).mockReset().mockImplementation(async (file) => file);
  });

  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
    URL.createObjectURL = originalCreateObjectURL;
    URL.revokeObjectURL = originalRevokeObjectURL;
  });

  it('publishes the listing and then sends the photos, cover first', async () => {
    const user = userEvent.setup();
    const [a, b, c] = [photo('a.jpg'), photo('b.jpg'), photo('c.jpg')];
    const create = vi.spyOn(api, 'createListing').mockResolvedValue(created);
    const upload = vi.spyOn(api, 'uploadListingPhoto').mockResolvedValue(created);
    vi.spyOn(api, 'listMyListings').mockResolvedValue({
      items: [{ ...created, photoIds: [21, 22] }],
      page: 0,
      size: 10,
      totalElements: 1,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
      sort: 'newest',
    });
    const loadPhoto = vi.spyOn(api, 'getMyListingPhoto').mockResolvedValue(new Blob(['x']));
    await renderForm();

    await user.upload(screen.getByLabelText('Add photos'), [a, b, c]);
    expect(await screen.findByRole('heading', { name: 'Photos (3 of 5)' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Make photo 3 the cover' }));
    await user.click(screen.getByRole('button', { name: 'Remove photo 2' }));
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:1');
    fillIn();
    expect(create).not.toHaveBeenCalled();

    await user.click(screen.getByRole('button', { name: 'Publish listing' }));

    expect(await screen.findByRole('heading', { name: 'My listings' })).toBeInTheDocument();
    expect(screen.getByRole('status')).toHaveTextContent('"iPhone 13, blue" is live with its photos.');
    expect(create).toHaveBeenCalledTimes(1);
    expect(upload.mock.calls).toEqual([
      ['jwt', 5, c],
      ['jwt', 5, b],
    ]);
    expect(await screen.findByRole('link', { name: 'View iPhone 13, blue' })).toHaveAttribute('href', '/listings/5');
    expect(loadPhoto).toHaveBeenCalledWith('jwt', 5, 21);
  });

  it('says the listing is live when a photo fails, and does not publish it again', async () => {
    const user = userEvent.setup();
    const create = vi.spyOn(api, 'createListing').mockResolvedValue(created);
    vi.spyOn(api, 'getMyListing').mockResolvedValue({ ...created, photoIds: [21] });
    vi.spyOn(api, 'getMyListingPhoto').mockResolvedValue(new Blob(['x']));
    const upload = vi
      .spyOn(api, 'uploadListingPhoto')
      .mockResolvedValueOnce(created)
      .mockRejectedValueOnce(new ApiError(500, 'Something went wrong.'));
    await renderForm();

    await user.upload(screen.getByLabelText('Add photos'), [photo('a.jpg'), photo('b.jpg'), photo('c.jpg')]);
    await screen.findByRole('heading', { name: 'Photos (3 of 5)' });
    fillIn();
    await user.click(screen.getByRole('button', { name: 'Publish listing' }));

    expect(await screen.findByRole('heading', { name: 'Edit listing' })).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent(
      'Your listing is live, but only 1 of 3 photos were added. Something went wrong. Add the rest below.',
    );
    expect(create).toHaveBeenCalledTimes(1);
    expect(upload).toHaveBeenCalledTimes(2);
  });

  it('keeps the photos when the details are rejected', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'createListing').mockRejectedValue(new ApiError(400, 'IMEI is not valid'));
    const upload = vi.spyOn(api, 'uploadListingPhoto');
    await renderForm();

    await user.upload(screen.getByLabelText('Add photos'), photo('a.jpg'));
    await screen.findByRole('img', { name: 'Photo 1' });
    fillIn();
    await user.click(screen.getByRole('button', { name: 'Publish listing' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('IMEI is not valid');
    expect(screen.getByRole('img', { name: 'Photo 1' })).toBeInTheDocument();
    expect(upload).not.toHaveBeenCalled();
  });

  it('names an unreadable photo, keeps the good ones and stops at five', async () => {
    const user = userEvent.setup();
    vi.mocked(shrinkPhoto).mockRejectedValueOnce(new Error('Use a JPEG or PNG.'));
    await renderForm();

    const files = ['bad.jpg', '1.jpg', '2.jpg'].map(photo);
    await user.upload(screen.getByLabelText('Add photos'), files);
    expect(await screen.findByRole('alert')).toHaveTextContent('bad.jpg: Use a JPEG or PNG.');
    expect(screen.getByRole('heading', { name: 'Photos (2 of 5)' })).toBeInTheDocument();

    await user.upload(screen.getByLabelText('Add photos'), ['3.jpg', '4.jpg', '5.jpg', '6.jpg'].map(photo));
    expect(await screen.findByRole('heading', { name: 'Photos (5 of 5)' })).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('A listing can have 5 photos, so some were left out.');
    expect(screen.queryByLabelText('Add photos')).not.toBeInTheDocument();
  });

  it('waits for photos to be ready before publishing, and frees them on leaving', async () => {
    const user = userEvent.setup();
    let ready: (blob: Blob) => void = () => {};
    vi.mocked(shrinkPhoto).mockImplementation(() => new Promise((resolve) => (ready = resolve)));
    const view = await renderForm();

    await user.upload(screen.getByLabelText('Add photos'), photo('a.jpg'));
    expect(screen.getByRole('button', { name: 'Publish listing' })).toBeDisabled();
    await act(async () => ready(new Blob(['small'])));
    expect(screen.getByRole('button', { name: 'Publish listing' })).toBeEnabled();

    view.unmount();
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:1');
  });

  it('previews the card and explains the saving while typing', async () => {
    await renderForm();
    const preview = within(screen.getByRole('complementary', { name: 'What buyers will see' }));
    expect(preview.getByText('Your price')).toBeInTheDocument();

    // A price when new on its own must not look like a 100% saving.
    type('Price when new (LKR), optional', '100000');
    expect(preview.queryByText(/less than new/)).not.toBeInTheDocument();

    fillIn();
    expect(preview.getByText('LKR 60,000')).toBeInTheDocument();
    expect(preview.getByText('iPhone 13, blue')).toBeInTheDocument();
    expect(preview.getByText('40% less than new')).toBeInTheDocument();
    expect(screen.getByText('Buyers will see "40% less than new", a saving of LKR 40,000.')).toBeInTheDocument();

    type('Condition', 'FOR_PARTS');
    expect(preview.queryByText('40% less than new')).not.toBeInTheDocument();
    expect(screen.getByText('Items sold for parts never show a saving.')).toBeInTheDocument();

    type('Condition', 'GOOD');
    type('Price when new (LKR), optional', '50000');
    expect(screen.getByText(/must be higher than your price/)).toBeInTheDocument();
    type('Price when new (LKR), optional', '60100');
    expect(screen.getByText('The saving is under 1%, so buyers will not see it.')).toBeInTheDocument();
  });
});
