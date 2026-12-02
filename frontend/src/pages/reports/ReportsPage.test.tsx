import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';

import { env } from '@/env';

import { JCRS_REPORTS, jcrsFolderUrl } from './jcrsReports';
import ReportsPage from './ReportsPage';

describe('jcrsFolderUrl', () => {
  it('appends the legacy folder to the configured JCRS URL', () => {
    expect(jcrsFolderUrl('https://jcrs.example/flow.html?_flowId=repositoryFlow')).toBe(
      'https://jcrs.example/flow.html?_flowId=repositoryFlow&folderUri=/JCRS/RESULTS/Reports',
    );
    expect(jcrsFolderUrl('https://jcrs.example/flow.html')).toBe(
      'https://jcrs.example/flow.html?folderUri=/JCRS/RESULTS/Reports',
    );
    expect(jcrsFolderUrl('https://jcrs.example/x?a=1&')).toBe(
      'https://jcrs.example/x?a=1&folderUri=/JCRS/RESULTS/Reports',
    );
  });

  it('keeps a URL that already names a folder, and is empty when not configured', () => {
    expect(jcrsFolderUrl('https://j/x?folderUri=/Other')).toBe('https://j/x?folderUri=/Other');
    expect(jcrsFolderUrl(undefined)).toBe('');
    expect(jcrsFolderUrl('  ')).toBe('');
  });
});

describe('ReportsPage', () => {
  const original = env.VITE_JCRS_REPORTS_URL;
  afterEach(() => {
    env.VITE_JCRS_REPORTS_URL = original;
  });

  const renderPage = () =>
    render(
      <MemoryRouter>
        <ReportsPage />
      </MemoryRouter>,
    );

  it('links the JCRS reports folder in a new window', () => {
    env.VITE_JCRS_REPORTS_URL = 'https://jcrs.example/flow.html?_flowId=repositoryFlow';
    renderPage();
    const link = screen.getByRole('link', { name: /open jcrs reports/i });
    expect(link).toHaveAttribute(
      'href',
      'https://jcrs.example/flow.html?_flowId=repositoryFlow&folderUri=/JCRS/RESULTS/Reports',
    );
    expect(link).toHaveAttribute('target', '_blank');
    expect(link).toHaveAttribute('rel', 'noopener noreferrer');
  });

  it('says so when JCRS is not configured', () => {
    env.VITE_JCRS_REPORTS_URL = '';
    renderPage();
    expect(screen.queryByRole('link', { name: /open jcrs reports/i })).toBeNull();
    expect(
      screen.getByText('JCRS reports are not configured for this environment.'),
    ).toBeInTheDocument();
  });

  it('lists every JCRS report and the in-application printables', () => {
    renderPage();
    expect(JCRS_REPORTS).toHaveLength(31);
    expect(JCRS_REPORTS.filter((r) => r.output === 'CSV')).toHaveLength(16);
    for (const r of JCRS_REPORTS) expect(screen.getByText(r.name)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Find an opening' })).toHaveAttribute(
      'href',
      '/search/openings',
    );
  });
});
