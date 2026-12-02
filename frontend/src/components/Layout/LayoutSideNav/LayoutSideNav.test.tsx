import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';

vi.mock('@/context/auth/useAuth', () => ({
  useAuth: () => ({ user: { idpProvider: 'BCEIDBUSINESS', roles: [] } }),
}));
vi.mock('@/context/me/useMe', () => ({ useMe: () => ({ can: () => false }) }));
vi.mock('@/context/layout/useLayout', () => ({
  useLayout: () => ({ isSideNavExpanded: true, openSideNav: () => {} }),
}));

describe('LayoutSideNav', () => {
  afterEach(() => {
    vi.unstubAllEnvs();
    vi.resetModules();
  });

  it('opens XML Submission (ESF) in a new window', async () => {
    vi.stubEnv('VITE_ESF_URL', 'https://esf.example/esf');
    vi.resetModules();
    const { LayoutSideNav } = await import('./index');
    render(
      <MemoryRouter>
        <LayoutSideNav />
      </MemoryRouter>,
    );
    const link = screen.getByTestId('side-nav-link-xml-submission');
    expect(link).toHaveAttribute('href', 'https://esf.example/esf');
    expect(link).toHaveAttribute('target', '_blank');
    expect(link).toHaveAttribute('rel', 'noopener noreferrer');
  });
});
