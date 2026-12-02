import { Button, InlineNotification, SkeletonText, TextArea } from '@carbon/react';
import { useEffect, useState, type FC } from 'react';
import { useLocation, useNavigate, useParams, useSearchParams } from 'react-router-dom';

import { DestructiveModal } from '@/components/core/DestructiveModal';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';

import CommentHeaderView from './CommentHeaderView';
import {
  CONFIRM_DELETE,
  DELETE_SUCCESS,
  editorPath,
  listPath,
  SAVE_SUCCESS,
  useCommentNav,
  useCommentScope,
} from './commentNav';
import {
  A132_ADD,
  A132_CANCEL,
  A132_DELETE,
  A132_SAVE,
  deleteComment,
  getComment,
  newComment,
  saveComment,
  type CommentDetail,
} from './commentsApi';

const FORM_ID = 'comment-editor';

/**
 * RESULTS132 Comment Editor (legacy results132CommentEditor.jsp): one comment
 * of the owner (`:commentId`) or a new one (`new`), its type from `?type=`.
 * Save, Add New, Delete and Cancel follow legacy getSaveAllowed: the button's
 * action, type not STOCKING, opening not Retired / Amalgamate (and the
 * opening's write fence, which the server applies).
 */
const CommentEditorScreen: FC = () => {
  const nav = useCommentNav();
  const { openingId, canUpdate } = useCommentScope();
  const { can } = useMe();
  const { confirmDiscard } = useUnsavedChanges();
  const navigate = useNavigate();
  const location = useLocation();
  const { commentId: idParam } = useParams();
  const [params] = useSearchParams();
  const type = params.get('type') ?? '';
  const commentId = idParam && idParam !== 'new' ? Number(idParam) : null;
  const loadKey = `${openingId ?? ''}|${type}|${idParam ?? ''}`;

  const [loaded, setLoaded] = useState<{
    key: string;
    data: CommentDetail | null;
    failure: Error | null;
  } | null>(null);
  const [text, setText] = useState<{ key: string; value: string } | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);
  const [message, setMessage] = useState<string | null>(
    (location.state as { message?: string } | null)?.message ?? null,
  );
  const [busy, setBusy] = useState(false);
  const [confirming, setConfirming] = useState(false);

  useEffect(() => {
    if (openingId == null) return;
    let live = true;
    const req =
      commentId == null
        ? newComment(openingId, nav.owner, type)
        : getComment(openingId, nav.owner, type, commentId);
    req
      .then((data) => live && setLoaded({ key: loadKey, data, failure: null }))
      .catch(
        (e: unknown) =>
          live &&
          setLoaded({
            key: loadKey,
            data: null,
            failure: e instanceof Error ? e : new Error(String(e)),
          }),
      );
    return () => {
      live = false;
    };
  }, [openingId, nav.owner, type, commentId, loadKey]);

  const data = loaded?.key === loadKey ? loaded.data : null;
  const loadFailure = loaded?.key === loadKey ? loaded.failure : null;
  const savedText = data?.commentText ?? '';
  const value = text?.key === loadKey ? text.value : savedText;
  useDirtyForm(FORM_ID, value !== savedText);

  const allowed =
    !!data && canUpdate && data.type.toUpperCase() !== 'STOCKING' && !data.statusLocked;
  const backToList = () => navigate(listPath(nav, type || null));

  const save = () =>
    confirmDiscard(() => {
      if (openingId == null || !data) return;
      setBusy(true);
      setFailure(null);
      setMessage(null);
      saveComment(openingId, nav.owner, type, data.commentId, data.revisionCount, value)
        .then((saved) => {
          setText(null);
          setMessage(SAVE_SUCCESS);
          if (data.commentId == null && saved.commentId != null) {
            navigate(editorPath(nav, type, saved.commentId), {
              replace: true,
              state: { message: SAVE_SUCCESS },
            });
          } else {
            setLoaded({ key: loadKey, data: saved, failure: null });
          }
        })
        .catch((e: unknown) => setFailure(e instanceof Error ? e : new Error(String(e))))
        .finally(() => setBusy(false));
    }, FORM_ID);

  const remove = () => {
    if (openingId == null || data?.commentId == null) return;
    setBusy(true);
    setFailure(null);
    deleteComment(openingId, nav.owner, type, data.commentId)
      .then(() => {
        setConfirming(false);
        setText(null);
        navigate(listPath(nav, type || null), { state: { message: DELETE_SUCCESS } });
      })
      .catch((e: unknown) => {
        setConfirming(false);
        setFailure(e instanceof Error ? e : new Error(String(e)));
      })
      .finally(() => setBusy(false));
  };

  // Legacy Cancel: reload a saved comment, or clear the text of a new one.
  const cancel = () => {
    setFailure(null);
    setMessage(null);
    setText({ key: loadKey, value: savedText });
  };

  const addNew = () =>
    confirmDiscard(() => {
      setMessage(null);
      setFailure(null);
      setText(null);
      navigate(editorPath(nav, type, 'new'));
    });

  if (!data && !loadFailure) return <SkeletonText paragraph lineCount={6} />;

  return (
    <section className="results-section results-comments">
      <div className="results-section__header">
        <h2 className="results-section__title">Comment Editor</h2>
        <div className="results-section__actions">
          <Button size="sm" kind="secondary" onClick={() => confirmDiscard(backToList)}>
            Back
          </Button>
        </div>
      </div>
      {data && (
        <CommentHeaderView
          header={data.header}
          source={nav.owner.source}
          activityTreatmentUnitId={nav.owner.activityTreatmentUnitId}
        />
      )}
      {data && (
        <div className="results-form-grid">
          <ReadOnlyField label="Source" compact>
            {data.source}
          </ReadOnlyField>
          <ReadOnlyField label="Type" compact data-testid="comment-type">
            {data.type}
          </ReadOnlyField>
          <ReadOnlyField label="Comment Date" compact>
            {data.commentDate ?? ''}
          </ReadOnlyField>
          <ReadOnlyField label="Last Updated By" compact>
            {data.updateUserid ?? ''}
          </ReadOnlyField>
        </div>
      )}
      {message && <InlineNotification kind="success" lowContrast hideCloseButton title={message} />}
      <RuleErrorNotification failure={failure ?? loadFailure} />
      {data && (
        <>
          <TextArea
            id="comment-text"
            labelText="Comment"
            hideLabel
            rows={12}
            value={value}
            disabled={!allowed || !can(A132_SAVE)}
            invalid={!!fieldError(failure, 'commentText')}
            invalidText={fieldError(failure, 'commentText')}
            onChange={(e) => setText({ key: loadKey, value: e.target.value })}
          />
          <div className="results-form-actions">
            <Button size="sm" disabled={!allowed || !can(A132_SAVE) || busy} onClick={save}>
              Save
            </Button>
            <Button
              size="sm"
              kind="secondary"
              disabled={!allowed || !can(A132_ADD) || busy}
              onClick={addNew}
            >
              Add New
            </Button>
            <Button
              size="sm"
              kind="danger--tertiary"
              disabled={!allowed || !can(A132_DELETE) || data.commentId == null || busy}
              onClick={() => setConfirming(true)}
            >
              Delete
            </Button>
            <Button
              size="sm"
              kind="ghost"
              disabled={!allowed || !can(A132_CANCEL) || busy}
              onClick={cancel}
            >
              Cancel
            </Button>
          </div>
        </>
      )}
      {confirming && (
        <DestructiveModal
          open={confirming}
          title="Delete comment"
          message={CONFIRM_DELETE}
          loading={busy}
          onConfirm={remove}
          onCancel={() => setConfirming(false)}
        />
      )}
    </section>
  );
};

export default CommentEditorScreen;
