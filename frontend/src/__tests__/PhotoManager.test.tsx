import { act, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, api } from '../api/client';
import { PhotoManager } from '../components/PhotoManager';
import { MAX_LISTING_PHOTOS, type MyListing } from '../types';
import { shrinkPhoto } from '../utils/photo';

vi.mock('../utils/photo', () => ({
  shrinkPhoto: vi.fn(),
}));

const baseListing: MyListing = {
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

describe('PhotoManager', () => {
  const originalCreateObjectURL = URL.createObjectURL;
  const originalRevokeObjectURL = URL.revokeObjectURL;

  beforeEach(() => {
    let urlIndex = 0;
    URL.createObjectURL = vi.fn(() => `blob:photo-${++urlIndex}`);
    URL.revokeObjectURL = vi.fn();
    vi.mocked(shrinkPhoto).mockReset();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    URL.createObjectURL = originalCreateObjectURL;
    URL.revokeObjectURL = originalRevokeObjectURL;
  });

  it('loads existing photos through object URLs and revokes them on unmount', async () => {
    const getPhoto = vi
      .spyOn(api, 'getMyListingPhoto')
      .mockResolvedValueOnce(new Blob(['a'], { type: 'image/jpeg' }))
      .mockResolvedValueOnce(new Blob(['b'], { type: 'image/jpeg' }));

    const { unmount } = render(
      <PhotoManager token="jwt" listing={{ ...baseListing, photoIds: [11, 12] }} onChange={vi.fn()} />,
    );

    expect(screen.getByRole('heading', { name: 'Photos (2 of 5)' })).toBeInTheDocument();
    expect(screen.getByText('The first photo is the cover buyers see in search.')).toBeInTheDocument();

    const firstImg = await screen.findByRole('img', { name: 'Photo 1' });
    const secondImg = await screen.findByRole('img', { name: 'Photo 2' });
    expect(firstImg).toHaveAttribute('src', 'blob:photo-1');
    expect(secondImg).toHaveAttribute('src', 'blob:photo-2');
    expect(getPhoto).toHaveBeenCalledWith('jwt', 5, 11);
    expect(getPhoto).toHaveBeenCalledWith('jwt', 5, 12);
    expect(URL.createObjectURL).toHaveBeenCalledTimes(2);

    unmount();
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:photo-1');
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:photo-2');
  });

  it('shrinks and uploads a photo, disables controls while working, clears input and reports new listing', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'getMyListingPhoto').mockResolvedValue(new Blob(['existing'], { type: 'image/jpeg' }));
    const shrunkBlob = new Blob(['shrunk'], { type: 'image/jpeg' });
    vi.mocked(shrinkPhoto).mockResolvedValue(shrunkBlob);

    let finishUpload: (value: MyListing) => void = () => {};
    const upload = vi.spyOn(api, 'uploadListingPhoto').mockImplementation(
      () =>
        new Promise((resolve) => {
          finishUpload = resolve;
        }),
    );
    const onChange = vi.fn();

    render(<PhotoManager token="jwt" listing={{ ...baseListing, photoIds: [11] }} onChange={onChange} />);
    await screen.findByRole('img', { name: 'Photo 1' });

    const input = screen.getByLabelText('Add a photo') as HTMLInputElement;
    expect(input).toHaveAttribute('accept', 'image/jpeg,image/png');
    expect(input).not.toHaveAttribute('multiple');

    const file = new File(['raw-bytes'], 'phone.jpg', { type: 'image/jpeg' });
    await user.upload(input, file);

    expect(input.value).toBe('');
    expect(shrinkPhoto).toHaveBeenCalledWith(file);
    expect(upload).toHaveBeenCalledWith('jwt', 5, shrunkBlob);
    expect(screen.getByText('Uploading...')).toBeInTheDocument();
    expect(input).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Delete photo 1' })).toBeDisabled();

    const updatedListing: MyListing = { ...baseListing, photoIds: [11, 22] };
    await act(async () => finishUpload(updatedListing));

    expect(onChange).toHaveBeenCalledWith(updatedListing);
    expect(screen.queryByText('Uploading...')).not.toBeInTheDocument();
    expect(input).toBeEnabled();
    expect(screen.getByRole('button', { name: 'Delete photo 1' })).toBeEnabled();

    upload.mockResolvedValueOnce({ ...baseListing, photoIds: [11, 22, 33] });
    await user.upload(input, file);
    expect(upload).toHaveBeenCalledTimes(2);
  });

  it('deletes a photo and passes the returned listing to onChange', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'getMyListingPhoto').mockResolvedValue(new Blob(['img'], { type: 'image/jpeg' }));
    let finishDelete: (value: MyListing) => void = () => {};
    const del = vi.spyOn(api, 'deleteListingPhoto').mockImplementation(
      () =>
        new Promise((resolve) => {
          finishDelete = resolve;
        }),
    );
    const onChange = vi.fn();

    render(<PhotoManager token="jwt" listing={{ ...baseListing, photoIds: [11] }} onChange={onChange} />);
    await screen.findByRole('img', { name: 'Photo 1' });

    const deleteBtn = screen.getByRole('button', { name: 'Delete photo 1' });
    await user.click(deleteBtn);

    expect(deleteBtn).toBeDisabled();
    expect(screen.getByLabelText('Add a photo')).toBeDisabled();
    expect(del).toHaveBeenCalledWith('jwt', 5, 11);

    const updated: MyListing = { ...baseListing, photoIds: [] };
    await act(async () => finishDelete(updated));

    expect(onChange).toHaveBeenCalledWith(updated);
  });

  it('hides the file input when the maximum number of photos is reached', async () => {
    vi.spyOn(api, 'getMyListingPhoto').mockResolvedValue(new Blob(['img'], { type: 'image/jpeg' }));
    const photoIds = Array.from({ length: MAX_LISTING_PHOTOS }, (_, idx) => idx + 1);

    render(<PhotoManager token="jwt" listing={{ ...baseListing, photoIds }} onChange={vi.fn()} />);

    expect(screen.getByRole('heading', { name: 'Photos (5 of 5)' })).toBeInTheDocument();
    expect(screen.queryByLabelText('Add a photo')).not.toBeInTheDocument();
    expect(screen.getByText('You have added the maximum of 5 photos.')).toBeInTheDocument();
    expect(await screen.findByRole('img', { name: 'Photo 5' })).toBeInTheDocument();
  });

  it('shows shrink errors and server errors in an alert', async () => {
    const user = userEvent.setup();
    vi.spyOn(api, 'getMyListingPhoto').mockResolvedValue(new Blob(['img'], { type: 'image/jpeg' }));
    const upload = vi.spyOn(api, 'uploadListingPhoto');
    vi.mocked(shrinkPhoto).mockRejectedValueOnce(new Error('This file could not be read as a photo. Use a JPEG or PNG.'));

    render(<PhotoManager token="jwt" listing={{ ...baseListing, photoIds: [11] }} onChange={vi.fn()} />);
    await screen.findByRole('img', { name: 'Photo 1' });

    const input = screen.getByLabelText('Add a photo');
    await user.upload(input, new File(['bad'], 'bad.jpg', { type: 'image/jpeg' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(
      'This file could not be read as a photo. Use a JPEG or PNG.',
    );
    expect(upload).not.toHaveBeenCalled();

    vi.mocked(shrinkPhoto).mockResolvedValueOnce(new Blob(['ok'], { type: 'image/jpeg' }));
    upload.mockRejectedValueOnce(new ApiError(400, 'Photo exceeds 2 MB limit'));
    await user.upload(input, new File(['big'], 'big.jpg', { type: 'image/jpeg' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Photo exceeds 2 MB limit');

    vi.spyOn(api, 'deleteListingPhoto').mockRejectedValueOnce(new ApiError(500, 'Could not delete photo'));
    await user.click(screen.getByRole('button', { name: 'Delete photo 1' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('Could not delete photo');
  });

  it('shows a fallback message when a photo fails to load', async () => {
    vi.spyOn(api, 'getMyListingPhoto')
      .mockRejectedValueOnce(new ApiError(404, 'Not found'))
      .mockResolvedValueOnce(new Blob(['ok'], { type: 'image/jpeg' }));

    render(<PhotoManager token="jwt" listing={{ ...baseListing, photoIds: [11, 12] }} onChange={vi.fn()} />);

    expect(await screen.findByText('Photo 1 could not be loaded')).toBeInTheDocument();
    expect(screen.queryByRole('img', { name: 'Photo 1' })).not.toBeInTheDocument();
    expect(await screen.findByRole('img', { name: 'Photo 2' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Delete photo 1' })).toBeInTheDocument();
  });
});
