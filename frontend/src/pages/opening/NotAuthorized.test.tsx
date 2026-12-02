import { render, screen, waitFor } from '@testing-library/react';

import { NotificationProvider } from '@/context/notification/NotificationProvider';

import NotAuthorized from './NotAuthorized';

const toast = () => document.querySelector('.cds--toast-notification');

describe('NotAuthorized', () => {
  it('shows the refusal as an error toast and a placeholder in the page', async () => {
    const { container } = render(
      <NotificationProvider>
        <div data-testid="body">
          <NotAuthorized />
        </div>
      </NotificationProvider>,
    );
    await waitFor(() => expect(toast()).not.toBeNull());
    expect(toast()).toHaveTextContent('Not authorized');
    expect(toast()).toHaveTextContent('You are not authorized to view this screen.');
    // The page is not left blank once the snackbar is closed.
    expect(screen.getByTestId('body').querySelector('.bc-empty-state')).toHaveTextContent(
      'Not authorized',
    );
    expect(container.querySelector('.cds--inline-notification')).toBeNull();
  });

  it('falls back to the inline notification without a provider', () => {
    render(<NotAuthorized subtitle="You are not authorized to view Activities." />);
    expect(screen.getByText('Not authorized')).toBeInTheDocument();
    expect(screen.getByText('You are not authorized to view Activities.')).toBeInTheDocument();
  });
});
