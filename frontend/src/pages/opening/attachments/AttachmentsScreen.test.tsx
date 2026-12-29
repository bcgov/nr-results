import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';

import { MeContext, type Me, type MeContextShape } from '@/context/me/MeContext';
import { OpeningContext, type OpeningContextShape } from '@/context/opening/OpeningContext';
import { ApiRuleFailure } from '@/lib/ruleErrors';
import { EMPTY_KEYS, type Tombstone, type TombstoneKeyCheck } from '@/services/openingTombstone';

import type * as Api from './attachmentsApi';
import type { AttachmentList } from './attachmentsApi';
import AttachmentsScreen from './AttachmentsScreen';

const listAttachments = vi.fn();
const saveAttachment = vi.fn();
const deleteAttachment = vi.fn();
const fetchAttachment = vi.fn();
const openBlobInNewTab = vi.fn();
const triggerBrowserDownload = vi.fn();

vi.mock('./attachmentsApi', async (orig) => ({
  ...(await orig<typeof Api>()),
  listAttachments: (...a: unknown[]) => listAttachments(...a),
  saveAttachment: (...a: unknown[]) => saveAttachment(...a),
  deleteAttachment: (...a: unknown[]) => deleteAttachment(...a),
  fetchAttachment: (...a: unknown[]) => fetchAttachment(...a),
}));

vi.mock('@/utils/download', () => ({
  openBlobInNewTab: (...a: unknown[]) => openBlobInNewTab(...a),
  triggerBrowserDownload: (...a: unknown[]) => triggerBrowserDownload(...a),
}));

const LIST: AttachmentList = {
  openingId: 42,
  rows: [
    {
      fileId: 5,
      description: 'Site plan',
      fileName: 'plan.pdf',
      fileSizeKb: '2.00',
      mimeTypeCode: 'PDF',
      updateUserid: 'IDIR\\X',
      revisionCount: 2,
    },
  ],
};

const ALL = [
  'RESULTS401ATTACHMENTSACTION/Save',
  'RESULTS401ATTACHMENTSACTION/Cancel',
  'RESULTS401ATTACHMENTSACTION/Update',
  'RESULTS401ATTACHMENTSACTION/Delete',
  'RESULTS401ATTACHMENTSACTION/View',
];
const VIEW = ALL.filter((a) => !/Save|Delete/.test(a));
const KEY_CHECK: TombstoneKeyCheck = { openingId: 42, loaded: EMPTY_KEYS, current: EMPTY_KEYS };

function renderScreen(actions: string[], status = 'APP', editEnabled = true) {
  const can = (a: string) => actions.includes(a);
  const me: MeContextShape = {
    me: { userId: 'IDIR\\X' } as Me,
    isLoading: false,
    error: null,
    can,
    reload: () => undefined,
  };
  const opening = {
    openingId: 42,
    tombstone: { keys: { ...EMPTY_KEYS, openingId: '42' }, openingStatusCode: status } as Tombstone,
    loading: false,
    failure: null,
    tab: undefined,
    criteria: EMPTY_KEYS,
    setCriteria: () => undefined,
    criteriaDirty: false,
    editEnabled,
    canUpdate: true,
    revisionCount: 1,
    saveEnabled: (a: string) => can(a) && editEnabled,
    keyCheck: () => KEY_CHECK,
    reload: async () => undefined,
    search: async () => {
      throw new Error('no');
    },
    clear: () => undefined,
    headerSave: null,
    setHeaderSave: () => undefined,
    headerNotice: null,
    setHeaderNotice: () => undefined,
    clearHeaderNotice: () => undefined,
  } as OpeningContextShape;
  return render(
    <MemoryRouter>
      <MeContext value={me}>
        <OpeningContext value={opening}>
          <AttachmentsScreen />
        </OpeningContext>
      </MeContext>
    </MemoryRouter>,
  );
}

function pickFile(file: File) {
  const input = document.querySelector('input[type="file"]') as HTMLInputElement;
  return userEvent.upload(input, file);
}

beforeEach(() => {
  vi.clearAllMocks();
  listAttachments.mockResolvedValue(LIST);
});

describe('RESULTS401 attachments', () => {
  it('lists description, file name and size in KB', async () => {
    renderScreen(ALL);
    expect(await screen.findByText('Site plan')).toBeInTheDocument();
    expect(screen.getByText('plan.pdf')).toBeInTheDocument();
    expect(screen.getByText('2.00 KB')).toBeInTheDocument();
  });

  it('shows the empty state without attachments', async () => {
    listAttachments.mockResolvedValue({ openingId: 42, rows: [] });
    renderScreen(ALL);
    expect(await screen.findByText('No records found')).toBeInTheDocument();
  });

  it('uploads a new attachment with the key check', async () => {
    saveAttachment.mockResolvedValue(LIST);
    renderScreen(ALL);
    await screen.findByText('Site plan');
    await userEvent.type(screen.getByLabelText('Description'), 'Map');
    const file = new File(['abc'], 'map.pdf', { type: 'application/pdf' });
    await pickFile(file);
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(await screen.findByText('Save successful.')).toBeInTheDocument();
    expect(saveAttachment).toHaveBeenCalledWith(42, null, null, 'Map', file, KEY_CHECK);
  });

  it('Update edits the row: its id and revision, the file optional', async () => {
    saveAttachment.mockResolvedValue(LIST);
    renderScreen(ALL);
    await screen.findByText('Site plan');
    await userEvent.click(screen.getByRole('button', { name: 'Update' }));
    const desc = screen.getByLabelText('Description');
    expect(desc).toHaveValue('Site plan');
    await userEvent.clear(desc);
    await userEvent.type(desc, 'Site plan v2');
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    await waitFor(() =>
      expect(saveAttachment).toHaveBeenCalledWith(42, 5, 2, 'Site plan v2', null, KEY_CHECK),
    );
  });

  it('shows the upload rule messages', async () => {
    saveAttachment.mockRejectedValue(
      new ApiRuleFailure(
        'x',
        [
          {
            key: 'results.error.badFile',
            severity: 'ERROR',
            field: 'file',
            message: 'Cannot upload attachment, file is corrupt or has a virus.',
          },
        ],
        422,
      ),
    );
    renderScreen(ALL);
    await screen.findByText('Site plan');
    await userEvent.type(screen.getByLabelText('Description'), 'x');
    await pickFile(new File(['x'], 'x.exe'));
    await userEvent.click(screen.getByRole('button', { name: 'Save' }));
    expect(
      (await screen.findAllByText('Cannot upload attachment, file is corrupt or has a virus.'))
        .length,
    ).toBeGreaterThan(0);
  });

  it('flags a file over 4 MB before sending', async () => {
    renderScreen(ALL);
    await screen.findByText('Site plan');
    await pickFile(new File([new Uint8Array(4 * 1024 * 1024 + 1)], 'big.pdf'));
    expect(
      screen.getByText('Uploaded attachments cannot be larger than 4 MB.'),
    ).toBeInTheDocument();
  });

  it('Retired: no save, update or delete; description and file disabled', async () => {
    renderScreen(ALL, 'RET');
    await screen.findByText('Site plan');
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Update' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Delete' })).toBeDisabled();
    expect(screen.getByLabelText('Description')).toBeDisabled();
    expect(screen.getByRole('button', { name: 'View' })).toBeEnabled();
  });

  it('Amalgamate: no save but delete allowed', async () => {
    renderScreen(ALL, 'AMG');
    await screen.findByText('Site plan');
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Delete' })).toBeEnabled();
    expect(screen.getByLabelText('Description')).toBeEnabled();
  });

  it('view roles and other-district users cannot change attachments', async () => {
    const { unmount } = renderScreen(VIEW);
    await screen.findByText('Site plan');
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Delete' })).toBeDisabled();
    unmount();
    // Legacy View used getSaveEnabled too: opening security decides.
    renderScreen(ALL, 'APP', false);
    await screen.findByText('Site plan');
    expect(screen.getByRole('button', { name: 'View' })).toBeDisabled();
  });

  it('deletes after the legacy confirmation', async () => {
    deleteAttachment.mockResolvedValue({ openingId: 42, rows: [] });
    renderScreen(ALL);
    await screen.findByText('Site plan');
    await userEvent.click(screen.getByRole('button', { name: 'Delete' }));
    const dialog = screen.getByRole('dialog');
    expect(within(dialog).getByText('Are you sure you want to delete?')).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Delete' }));
    expect(await screen.findByText('No records found')).toBeInTheDocument();
    expect(deleteAttachment).toHaveBeenCalledWith(42, 5, 2, KEY_CHECK);
  });

  it('View opens PDFs in a new tab and downloads other types', async () => {
    fetchAttachment.mockResolvedValueOnce(new Blob(['%PDF'], { type: 'application/pdf' }));
    renderScreen(ALL);
    await screen.findByText('Site plan');
    await userEvent.click(screen.getByRole('button', { name: 'View' }));
    await waitFor(() => expect(openBlobInNewTab).toHaveBeenCalled());
    fetchAttachment.mockResolvedValueOnce(new Blob(['<html>'], { type: 'text/html' }));
    await userEvent.click(screen.getByRole('button', { name: 'View' }));
    await waitFor(() =>
      expect(triggerBrowserDownload).toHaveBeenCalledWith(expect.any(Blob), 'plan.pdf'),
    );
  });
});
