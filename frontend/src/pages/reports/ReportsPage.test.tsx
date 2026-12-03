import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';

import { ApiRuleFailure } from '@/lib/ruleErrors';
import type { ReportSummary } from '@/services/reports';
import { filenameFrom } from '@/services/reports';

import ReportsPage, { groupReports, initialValues } from './ReportsPage';

const getReports = vi.fn();
const getPromptOptions = vi.fn();
const runReport = vi.fn();
const download = vi.fn();

vi.mock('@/services/reports', async (orig) => ({
  ...(await orig<object>()),
  getReports: (...a: unknown[]) => getReports(...a),
  getPromptOptions: (...a: unknown[]) => getPromptOptions(...a),
  runReport: (...a: unknown[]) => runReport(...a),
}));

vi.mock('@/utils/download', () => ({
  triggerBrowserDownload: (...a: unknown[]) => download(...a),
}));

const RDD: ReportSummary = {
  id: 'RDD001',
  title: 'RSLTExtract01 - CSV - Opening Report',
  group: 'Extracts',
  formats: ['CSV'],
  prompts: [
    { name: 'P_LICENCE', label: 'License Number', type: 'TEXT', multi: false, required: true },
    { name: 'P_FROM', label: 'From Date', type: 'DATE', multi: false, required: false },
    {
      name: 'P_OP',
      label: 'Site Index Operator',
      type: 'OPERATOR',
      multi: false,
      required: false,
      defaultValue: '>=',
    },
  ],
};

const PAS: ReportSummary = {
  id: 'PAS',
  title: 'RSLTCore03-% Permanent Access Structures - Summary Report',
  group: 'Reports',
  formats: ['PDF', 'CSV'],
  prompts: [],
};

const renderPage = (path = '/reports') =>
  render(
    <MemoryRouter initialEntries={[path]}>
      <ReportsPage />
    </MemoryRouter>,
  );

beforeEach(() => {
  vi.clearAllMocks();
  window.scrollTo = vi.fn() as unknown as typeof window.scrollTo;
  getPromptOptions.mockResolvedValue([
    { value: '>', label: 'Greater Than' },
    { value: '>=', label: 'Greater Than Or Equal' },
  ]);
});

describe('ReportsPage', () => {
  it('says so when no report is available', async () => {
    getReports.mockResolvedValue([]);
    renderPage();
    expect(await screen.findByText('No reports available')).toBeInTheDocument();
  });

  it('lists the catalog by group and opens a report from the list', async () => {
    getReports.mockResolvedValue([RDD, PAS]);
    renderPage();
    expect(await screen.findByRole('heading', { name: 'Extracts' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Reports', level: 3 })).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: RDD.title }));
    const title = await screen.findByRole('heading', { name: RDD.title });
    // Picking a report scrolls up to its criteria and moves focus there.
    expect(window.scrollTo).toHaveBeenCalledWith(expect.objectContaining({ top: 0 }));
    expect(title).toHaveFocus();
    expect(screen.getByLabelText('License Number *')).toBeInTheDocument();
    await waitFor(() => expect(getPromptOptions).toHaveBeenCalledWith('RDD001', 'P_OP'));
    expect(
      await screen.findByRole('option', { name: 'Greater Than Or Equal' }),
    ).toBeInTheDocument();
    expect(screen.getByLabelText('Site Index Operator')).toHaveValue('>=');
  });

  it('asks for required prompts before running', async () => {
    getReports.mockResolvedValue([RDD]);
    renderPage('/reports?report=RDD001');
    await userEvent.click(await screen.findByRole('button', { name: 'Run report' }));
    expect(screen.getByText('License Number is required.')).toBeInTheDocument();
    expect(runReport).not.toHaveBeenCalled();
  });

  it('runs the report with its prompts and downloads the file', async () => {
    getReports.mockResolvedValue([RDD]);
    runReport.mockResolvedValue({ blob: new Blob(['a,b']), filename: 'RDD001.csv' });
    renderPage('/reports?report=RDD001');
    await userEvent.type(await screen.findByLabelText('License Number *'), 'A12345');
    await userEvent.click(screen.getByRole('button', { name: 'Run report' }));
    await waitFor(() =>
      expect(runReport).toHaveBeenCalledWith('RDD001', 'CSV', {
        P_LICENCE: 'A12345',
        P_FROM: '',
        P_OP: '>=',
      }),
    );
    expect(download).toHaveBeenCalledWith(expect.any(Blob), 'RDD001.csv');
  });

  it('shows a spinner on Run report while the report runs', async () => {
    getReports.mockResolvedValue([RDD]);
    let finish: (f: { blob: Blob; filename: string }) => void = () => {};
    runReport.mockReturnValue(new Promise((res) => (finish = res)));
    renderPage('/reports?report=RDD001');
    await userEvent.type(await screen.findByLabelText('License Number *'), 'A1');
    await userEvent.click(screen.getByRole('button', { name: 'Run report' }));
    const busy = await screen.findByRole('button', { name: /Running/ });
    expect(busy).toBeDisabled();
    expect(busy).toHaveAttribute('aria-busy', 'true');
    finish({ blob: new Blob(['a']), filename: 'RDD001.csv' });
    expect(await screen.findByRole('button', { name: 'Run report' })).toBeEnabled();
  });

  it('shows the API prompt errors on their fields', async () => {
    getReports.mockResolvedValue([RDD]);
    runReport.mockRejectedValue(
      new ApiRuleFailure(
        'From Date must be a valid date in the format YYYY-MM-DD.',
        [
          {
            key: 'sil.error.usr.date.format.general',
            severity: 'ERROR',
            field: 'P_FROM',
            message: 'From Date must be a valid date in the format YYYY-MM-DD.',
          },
        ],
        400,
      ),
    );
    renderPage('/reports?report=RDD001');
    await userEvent.type(await screen.findByLabelText('License Number *'), 'A1');
    await userEvent.click(screen.getByRole('button', { name: 'Run report' }));
    expect(
      (await screen.findAllByText('From Date must be a valid date in the format YYYY-MM-DD.'))
        .length,
    ).toBeGreaterThan(0);
  });

  it('offers the format choice when a report has more than one', async () => {
    getReports.mockResolvedValue([PAS]);
    renderPage('/reports?report=PAS');
    expect(await screen.findByText('This report has no parameters.')).toBeInTheDocument();
    expect(screen.getByLabelText('PDF')).toBeChecked();
    expect(screen.getByLabelText('CSV')).not.toBeChecked();
  });
});

describe('report helpers', () => {
  it('starts each prompt at its legacy default', () => {
    expect(
      initialValues({
        ...RDD,
        prompts: [
          {
            name: 'A',
            label: 'A',
            type: 'LIST',
            multi: true,
            required: false,
            defaultValue: '1, 2',
          },
          { name: 'B', label: 'B', type: 'TEXT', multi: false, required: false },
        ],
      }),
    ).toEqual({ A: ['1', '2'], B: '' });
  });

  it('groups in catalog order', () => {
    expect(groupReports([RDD, PAS]).map(([g]) => g)).toEqual(['Extracts', 'Reports']);
  });

  it('reads the download name from Content-Disposition', () => {
    expect(filenameFrom('attachment; filename="RDD001.csv"', 'x')).toBe('RDD001.csv');
    expect(filenameFrom(null, 'x.pdf')).toBe('x.pdf');
  });
});
