import {
  Button,
  InlineNotification,
  RadioButton,
  RadioButtonGroup,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
} from '@carbon/react';
import { useCallback, useEffect, useState, type FC } from 'react';

import ConfirmationModal from '@/components/ConfirmationModal';
import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';

import {
  deleteTenure,
  getTenures,
  saveTenure,
  type MultiTenure,
  type TenureRow,
} from './multiTenureApi';
import './MultiTenureScreen.scss';

/** Legacy screen action; buttons are `${SCREEN}/<label>`. */
export const SCREEN = 'RESULTS305MULTITENUREACTION';
export const SAVE = `${SCREEN}/Save`;
export const CANCEL = `${SCREEN}/Cancel`;
export const UPDATE = `${SCREEN}/Update`;
export const DELETE = `${SCREEN}/Delete`;

/** Dirty-form id of the edit area (legacy multiformSaveCheck on Save). */
export const FORM_ID = 'multi-tenure-edit';

/** Legacy texts, verbatim. */
export const SAVE_SUCCESS = 'Save successful.';
export const DELETE_SUCCESS = 'Delete successful.';
export const CONFIRM_DELETE = 'Are you sure you want to delete?';

/** Legacy `pg:pager maxPageItems="4"`. */
export const PAGE_SIZE = 4;

/** `Results305MultiTenureForm.getSaveEnabled`: buttons off for Retired / Amalgamated openings. */
const LOCKED_STATUSES = ['RET', 'AMG'];

/** The edit area (legacy `saveBean`). */
interface EditArea {
  cutBlockOpenAdminId: number | null;
  /** Set when a listed row was loaded with Update (then the tenure fields are read-only). */
  revisionCount: number | null;
  forestFileId: string;
  cuttingPermitId: string;
  cutBlockId: string;
  timberMark: string;
  primeLicenceInd: string;
}

/**
 * Legacy `clearSaveBean` + `defaultRadio`: an empty edit area whose Primary
 * Licence is "Yes" when no tenure is listed at that moment, else "No".
 */
const cleared = (rowsShown: number): EditArea => ({
  cutBlockOpenAdminId: null,
  revisionCount: null,
  forestFileId: '',
  cuttingPermitId: '',
  cutBlockId: '',
  timberMark: '',
  primeLicenceInd: rowsShown === 0 ? 'Yes' : 'No',
});

const sameArea = (a: EditArea, b: EditArea) =>
  (Object.keys(a) as (keyof EditArea)[]).every((k) => a[k] === b[k]);

type Message = { kind: 'success' | 'info'; text: string };

const COLUMNS: { key: keyof TenureRow; header: string; numeric?: boolean }[] = [
  { key: 'forestFileId', header: 'Licence Number' },
  { key: 'cuttingPermitId', header: 'Cutting Permit' },
  { key: 'cutBlockId', header: 'Cut Block' },
  { key: 'timberMark', header: 'Timber Mark' },
  { key: 'plannedGrossBlockArea', header: 'Planned Gross Area (ha)', numeric: true },
  { key: 'plannedNetBlockArea', header: 'Planned Net Area (ha)', numeric: true },
  { key: 'openingPrimeLicenceInd', header: 'Primary Licence' },
  { key: 'blockStatusSt', header: 'Stat' },
  { key: 'blkForestFileId', header: 'Managed By Licence' },
  { key: 'blkCutPermitId', header: 'Managed By Cutting Permit' },
];

/** Legacy `pg:vcrNavigator`: first / previous / next / last over 4-row pages. */
const VcrNavigator: FC<{ page: number; pages: number; onChange: (p: number) => void }> = ({
  page,
  pages,
  onChange,
}) => (
  <nav className="multi-tenure__vcr" aria-label="Tenure pages">
    <Button size="sm" kind="ghost" disabled={page <= 0} onClick={() => onChange(0)}>
      |&lt;
    </Button>
    <Button size="sm" kind="ghost" disabled={page <= 0} onClick={() => onChange(page - 1)}>
      &lt;
    </Button>
    <span className="multi-tenure__vcr-page">
      Page {page + 1} of {pages}
    </span>
    <Button size="sm" kind="ghost" disabled={page >= pages - 1} onClick={() => onChange(page + 1)}>
      &gt;
    </Button>
    <Button size="sm" kind="ghost" disabled={page >= pages - 1} onClick={() => onChange(pages - 1)}>
      &gt;|
    </Button>
  </nav>
);

/**
 * RESULTS305 Multi-Tenure (legacy results305MultiTenure.jsp): the opening's
 * tenures (CUT_BLOCK_OPEN_ADMIN rows), an edit area to add a tenure or change
 * a listed tenure's Primary Licence, and per-row Update / Delete.
 *
 * Buttons follow legacy getSaveEnabled: opening not RET/AMG, the opening's
 * edit security, and the WebADE action (legacy checked `/Save` for all four;
 * each also needs its own action to be posted). The SIL003 Cut Block search
 * (timber mark magnifier) is not ported yet: the values are typed.
 */
const MultiTenureBody: FC<{ openingId: number }> = ({ openingId }) => {
  const { tombstone, saveEnabled, keyCheck, reload } = useOpening();
  const { can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();

  const [data, setData] = useState<MultiTenure | null>(null);
  const [loading, setLoading] = useState(true);
  const [failure, setFailure] = useState<Error | null>(null);
  const [messages, setMessages] = useState<Message[]>([]);
  const [page, setPage] = useState(0);
  const [baseline, setBaseline] = useState<EditArea>(() => cleared(0));
  const [edit, setEdit] = useState<EditArea>(() => cleared(0));
  const [busy, setBusy] = useState(false);
  const [toDelete, setToDelete] = useState<TenureRow | null>(null);

  const rows = data?.rows ?? [];
  const pages = Math.max(1, Math.ceil(rows.length / PAGE_SIZE));
  const shown = rows.slice(page * PAGE_SIZE, page * PAGE_SIZE + PAGE_SIZE);
  const editing = edit.revisionCount != null;

  useDirtyForm(FORM_ID, !sameArea(edit, baseline));

  const resetEdit = useCallback((rowsShown: number) => {
    const c = cleared(rowsShown);
    setBaseline(c);
    setEdit(c);
  }, []);

  /**
   * Shows fresh screen data (legacy handleGet): first page. Legacy "No records found." when empty is
   * the empty state under the edit area.
   */
  const show = useCallback((next: MultiTenure, done?: Message) => {
    setData(next);
    setPage(0);
    setMessages(done ? [done] : []);
  }, []);

  useEffect(() => {
    let live = true;
    getTenures(openingId)
      .then((d) => {
        if (live) show(d);
      })
      .catch((e: unknown) => {
        if (live) setFailure(e instanceof Error ? e : new Error(String(e)));
      })
      .finally(() => {
        if (live) setLoading(false);
      });
    return () => {
      live = false;
    };
  }, [openingId, show]);

  const locked = LOCKED_STATUSES.includes(tombstone?.openingStatusCode ?? '');
  const enabled = (action: string) => !locked && saveEnabled(SAVE) && can(action) && !busy;

  const set = (field: keyof EditArea) => (value: string) =>
    setEdit((e) => ({ ...e, [field]: value }));

  const save = async () => {
    setBusy(true);
    setFailure(null);
    setMessages([]);
    try {
      const next = await saveTenure(openingId, {
        keyCheck: keyCheck(),
        cutBlockOpenAdminId: edit.cutBlockOpenAdminId,
        revisionCount: edit.revisionCount,
        forestFileId: edit.forestFileId,
        cuttingPermitId: edit.cuttingPermitId,
        cutBlockId: edit.cutBlockId,
        timberMark: edit.timberMark,
        primeLicenceInd: edit.primeLicenceInd,
      });
      // Legacy cleared the edit area before re-reading, so its default follows the rows shown before the save.
      resetEdit(rows.length);
      show(next, { kind: 'success', text: SAVE_SUCCESS });
      await reload();
    } catch (e) {
      // Legacy rolled back and kept the edit area as typed.
      setFailure(e instanceof Error ? e : new Error(String(e)));
    } finally {
      setBusy(false);
    }
  };

  const remove = async (row: TenureRow) => {
    setFailure(null);
    setMessages([]);
    // Legacy handleDelete cleared the edit area whatever the outcome.
    resetEdit(rows.length);
    try {
      const next = await deleteTenure(openingId, row.cutBlockOpenAdminId, {
        keyCheck: keyCheck(),
        revisionCount: row.revisionCount,
        forestFileId: row.forestFileId,
        cuttingPermitId: row.cuttingPermitId,
        cutBlockId: row.cutBlockId,
        timberMark: row.timberMark,
        primeLicenceInd: row.openingPrimeLicenceInd,
      });
      show(next, { kind: 'success', text: DELETE_SUCCESS });
      await reload();
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error(String(e)));
    }
  };

  /** Update: the row goes into the edit area (legacy posted the row's hidden fields into saveBean). */
  const loadRow = (row: TenureRow) => {
    setFailure(null);
    setMessages([]);
    const area: EditArea = {
      cutBlockOpenAdminId: row.cutBlockOpenAdminId,
      revisionCount: row.revisionCount,
      forestFileId: row.forestFileId,
      cuttingPermitId: row.cuttingPermitId,
      cutBlockId: row.cutBlockId,
      timberMark: row.timberMark,
      primeLicenceInd: row.openingPrimeLicenceInd,
    };
    setBaseline(area);
    setEdit(area);
  };

  const cancel = () => {
    setFailure(null);
    setMessages([]);
    resetEdit(rows.length);
  };

  return (
    <section className="results-section multi-tenure">
      <div className="results-section__header">
        <h2 className="results-section__title">Multi-Tenure</h2>
        <div className="results-section__actions">
          <span className="multi-tenure__count">
            <strong>{rows.length}</strong> rows returned
          </span>
          {!loading && rows.length > 0 && (
            <VcrNavigator page={page} pages={pages} onChange={setPage} />
          )}
        </div>
      </div>

      <RuleErrorNotification failure={failure} />
      {messages.map((m) => (
        <InlineNotification key={m.text} kind={m.kind} lowContrast hideCloseButton title={m.text} />
      ))}

      <form
        className="results-section"
        aria-label="Tenure"
        onSubmit={(e) => {
          e.preventDefault();
          confirmDiscard(() => void save(), FORM_ID);
        }}
      >
        <div className="results-form-grid">
          <TextInput
            id="mt-licence"
            labelText="Licence Number"
            maxLength={6}
            value={edit.forestFileId}
            disabled={editing}
            invalid={!!fieldError(failure, 'forestFileId')}
            invalidText={fieldError(failure, 'forestFileId')}
            onChange={(e) => set('forestFileId')(e.target.value)}
          />
          <TextInput
            id="mt-cp"
            labelText="Cutting Permit"
            maxLength={3}
            value={edit.cuttingPermitId}
            disabled={editing}
            onChange={(e) => set('cuttingPermitId')(e.target.value)}
          />
          <TextInput
            id="mt-block"
            labelText="Cut Block"
            maxLength={10}
            value={edit.cutBlockId}
            disabled={editing}
            onChange={(e) => set('cutBlockId')(e.target.value)}
          />
          <TextInput
            id="mt-mark"
            labelText="Timber Mark"
            maxLength={6}
            value={edit.timberMark}
            disabled={editing}
            onChange={(e) => set('timberMark')(e.target.value)}
          />
          <RadioButtonGroup
            name="mt-prime"
            legendText="Primary Licence"
            valueSelected={edit.primeLicenceInd}
            onChange={(v) => set('primeLicenceInd')(String(v ?? ''))}
          >
            <RadioButton id="mt-prime-yes" labelText="Yes" value="Yes" />
            <RadioButton id="mt-prime-no" labelText="No" value="No" />
          </RadioButtonGroup>
        </div>
        <div className="results-form-actions">
          <Button
            type="button"
            size="md"
            kind="secondary"
            disabled={!enabled(CANCEL)}
            onClick={cancel}
          >
            Cancel
          </Button>
          <Button type="submit" size="md" disabled={!enabled(SAVE)}>
            Save
          </Button>
        </div>
      </form>

      {loading ? (
        <SkeletonText paragraph lineCount={4} />
      ) : data && rows.length === 0 ? (
        <NoRecords body="No tenures have been recorded for this opening." />
      ) : (
        rows.length > 0 && (
          <div className="multi-tenure__table-wrap">
            <Table size="sm" className="multi-tenure__table">
              <TableHead>
                <TableRow>
                  {COLUMNS.map((c) => (
                    <TableHeader
                      key={c.key}
                      scope="col"
                      className={c.numeric ? 'multi-tenure__numeric' : undefined}
                    >
                      {c.header}
                    </TableHeader>
                  ))}
                  <TableHeader scope="col">
                    <span className="cds--visually-hidden">Actions</span>
                  </TableHeader>
                </TableRow>
              </TableHead>
              <TableBody>
                {shown.map((r) => (
                  <TableRow key={r.cutBlockOpenAdminId}>
                    {COLUMNS.map((c) => (
                      <TableCell
                        key={c.key}
                        className={c.numeric ? 'multi-tenure__numeric' : undefined}
                      >
                        {String(r[c.key])}
                      </TableCell>
                    ))}
                    <TableCell className="multi-tenure__row-actions">
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!enabled(UPDATE)}
                        onClick={() => loadRow(r)}
                      >
                        Update
                      </Button>
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!enabled(DELETE)}
                        onClick={() => setToDelete(r)}
                      >
                        Delete
                      </Button>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        )
      )}

      {toDelete != null && (
        <ConfirmationModal
          open={toDelete != null}
          onClose={() => setToDelete(null)}
          heading="Delete tenure"
          confirmLabel="Delete"
          danger
          onConfirm={async () => {
            const row = toDelete;
            setToDelete(null);
            if (row) await remove(row);
          }}
        >
          {CONFIRM_DELETE}
        </ConfirmationModal>
      )}
    </section>
  );
};

const MultiTenureScreen: FC = () => {
  const { openingId, tombstone } = useOpening();
  if (openingId == null) return null;
  // Tab entry / tombstone Go: legacy Go cleared the list and the edit area (Primary Licence "Yes"),
  // then re-read. A new key remounts the body with that fresh state.
  return (
    <MultiTenureBody
      key={`${openingId}|${tombstone?.keys.openingId ?? ''}`}
      openingId={openingId}
    />
  );
};

export default MultiTenureScreen;
