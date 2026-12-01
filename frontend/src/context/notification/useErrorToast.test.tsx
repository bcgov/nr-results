import { render, screen, waitFor } from '@testing-library/react';
import { useState, type FC } from 'react';
import userEvent from '@testing-library/user-event';

import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import { ApiRuleFailure } from '@/lib/ruleErrors';

import { NotificationProvider } from './NotificationProvider';
import { useMessageToasts } from './useErrorToast';

const refused = new ApiRuleFailure(
  'Validation failed',
  [
    { key: 'a', severity: 'ERROR', message: 'First rule.' },
    { key: 'b', severity: 'ERROR', message: 'Second rule.' },
  ],
  422,
);

const Failing: FC = () => {
  const [failure, setFailure] = useState<Error | null>(refused);
  return (
    <>
      <button type="button" onClick={() => setFailure(null)}>
        Retry
      </button>
      <RuleErrorNotification failure={failure} />
    </>
  );
};

const toast = () => document.querySelector('.cds--toast-notification');

describe('error snackbars', () => {
  it('shows a failed request as an error toast, one rule per line, and takes it down when fixed', async () => {
    render(
      <NotificationProvider>
        <Failing />
      </NotificationProvider>,
    );
    await waitFor(() => expect(toast()).not.toBeNull());
    expect(toast()).toHaveTextContent('Please correct the following');
    expect(toast()).toHaveTextContent('First rule.');
    expect(toast()).toHaveTextContent('Second rule.');

    await userEvent.click(screen.getByRole('button', { name: 'Retry' }));
    await waitFor(() => expect(toast()).toBeNull());
  });

  it('keeps the message inline inside a modal', () => {
    render(
      <NotificationProvider>
        <RuleErrorNotification failure={refused} inline />
      </NotificationProvider>,
    );
    expect(screen.getByText('First rule.')).toBeInTheDocument();
    expect(toast()).toBeNull();
  });

  it('moves the ERROR messages of a list to the toast and returns the rest', async () => {
    const messages = [
      { kind: 'ERROR', text: 'Save failed.' },
      { kind: 'INFO', text: 'Saved 2 rows.' },
    ];
    const List: FC = () => {
      const shown = useMessageToasts(messages);
      return (
        <ul>
          {shown.map((m) => (
            <li key={m.text}>{m.text}</li>
          ))}
        </ul>
      );
    };
    render(
      <NotificationProvider>
        <List />
      </NotificationProvider>,
    );
    await waitFor(() => expect(toast()).toHaveTextContent('Save failed.'));
    expect(screen.getByRole('listitem')).toHaveTextContent('Saved 2 rows.');
  });
});
