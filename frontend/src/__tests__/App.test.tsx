import { render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { api } from '../api/client';
import { App } from '../App';

describe('App integration & AuthProvider token hydration', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('clears expired token on startup and renders the home page', async () => {
    localStorage.setItem('devops_store_token', 'expired-jwt');
    vi.spyOn(api, 'me').mockRejectedValue(new Error('401 Unauthorized'));
    vi.spyOn(api, 'searchListings').mockRejectedValue(new Error('offline'));

    render(<App />);

    await waitFor(() => {
      expect(localStorage.getItem('devops_store_token')).toBeNull();
    });
    expect(screen.getByRole('heading', { level: 1, name: 'Know the phone before you buy it.' })).toBeInTheDocument();
  });
});
