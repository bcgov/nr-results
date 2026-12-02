import {
  Button,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
} from '@carbon/react';
import { useState, type FC } from 'react';

import DragDropFileInput from '@/components/DragDropFileInput';
import { DestructiveModal } from '@/components/core/DestructiveModal';
import { NoRecords } from '@/components/EmptyState/NoResults';
import { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import type { TombstoneKeyCheck } from '@/services/openingTombstone';
import { triggerBrowserDownload } from '@/utils/download';

import {
  deleteAttachment,
  fetchAttachment,
  saveAttachment,
  type Application,
  type Attachment,
  type Frpa108View,
} from './frpa108Api';
import { A, CONFIRM_DELETE, DESCRIPTION_REQUIRED, MAX_ATTACHMENTS } from './frpa108Rules';

const FORM_ID = 'frpa108-attachment';

interface Edit {
  row: Attachment | null;
  description: string;
  file: File | null;
}

const EMPTY: Edit = { row: null, description: '', file: null };

/**
 * RESULTS108 attachments (at most 5, stored in object storage): the edit row (Description, file, Save, Cancel;
 * `getSaveActivityIsEnabled`) and the grid (Description, File Name, File Size, Update / Delete with
 * `getSaveIsEnabled`, View always; View downloads, legacy sent `Content-Disposition: attachment`).
 */
const Frpa108Attachments: FC<{
  openingId: number;
  view: Frpa108View;
  application: Application;
  keyCheck: () => TombstoneKeyCheck | null;
  onView: (v: Frpa108View) => void;
  onFailure: (e: unknown) => void;
}> = ({ openingId, view, application, keyCheck, onView, onFailure }) => {
  const { can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const [edit, setEdit] = useState<Edit>(EMPTY);
  const [busy, setBusy] = useState(false);
  const [deleting, setDeleting] = useState<Attachment | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);
  const [descriptionMissing, setDescriptionMissing] = useState(false);
  useDirtyForm(FORM_ID, edit.file != null || edit.description !== (edit.row?.description ?? ''));

  const editable = view.buttons.saveActivity;
  const rowEditable = view.buttons.save;
  const fail = (e: unknown) => {
    setFailure(e instanceof Error ? e : new Error(String(e)));
    onFailure(e);
  };

  const save = () => {
    // descriptionMandatoryCheck (legacy alert); the server checks it too.
    if (edit.description.trim() === '') {
      setDescriptionMissing(true);
      return;
    }
    setDescriptionMissing(false);
    confirmDiscard(() => {
      setBusy(true);
      setFailure(null);
      saveAttachment(
        openingId,
        application.applicationId,
        edit.row,
        edit.description,
        edit.file,
        keyCheck(),
      )
        .then((v) => {
          setEdit(EMPTY);
          onView(v);
        })
        .catch(fail)
        .finally(() => setBusy(false));
    }, FORM_ID);
  };

  const remove = () => {
    if (!deleting) return;
    setBusy(true);
    deleteAttachment(openingId, application.applicationId, deleting, keyCheck())
      .then((v) => {
        setEdit(EMPTY);
        onView(v);
      })
      .catch(fail)
      .finally(() => {
        setBusy(false);
        setDeleting(null);
      });
  };

  const viewFile = (a: Attachment) =>
    fetchAttachment(openingId, application.applicationId, a.attachmentId)
      .then((blob) => triggerBrowserDownload(blob, a.name))
      .catch(fail);

  const descriptionError =
    (descriptionMissing ? DESCRIPTION_REQUIRED : undefined) ?? fieldError(failure, 'description');
  const fileError = fieldError(failure, 'file');

  return (
    <section className="results-section" aria-labelledby="frpa108-attachments-title">
      <div className="results-section__header">
        <h2 id="frpa108-attachments-title" className="results-section__title">
          Attachments
        </h2>
        <div className="results-section__actions">
          <span className="cds--label">Maximum {MAX_ATTACHMENTS} attachments.</span>
        </div>
      </div>
      <div className="results-form-grid">
        <TextInput
          id="frpa108-attachment-description"
          labelText="Attachment Description"
          maxLength={120}
          value={edit.description}
          disabled={!editable}
          invalid={!!descriptionError}
          invalidText={descriptionError}
          onChange={(e) => setEdit((x) => ({ ...x, description: e.target.value }))}
        />
        <div className="results-form-grid__wide">
          <DragDropFileInput
            label={edit.row ? `File (replaces ${edit.row.name})` : 'File'}
            file={edit.file}
            disabled={!editable}
            invalid={!!fileError}
            invalidText={fileError}
            onSelect={(file) => setEdit((x) => ({ ...x, file }))}
            onRemove={() => setEdit((x) => ({ ...x, file: null }))}
          />
        </div>
      </div>
      <div className="results-form-actions">
        <Button size="md" disabled={!editable || busy} onClick={save}>
          Save
        </Button>
        <Button
          size="md"
          kind="secondary"
          disabled={!editable}
          onClick={() => {
            setEdit(EMPTY);
            setDescriptionMissing(false);
          }}
        >
          Cancel
        </Button>
      </div>
      {application.attachments.length === 0 && (
        <NoRecords compact body="No attachments have been added to this application yet." />
      )}
      {application.attachments.length > 0 && (
        <div className="frpa108-table">
          <TableContainer>
            <Table size="sm" aria-label="Attachments">
              <TableHead>
                <TableRow>
                  <TableHeader>Description</TableHeader>
                  <TableHeader>File Name</TableHeader>
                  <TableHeader className="frpa108-num">File Size</TableHeader>
                  <TableHeader aria-label="Actions" />
                </TableRow>
              </TableHead>
              <TableBody>
                {application.attachments.map((a) => (
                  <TableRow key={a.attachmentId}>
                    <TableCell>{a.description}</TableCell>
                    <TableCell>{a.name}</TableCell>
                    <TableCell className="frpa108-num">{a.fileSizeKb} KB</TableCell>
                    <TableCell>
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!rowEditable}
                        onClick={() =>
                          confirmDiscard(() =>
                            setEdit({ row: a, description: a.description, file: null }),
                          )
                        }
                      >
                        Update
                      </Button>
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!rowEditable || busy}
                        onClick={() => setDeleting(a)}
                      >
                        Delete
                      </Button>
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!can(A.view)}
                        onClick={() => void viewFile(a)}
                      >
                        View
                      </Button>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </TableContainer>
        </div>
      )}
      {deleting && (
        <DestructiveModal
          open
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

export default Frpa108Attachments;
