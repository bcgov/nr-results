import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';

const canMock = vi.fn<(action: string) => boolean>(() => false);

vi.mock('@/context/auth/useAuth', () => ({
  useAuth: () => ({ user: { idpProvider: 'BCEIDBUSINESS', roles: [] } }),
}));
vi.mock('@/context/me/useMe', () => ({ useMe: () => ({ can: (a: string) => canMock(a) }) }));
vi.mock('@/components/Layout/LayoutHeader/LayoutHeaderGlobalBar', () => ({
  default: () => null,
}));
vi.mock('@/components/Layout/LayoutHeaderPanel', () => ({
  LayoutHeaderPanel: () => null,
}));

const STORAGE_KEY = 'results.layout.sideNavOpen';

describe('LayoutSideNav', () => {
  beforeEach(() => {
    window.localStorage.clear();
    canMock.mockReset();
    canMock.mockReturnValue(false);
  });

  afterEach(() => {
    vi.unstubAllEnvs();
    vi.resetModules();
  });

  it('opens XML Submission (ESF) in a new window', async () => {
    vi.stubEnv('VITE_ESF_URL', 'https://esf.example/esf');
    vi.resetModules();
    const [{ LayoutProvider }, { LayoutSideNav }] = await Promise.all([
      import('@/context/layout/LayoutProvider'),
      import('./index'),
    ]);
    render(
      <MemoryRouter>
        <LayoutProvider>
          <LayoutSideNav />
        </LayoutProvider>
      </MemoryRouter>,
    );
    const link = screen.getByTestId('side-nav-link-xml-submission');
    expect(link).toHaveAttribute('href', 'https://esf.example/esf');
    expect(link).toHaveAttribute('target', '_blank');
    expect(link).toHaveAttribute('rel', 'noopener noreferrer');
  });

  it('labels Event Tracking > Openings to match Search > Openings', async () => {
    canMock.mockImplementation((action) => action === 'RESULTS610EVENTTRACKHISTACTION');
    const [{ LayoutProvider }, { LayoutSideNav }] = await Promise.all([
      import('@/context/layout/LayoutProvider'),
      import('./index'),
    ]);
    render(
      <MemoryRouter initialEntries={['/event-tracking/openings']}>
        <LayoutProvider>
          <LayoutSideNav />
        </LayoutProvider>
      </MemoryRouter>,
    );

    expect(screen.getByTestId('side-nav-link-et-openings')).toHaveTextContent('Openings');
    expect(screen.queryByText('Opening Tenures')).not.toBeInTheDocument();
  });

  it('updates aria-expanded on the header toggle, persists collapsed state, and renders focusable rail buttons', async () => {
    canMock.mockImplementation(
      (action) =>
        action === 'RESULTS56OPENTENSRCHACTION' || action === 'RESULTS610EVENTTRACKHISTACTION',
    );
    const [{ LayoutProvider }, { LayoutHeader }] = await Promise.all([
      import('@/context/layout/LayoutProvider'),
      import('@/components/Layout/LayoutHeader'),
    ]);

    const first = render(
      <MemoryRouter initialEntries={['/search/openings']}>
        <LayoutProvider>
          <LayoutHeader />
        </LayoutProvider>
      </MemoryRouter>,
    );

    const toggle = screen.getByRole('button', { name: 'Close menu' });
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(window.localStorage.getItem(STORAGE_KEY)).toBe('true');

    // Collapse the side nav and verify aria-expanded and localStorage update.
    await userEvent.click(toggle);
    const openBtn = screen.getByRole('button', { name: 'Open menu' });
    expect(openBtn).toHaveAttribute('aria-expanded', 'false');
    expect(window.localStorage.getItem(STORAGE_KEY)).toBe('false');

    // Collapsed rail items are focusable buttons with accessible section names.
    const searchRail = screen.getByTestId('side-nav-rail-search');
    const etRail = screen.getByTestId('side-nav-rail-event-tracking');
    expect(searchRail.tagName).toBe('BUTTON');
    expect(etRail.tagName).toBe('BUTTON');
    expect(searchRail).toHaveTextContent('Search');
    expect(etRail).toHaveTextContent('Event Tracking');

    await userEvent.tab();
    expect(searchRail).toHaveFocus();

    // Persists collapsed state across remounts (in-app navigation / reload).
    first.unmount();
    render(
      <MemoryRouter initialEntries={['/search/openings']}>
        <LayoutProvider>
          <LayoutHeader />
        </LayoutProvider>
      </MemoryRouter>,
    );
    expect(screen.getByRole('button', { name: 'Open menu' })).toHaveAttribute(
      'aria-expanded',
      'false',
    );

    // Clicking a rail button expands the nav and opens that section.
    await userEvent.click(screen.getByTestId('side-nav-rail-event-tracking'));
    expect(screen.getByRole('button', { name: 'Close menu' })).toHaveAttribute(
      'aria-expanded',
      'true',
    );
    expect(window.localStorage.getItem(STORAGE_KEY)).toBe('true');
    const etSectionBtn = screen
      .getByTestId('side-nav-menu-event-tracking')
      .querySelector('button.cds--side-nav__submenu');
    expect(etSectionBtn).toHaveAttribute('aria-expanded', 'true');
  });
});
