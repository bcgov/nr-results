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

import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useOpening } from '@/context/opening/useOpening';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';

import {
  AuthorizationModal,
  CommentEditorModal,
  UndeclareReasonModal,
  type CommentDraft,
} from './MilestoneModals';
import {
  authorizeMilestones,
  declareMilestone,
  getMilestones,
  readToken,
  storeToken,
  tokenMatches,
  undeclareMilestone,
  type MilestoneRow,
  type MilestonesScreen,
} from './milestonesApi';
import './Milestones.scss';

/** Legacy screen action; buttons are `${SCREEN}/<label>` (enablement is computed by the server). */
export const SCREEN = 'RESULTS325MILESTONESACTION';

/** Dirty-form id of the edit area (legacy multiformSaveCheck). */
export const FORM_ID = 'milestones-edit';

/** Legacy texts, verbatim. */
export const SAVE_SUCCESS = 'Save successful.';

/** Legacy `pg:pager maxPageItems="20"`. */
export const PAGE_SIZE = 20;

/** The edit area (legacy `saveBean`): the selected row plus what may be changed. */
interface EditArea {
  row: MilestoneRow;
  declaredDate: string;
  extentFeasibleDeclaredInd: string;
  comments: CommentDraft[];
}

const toDrafts = (row: MilestoneRow): CommentDraft[] =>
  row.comments.map((c) => ({
    uid: `c${c.commentId}`,
    commentId: c.commentId,
    revisionCount: c.revisionCount,
    commentDate: c.commentDate,
    commentText: c.commentText,
    updateUserid: c.updateUserid,
  }));

const areaOf = (row: MilestoneRow): EditArea => ({
  row,
  declaredDate: row.declaredDate,
  extentFeasibleDeclaredInd: row.extentFeasibleDeclaredInd,
  comments: toDrafts(row),
});

/** New comments with text, and saved comments whose text changed (legacy saved only changed ones). */
const changedComments = (a: EditArea) =>
  a.comments.filter((c) => {
    if (c.commentText === '') return false;
    if (c.commentId == null) return true;
    const original = a.row.comments.find((o) => o.commentId === c.commentId);
    return original == null || original.commentText !== c.commentText;
  });

const isDirty = (a: EditArea | null) =>
  a != null &&
  (a.declaredDate !== a.row.declaredDate ||
    a.extentFeasibleDeclaredInd !== a.row.extentFeasibleDeclaredInd ||
    changedComments(a).length > 0);

type Message = { kind: 'success' | 'info'; text: string };

/** Legacy `pg:vcrNavigator`: first / previous / next / last over 20-row pages. */
const VcrNavigator: FC<{ page: number; pages: number; onChange: (p: number) => void }> = ({
  page,
  pages,
  onChange,
}) => (
  <nav className="milestones__vcr" aria-label="Milestone pages">
    <Button size="sm" kind="ghost" disabled={page <= 0} onClick={() => onChange(0)}>
      |&lt;
    </Button>
    <Button size="sm" kind="ghost" disabled={page <= 0} onClick={() => onChange(page - 1)}>
      &lt;
    </Button>
    <span className="milestones__vcr-page">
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

const isFg = (row: MilestoneRow) => row.silvMilestoneType === 'FG';

/**
 * RESULTS325 Milestones (legacy results325Milestones.jsp): the opening's SU milestones, the edit area of the
 * row picked with Update (after the RESULTS326 authorization confirmation), Undeclare with a reason, and the
 * milestone comment popup. Button states come from the server (Results325ButtonManager), which also enforces
 * them on Save / Undeclare.
 */
const MilestonesBody: FC<{ openingId: number }> = ({ openingId }) => {
  const { tombstone, keyCheck, reload, revisionCount } = useOpening();
  const { me } = useMe();
  const { confirmDiscard } = useUnsavedChanges();

  const [data, setData] = useState<MilestonesScreen | null>(null);
  const [loading, setLoading] = useState(true);
  const [failure, setFailure] = useState<Error | null>(null);
  const [messages, setMessages] = useState<Message[]>([]);
  const [page, setPage] = useState(0);
  const [edit, setEdit] = useState<EditArea | null>(null);
  const [busy, setBusy] = useState(false);
  const [authorizing, setAuthorizing] = useState<MilestoneRow | null>(null);
  const [undeclaring, setUndeclaring] = useState<MilestoneRow | null>(null);
  const [commentsOf, setCommentsOf] = useState<{
    readOnly: boolean;
    drafts: CommentDraft[];
  } | null>(null);

  const rows = data?.rows ?? [];
  const pages = Math.max(1, Math.ceil(rows.length / PAGE_SIZE));
  const shown = rows.slice(page * PAGE_SIZE, page * PAGE_SIZE + PAGE_SIZE);

  useDirtyForm(FORM_ID, isDirty(edit));

  /**
   * Fresh screen data (legacy handleGet): first page. Legacy "No records found." when empty is the
   * empty state in place of the table.
   */
  const show = useCallback((next: MilestonesScreen, done?: Message) => {
    setData(next);
    setPage(0);
    setMessages(done ? [done] : []);
  }, []);

  useEffect(() => {
    let live = true;
    getMilestones(openingId)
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

  const clearMessages = () => {
    setFailure(null);
    setMessages([]);
  };

  const fail = (e: unknown) => setFailure(e instanceof Error ? e : new Error(String(e)));

  /** Update: ask RESULTS326 unless this session's token matches (opening, licence, user). */
  const startUpdate = (row: MilestoneRow) => {
    clearMessages();
    const licence = tombstone?.keys.forestFileId ?? '';
    if (tokenMatches(readToken(), String(openingId), licence, me?.userId ?? '')) {
      setEdit(areaOf(row));
    } else {
      setAuthorizing(row);
    }
  };

  const authorized = async () => {
    const row = authorizing;
    setAuthorizing(null);
    if (!row) return;
    try {
      storeToken(await authorizeMilestones(openingId));
      setEdit(areaOf(row));
    } catch (e) {
      fail(e);
    }
  };

  const save = async () => {
    if (!edit || edit.row.revisionCount == null) return;
    setBusy(true);
    clearMessages();
    try {
      const next = await declareMilestone(openingId, {
        keyCheck: keyCheck(),
        openingRevisionCount: revisionCount,
        stockingStandardUnitId: edit.row.stockingStandardUnitId,
        silvMilestoneType: edit.row.silvMilestoneType,
        revisionCount: edit.row.revisionCount,
        declaredDate: edit.declaredDate,
        extentFeasibleDeclaredInd: edit.extentFeasibleDeclaredInd,
        authorized: true,
        comments: changedComments(edit).map((c) => ({
          commentId: c.commentId,
          revisionCount: c.revisionCount,
          commentText: c.commentText,
        })),
      });
      setEdit(null);
      show(next, { kind: 'success', text: SAVE_SUCCESS });
      await reload();
    } catch (e) {
      // Legacy rolled back and kept the edit area as typed.
      fail(e);
    } finally {
      setBusy(false);
    }
  };

  const undeclare = async (row: MilestoneRow, reason: string) => {
    setUndeclaring(null);
    if (row.revisionCount == null) return;
    setBusy(true);
    clearMessages();
    try {
      const next = await undeclareMilestone(openingId, {
        keyCheck: keyCheck(),
        openingRevisionCount: revisionCount,
        stockingStandardUnitId: row.stockingStandardUnitId,
        silvMilestoneType: row.silvMilestoneType,
        revisionCount: row.revisionCount,
        undeclareReason: reason,
      });
      setEdit(null);
      show(next, { kind: 'success', text: SAVE_SUCCESS });
      await reload();
    } catch (e) {
      fail(e);
    } finally {
      setBusy(false);
    }
  };

  const saveEnabled = !!data?.saveAllowed && edit != null && !busy;

  return (
    <section className="results-section milestones">
      <div className="results-section__header">
        <h2 className="results-section__title">Milestones</h2>
        <div className="results-section__actions">
          <span>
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

      <ReadOnlyField label="Compliance Date Indicator" compact>
        {data?.complianceDateInd ?? ''}
      </ReadOnlyField>

      <form
        className="results-section"
        aria-label="Milestone"
        onSubmit={(e) => {
          e.preventDefault();
          confirmDiscard(() => void save(), FORM_ID);
        }}
      >
        <div className="results-form-grid">
          <ReadOnlyField label="SU">{edit?.row.standardsUnitId}</ReadOnlyField>
          <ReadOnlyField label="SU Area">{edit?.row.netArea}</ReadOnlyField>
          <ReadOnlyField label="Declaration Type">{edit?.row.silvMilestone}</ReadOnlyField>
          <ReadOnlyField label="Due Early">{edit?.row.dueEarly}</ReadOnlyField>
          <ReadOnlyField label="Due Late">{edit?.row.dueLate}</ReadOnlyField>
          <TextInput
            id="ms-declared-date"
            labelText="Declared Date (YYYY-MM-DD)"
            placeholder="YYYY-MM-DD"
            maxLength={10}
            value={edit?.declaredDate ?? ''}
            disabled={edit == null || !!data?.declaredDateDisabled}
            invalid={!!fieldError(failure, 'declaredDate')}
            invalidText={fieldError(failure, 'declaredDate')}
            onChange={(e) => {
              const v = e.target.value;
              setEdit((a) => (a ? { ...a, declaredDate: v } : a));
            }}
          />
          <ReadOnlyField label="User ID">{edit?.row.declaredUserid}</ReadOnlyField>
          <ReadOnlyField label="Cmt">
            {edit && (
              <Button
                size="sm"
                kind="ghost"
                onClick={() => setCommentsOf({ readOnly: false, drafts: edit.comments })}
              >
                {edit.row.commentInd}
              </Button>
            )}
          </ReadOnlyField>
          <ReadOnlyField label="Submission Date">{edit?.row.submissionDate}</ReadOnlyField>
          {edit && isFg(edit.row) && (
            <RadioButtonGroup
              name="ms-dep"
              legendText="DEP"
              valueSelected={edit.extentFeasibleDeclaredInd}
              onChange={(v) => {
                const value = String(v ?? '');
                setEdit((a) => (a ? { ...a, extentFeasibleDeclaredInd: value } : a));
              }}
            >
              <RadioButton id="ms-dep-yes" labelText="Yes" value="Y" />
              <RadioButton id="ms-dep-no" labelText="No" value="N" />
            </RadioButtonGroup>
          )}
        </div>
        <div className="results-form-actions">
          <Button
            type="button"
            size="md"
            kind="secondary"
            disabled={!saveEnabled}
            onClick={() => {
              clearMessages();
              setEdit(null);
            }}
          >
            Cancel
          </Button>
          <Button type="submit" size="md" disabled={!saveEnabled}>
            Save
          </Button>
        </div>
      </form>

      {loading ? (
        <SkeletonText paragraph lineCount={4} />
      ) : data && rows.length === 0 ? (
        <NoRecords body="This opening has no standards units with milestones yet." />
      ) : (
        rows.length > 0 && (
          <div className="milestones__table-wrap">
            <Table size="sm" className="milestones__table">
              <TableHead>
                <TableRow>
                  <TableHeader scope="col" className="milestones__numeric">
                    SU
                  </TableHeader>
                  <TableHeader scope="col" className="milestones__numeric">
                    SU Area
                  </TableHeader>
                  <TableHeader scope="col">Declaration Type</TableHeader>
                  <TableHeader scope="col">Due Early</TableHeader>
                  <TableHeader scope="col">Due Late</TableHeader>
                  <TableHeader scope="col">Declared Date (YYYY-MM-DD)</TableHeader>
                  <TableHeader scope="col">User ID</TableHeader>
                  <TableHeader scope="col">Cmt</TableHeader>
                  <TableHeader scope="col">DEP</TableHeader>
                  <TableHeader scope="col">Submission Date</TableHeader>
                  <TableHeader scope="col">
                    <span className="cds--visually-hidden">Actions</span>
                  </TableHeader>
                </TableRow>
              </TableHead>
              <TableBody>
                {shown.map((r) => (
                  <TableRow key={`${r.stockingStandardUnitId}-${r.silvMilestoneType}`}>
                    <TableCell className="milestones__numeric">{r.standardsUnitId}</TableCell>
                    <TableCell className="milestones__numeric">{r.netArea}</TableCell>
                    <TableCell>{r.silvMilestone}</TableCell>
                    <TableCell>{r.dueEarly}</TableCell>
                    <TableCell>{r.dueLate}</TableCell>
                    <TableCell>{r.declaredDate}</TableCell>
                    <TableCell>{r.declaredUserid}</TableCell>
                    <TableCell>
                      {r.commentInd === 'Yes' ? (
                        <Button
                          size="sm"
                          kind="ghost"
                          onClick={() => setCommentsOf({ readOnly: true, drafts: toDrafts(r) })}
                        >
                          Yes
                        </Button>
                      ) : (
                        r.commentInd
                      )}
                    </TableCell>
                    <TableCell>{isFg(r) ? r.extentFeasibleDeclaredInd : ''}</TableCell>
                    <TableCell>{r.submissionDate}</TableCell>
                    <TableCell className="milestones__row-actions">
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!r.updateEnabled || busy}
                        onClick={() => confirmDiscard(() => startUpdate(r))}
                      >
                        Update
                      </Button>
                      <Button
                        size="sm"
                        kind="ghost"
                        disabled={!r.undeclareEnabled || busy}
                        onClick={() => setUndeclaring(r)}
                      >
                        Undeclare
                      </Button>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        )
      )}

      {authorizing && (
        <AuthorizationModal
          open
          onAuthorized={() => void authorized()}
          onNotAuthorized={() => setAuthorizing(null)}
        />
      )}
      {undeclaring && (
        <UndeclareReasonModal
          open
          onSubmit={(reason) => void undeclare(undeclaring, reason)}
          onClose={() => setUndeclaring(null)}
        />
      )}
      {commentsOf && (
        <CommentEditorModal
          open
          readOnly={commentsOf.readOnly}
          comments={commentsOf.drafts}
          onClose={() => setCommentsOf(null)}
          onSave={(drafts) => {
            setEdit((a) => (a ? { ...a, comments: drafts } : a));
            setCommentsOf(null);
          }}
        />
      )}
    </section>
  );
};

const MilestonesTab: FC = () => {
  const { openingId, tombstone } = useOpening();
  if (openingId == null) return null;
  // Tab entry / tombstone Go: legacy cleared the edit area and re-read.
  return (
    <MilestonesBody key={`${openingId}|${tombstone?.keys.openingId ?? ''}`} openingId={openingId} />
  );
};

export default MilestonesTab;
