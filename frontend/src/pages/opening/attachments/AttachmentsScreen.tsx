import {
  Button,
  InlineNotification,
  Pagination,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
} from '@carbon/react';
import { useEffect, useState, type FC } from 'react';

import { NoRecords } from '@/components/EmptyState/NoResults';
import DragDropFileInput from '@/components/DragDropFileInput';
import { DestructiveModal } from '@/components/core/DestructiveModal';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { openBlobInNewTab, triggerBrowserDownload } from '@/utils/download';

import '../comments/comments.scss';
import { CONFIRM_DELETE, SAVE_SUCCESS } from '../comments/commentNav';
import {
  A401_CANCEL,
  A401_DELETE,
  A401_SAVE,
  A401_UPDATE,
  A401_VIEW,
  deleteAttachment,
  fetchAttachment,
  listAttachments,
  MAX_FILE_BYTES,
  saveAttachment,
  viewableInline,
  type AttachmentList,
  type AttachmentRow,
} from './attachmentsApi';

const FORM_ID = 'attachment-edit';
const PAGE_SIZE = 10;

/** The edit row: a new attachment, or the row picked with Update. */
interface Edit {
  row: AttachmentRow | null;
  description: string;
  file: File | null;
}

const EMPTY_EDIT: Edit = { row: null, description: '', file: null };

/**
 * RESULTS401 Attachments (legacy results401Attachments.jsp), the opening tab
 * `attachments`. The edit row (Description, File, Save, Cancel) adds an
 * attachment, or changes the one picked with a row's Update; rows show
 * Description / File Name / File Size (KB) with Update, Delete and View.
 *
 * Buttons follow the legacy form: Save/Cancel/Update = isSaveEnabled (status
 * not RET/AMG and getSaveEnabled(Save)); Delete = isDeleteEnabled (status not
 * RET, getSaveEnabled(Delete)); View = getSaveEnabled(View); Description
 * disabled when RET, the file picker when RET or AMG.
 */
const AttachmentsScreen: FC = () => {
  const { openingId, tombstone, saveEnabled, keyCheck } = useOpening();
  const { can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const status = (tombstone?.openingStatusCode ?? '').trim();
  const loadKey = `${openingId ?? ''}|${tombstone?.keys.openingId ?? ''}`;

  const [result, setResult] = useState<{
    key: string;
    data: AttachmentList | null;
    failure: Error | null;
  } | null>(null);
  const [edit, setEdit] = useState<Edit>(EMPTY_EDIT);
  const [failure, setFailure] = useState<Error | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [deleting, setDeleting] = useState<AttachmentRow | null>(null);
  const [page, setPage] = useState(1);

  useEffect(() => {
    if (openingId == null) return;
    let live = true;
    listAttachments(openingId)
      .then((data) => live && setResult({ key: loadKey, data, failure: null }))
      .catch(
        (e: unknown) =>
          live &&
          setResult({
            key: loadKey,
            data: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          }),
      );
    return () => {
      live = false;
    };
  }, [openingId, loadKey]);

  const dirty = edit.file != null || edit.description !== (edit.row?.description ?? '');
  useDirtyForm(FORM_ID, dirty);

  const loading = result?.key !== loadKey;
  const data = loading ? null : (result?.data ?? null);
  const loadFailure = loading ? null : (result?.failure ?? null);

  const isSaveEnabled = status !== 'RET' && status !== 'AMG' && saveEnabled(A401_SAVE);
  const isDeleteEnabled = status !== 'RET' && saveEnabled(A401_DELETE);
  const isViewEnabled = saveEnabled(A401_VIEW);
  const descriptionEnabled = status !== 'RET';
  const browseEnabled = status !== 'RET' && status !== 'AMG';

  const fail = (e: unknown) => setFailure(e instanceof Error ? e : new Error(String(e)));

  const save = () =>
    confirmDiscard(() => {
      if (openingId == null) return;
      setBusy(true);
      setFailure(null);
      setMessage(null);
      saveAttachment(
        openingId,
        edit.row?.fileId ?? null,
        edit.row?.revisionCount ?? null,
        edit.description,
        edit.file,
        keyCheck(),
      )
        .then((list) => {
          setResult({ key: loadKey, data: list, failure: null });
          setEdit(EMPTY_EDIT);
          setMessage(SAVE_SUCCESS);
        })
        .catch(fail)
        .finally(() => setBusy(false));
    }, FORM_ID);

  // Legacy Cancel: clear the edit row and list again.
  const cancel = () => {
    setEdit(EMPTY_EDIT);
    setFailure(null);
    setMessage(null);
    if (openingId == null) return;
    listAttachments(openingId)
      .then((list) => setResult({ key: loadKey, data: list, failure: null }))
      .catch(fail);
  };

  const remove = () => {
    if (openingId == null || !deleting) return;
    setBusy(true);
    setFailure(null);
    setMessage(null);
    deleteAttachment(openingId, deleting.fileId, deleting.revisionCount, keyCheck())
      .then((list) => {
        setResult({ key: loadKey, data: list, failure: null });
        setEdit(EMPTY_EDIT);
      })
      .catch(fail)
      .finally(() => {
        setBusy(false);
        setDeleting(null);
      });
  };

  const view = (row: AttachmentRow) => {
    if (openingId == null) return;
    setFailure(null);
    fetchAttachment(openingId, row.fileId)
      .then((blob) =>
        viewableInline(blob.type)
          ? openBlobInNewTab(blob)
          : triggerBrowserDownload(blob, row.fileName),
      )
      .catch(fail);
  };

  // Client hint only; the server applies the same rule.
  const pick = (file: File) => {
    setFailure(null);
    setEdit((e) => ({ ...e, file }));
  };

  if (loading) return <SkeletonText paragraph lineCount={5} />;
  if (loadFailure) return <RuleErrorNotification failure={loadFailure} />;
  if (!data) return null;

  const rows = data.rows;
  const lastPage = Math.max(1, Math.ceil(rows.length / PAGE_SIZE));
  const current = Math.min(page, lastPage);
  const shown = rows.slice((current - 1) * PAGE_SIZE, current * PAGE_SIZE);
  const tooBig = edit.row == null && edit.file != null && edit.file.size > MAX_FILE_BYTES;
  const fileError =
    fieldError(failure, 'file') ??
    (tooBig ? 'Uploaded attachments cannot be larger than 4 MB.' : undefined);

  return (
    <section className="results-section results-attachments">
      <div className="results-section__header">
        <h2 className="results-section__title">Attachments</h2>
        {rows.length > 0 && (
          <div className="results-section__actions">
            <span>
              <strong>{rows.length}</strong> rows returned
            </span>
          </div>
        )}
      </div>
      {message && <InlineNotification kind="success" lowContrast hideCloseButton title={message} />}
      <RuleErrorNotification failure={failure} />

      <div className="results-section">
        <div className="results-form-grid">
          <div className="results-form-grid__wide">
            <TextInput
              id="attachment-description"
              labelText="Description"
              maxLength={120}
              value={edit.description}
              disabled={!descriptionEnabled}
              invalid={!!fieldError(failure, 'description')}
              invalidText={fieldError(failure, 'description')}
              onChange={(e) => setEdit((x) => ({ ...x, description: e.target.value }))}
            />
          </div>
          <div className="results-form-grid__wide">
            {/* Labelled here (not via the component's bold label) so it matches the Carbon input labels. */}
            <span className="cds--label">
              {edit.row ? `File Name (replaces ${edit.row.fileName})` : 'File Name'}
            </span>
            <DragDropFileInput
              helperText="Up to 4 MB."
              file={edit.file}
              disabled={!browseEnabled}
              invalid={!!fileError}
              invalidText={fileError}
              onSelect={pick}
              onRemove={() => setEdit((e) => ({ ...e, file: null }))}
            />
          </div>
        </div>
        <div className="results-form-actions">
          <Button
            size="md"
            kind="secondary"
            disabled={!isSaveEnabled || !can(A401_CANCEL) || busy}
            onClick={cancel}
          >
            Cancel
          </Button>
          <Button size="md" disabled={!isSaveEnabled || !can(A401_SAVE) || busy} onClick={save}>
            Save
          </Button>
        </div>
      </div>

      {rows.length === 0 ? (
        <NoRecords body="No files have been attached to this opening." />
      ) : (
        <>
          <Table size="sm">
            <TableHead>
              <TableRow>
                <TableHeader>Description</TableHeader>
                <TableHeader>File Name</TableHeader>
                <TableHeader className="results-comments__num">File Size</TableHeader>
                <TableHeader aria-label="Actions" />
              </TableRow>
            </TableHead>
            <TableBody>
              {shown.map((r) => (
                <TableRow key={r.fileId}>
                  <TableCell>{r.description}</TableCell>
                  <TableCell>{r.fileName}</TableCell>
                  <TableCell className="results-comments__num">{r.fileSizeKb} KB</TableCell>
                  <TableCell>
                    <div className="results-attachments__row-actions">
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!isSaveEnabled || !can(A401_UPDATE)}
                        onClick={() =>
                          confirmDiscard(() => {
                            setFailure(null);
                            setMessage(null);
                            setEdit({ row: r, description: r.description, file: null });
                          })
                        }
                      >
                        Update
                      </Button>
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!isDeleteEnabled || busy}
                        onClick={() => setDeleting(r)}
                      >
                        Delete
                      </Button>
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!isViewEnabled}
                        onClick={() => view(r)}
                      >
                        View
                      </Button>
                    </div>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
          {rows.length > PAGE_SIZE && (
            <Pagination
              page={current}
              pageSize={PAGE_SIZE}
              pageSizes={[PAGE_SIZE]}
              totalItems={rows.length}
              onChange={({ page: p }) => setPage(p)}
            />
          )}
        </>
      )}
      {deleting != null && (
        <DestructiveModal
          open={deleting != null}
          title="Delete attachment"
          message={CONFIRM_DELETE}
          loading={busy}
          onConfirm={remove}
          onCancel={() => setDeleting(null)}
        />
      )}
    </section>
  );
};

export default AttachmentsScreen;
