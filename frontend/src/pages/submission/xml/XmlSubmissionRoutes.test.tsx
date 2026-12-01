import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes } from 'react-router-dom';

import type * as Api from './xmlSubmissionApi';
import type { SubmissionDetail, SubmissionSummary } from './xmlSubmissionApi';
import XmlSubmissionRoutes from './XmlSubmissionRoutes';

const uploadSubmission = vi.fn();
const listSubmissions = vi.fn();
const getSubmission = vi.fn();
const downloadSubmissionFile = vi.fn();

vi.mock('./xmlSubmissionApi', async (orig) => ({
  ...(await orig<typeof Api>()),
  uploadSubmission: (...a: unknown[]) => uploadSubmission(...a),
  listSubmissions: (...a: unknown[]) => listSubmissions(...a),
  getSubmission: (...a: unknown[]) => getSubmission(...a),
  downloadSubmissionFile: (...a: unknown[]) => downloadSubmissionFile(...a),
}));

const ROW: SubmissionSummary = {
  submissionId: 501,
  status: 'PTL',
  statusDescription: 'Partial',
  validationOnly: false,
  submittedBy: 'BCEID\\PAT',
  clientNumber: '00012345',
  districtCode: 'DCK',
  fileName: 'openings.xml',
  openingCount: 2,
  submittedAt: '2026-03-01T10:00:00Z',
  completedAt: '2026-03-01T10:01:00Z',
  attempts: 1,
  nextAttemptAt: null,
};

const DETAIL: SubmissionDetail = {
  summary: ROW,
  helpBaseUrl: '',
  outcome: {
    submissionId: 501,
    status: 'PTL',
    statusText: 'Outcome of submission: 501:',
    statusHtml: 'Outcome of submission: 501:',
    fileMessages: [],
    recoverable: false,
    completedAt: '2026-03-01T10:01:00Z',
    openings: [
      {
        index: 1,
        openingId: 42,
        openingLabel: 'Opening ID: 42 / OPN #:  / Lic: CP: Blk: / TM:  Blk:',
        messageKey: 'opening-processing-success',
        messageText: 'The opening was processed successfully.',
        accepted: true,
        messages: [],
        wouldRender: [],
      },
      {
        index: 2,
        openingId: null,
        openingLabel: 'Opening ID:  / OPN #:  / Lic: CP: Blk: / TM:  Blk:',
        messageKey: 'opening-validation-failure',
        messageText: 'The opening failed validation and was not processed.',
        accepted: false,
        messages: [
          {
            kind: 'VALIDATION',
            text: '%helpURL:/Index.htm#x\\errormessage_41.htm:[41]% The submitting client does not match.<BR>Second line',
          },
        ],
        wouldRender: [],
      },
    ],
  },
};

const renderAt = (path: string) =>
  render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/submission/xml/*" element={<XmlSubmissionRoutes />} />
      </Routes>
    </MemoryRouter>,
  );

beforeEach(() => {
  vi.clearAllMocks();
  listSubmissions.mockResolvedValue({ rows: [ROW], allUsers: false });
  getSubmission.mockResolvedValue(DETAIL);
});

describe('XmlSubmissionRoutes', () => {
  it('lists my submissions with their status', async () => {
    renderAt('/submission/xml');
    expect(await screen.findByRole('link', { name: '501' })).toBeInTheDocument();
    expect(within(screen.getByRole('table')).getByText('Partial')).toBeInTheDocument();
    expect(screen.getByText('My submissions')).toBeInTheDocument();
    expect(screen.queryByText('Submitted by')).not.toBeInTheDocument();
  });

  it('requires a file before submitting', async () => {
    renderAt('/submission/xml');
    await screen.findByRole('link', { name: '501' });
    await userEvent.click(screen.getByRole('button', { name: 'Submit' }));
    expect(await screen.findByText('Choose an XML file to submit.')).toBeInTheDocument();
    expect(uploadSubmission).not.toHaveBeenCalled();
  });

  it('uploads a file with the validation-only flag and refreshes the list', async () => {
    uploadSubmission.mockResolvedValue({
      ...ROW,
      submissionId: 502,
      status: 'SUB',
      validationOnly: true,
    });
    const { container } = renderAt('/submission/xml');
    await screen.findByRole('link', { name: '501' });
    const input = container.querySelector('input[type="file"]') as HTMLInputElement;
    const file = new File(['<a/>'], 'mine.xml', { type: 'application/xml' });
    await userEvent.upload(input, file);
    await userEvent.click(screen.getByLabelText(/Validation only/));
    await userEvent.click(screen.getByRole('button', { name: 'Submit' }));
    await waitFor(() => expect(uploadSubmission).toHaveBeenCalledWith(file, true));
    expect(await screen.findByText('Submission 502 received')).toBeInTheDocument();
    expect(listSubmissions).toHaveBeenCalledTimes(2);
  });

  it('filters by status', async () => {
    renderAt('/submission/xml');
    await screen.findByRole('link', { name: '501' });
    await userEvent.selectOptions(screen.getByLabelText('Status'), 'REJ');
    await waitFor(() => expect(listSubmissions).toHaveBeenLastCalledWith({ status: 'REJ' }));
  });

  it('shows each opening outcome with its messages rendered safely', async () => {
    renderAt('/submission/xml/501');
    expect(await screen.findByText('The opening was processed successfully.')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Opening ID 42' })).toHaveAttribute(
      'href',
      '/openings/42',
    );
    const list = screen.getByRole('list', { name: 'Messages for opening 2' });
    expect(list).toHaveTextContent('[41] The submitting client does not match.');
    expect(list.querySelector('br')).not.toBeNull();
    expect(getSubmission).toHaveBeenCalledWith(501);
  });

  it('downloads the original file', async () => {
    downloadSubmissionFile.mockResolvedValue(new Blob(['<a/>']));
    const createObjectURL = vi.fn(() => 'blob:x');
    const revokeObjectURL = vi.fn();
    Object.assign(URL, { createObjectURL, revokeObjectURL });
    renderAt('/submission/xml/501');
    await userEvent.click(await screen.findByRole('button', { name: 'Download' }));
    await waitFor(() => expect(downloadSubmissionFile).toHaveBeenCalledWith(501));
  });

  it('polls while the submission is pending', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    try {
      getSubmission.mockResolvedValue({
        ...DETAIL,
        summary: { ...ROW, status: 'PRO' },
        outcome: null,
      });
      renderAt('/submission/xml/501');
      expect(await screen.findByText('The submission is being processed.')).toBeInTheDocument();
      await vi.advanceTimersByTimeAsync(5100);
      await waitFor(() => expect(getSubmission).toHaveBeenCalledTimes(2));
    } finally {
      vi.useRealTimers();
    }
  });
});
