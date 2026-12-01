import { Button, Tab, TabList, TabPanel, TabPanels, Tabs, TextArea } from '@carbon/react';
import { useState, type FC } from 'react';

import { Modal } from '@/components/Modal';

/** RESULTS326 text, verbatim (results326AuthorizationConfirm.jsp). */
export const AUTHORIZATION_TEXT =
  'I am authorized by the holder of the silviculture obligations to make this submission ' +
  'and I confirm that I have the appropriate professional designation to make this submission.';

/** getUndeclareReason.jsp texts, verbatim (including the legacy "maximun" and the missing space). */
export const UNDECLARE_MAX = 1980;
export const UNDECLARE_TOO_LONG =
  'The undeclare note exceeds the maximun of 1980 characters allowed.' +
  'Press Ok to truncate the note or Cancel to edit the note';
export const UNDECLARE_REQUIRED = 'Undeclare note is a required field. Please enter a note';

/** RESULTS326 Authorization Confirmation: Authorized / Not Authorized. */
export const AuthorizationModal: FC<{
  open: boolean;
  onAuthorized: () => void;
  onNotAuthorized: () => void;
}> = ({ open, onAuthorized, onNotAuthorized }) => (
  <Modal
    open={open}
    modalHeading="Authorization Confirmation"
    passiveModal
    className="results-dialog"
    preventCloseOnClickOutside
    onRequestClose={onNotAuthorized}
  >
    <p>{AUTHORIZATION_TEXT}</p>
    <div className="results-dialog__actions">
      <Button kind="tertiary" onClick={onNotAuthorized}>
        Not Authorized
      </Button>
      <Button kind="primary" onClick={onAuthorized}>
        Authorized
      </Button>
    </div>
  </Modal>
);

/**
 * "RESULTS 325 - Milestone - Undeclare Reason": the note, then Save. Empty: the legacy alert; over 1980
 * characters: the legacy confirm (OK truncates and submits, Cancel goes back to editing); whitespace only is
 * not submitted (legacy setUndeclareReasonPopup ignored it).
 */
export const UndeclareReasonModal: FC<{
  open: boolean;
  onSubmit: (reason: string) => void;
  onClose: () => void;
}> = ({ open, onSubmit, onClose }) => {
  const [reason, setReason] = useState('');
  const [notice, setNotice] = useState<'required' | 'tooLong' | null>(null);

  const save = () => {
    if (reason.length > UNDECLARE_MAX) {
      setNotice('tooLong');
    } else if (reason.length === 0) {
      setNotice('required');
    } else if (/\S/.test(reason)) {
      onSubmit(reason);
    } else {
      onClose();
    }
  };

  return (
    <Modal
      open={open}
      modalHeading="RESULTS 325 - Milestone - Undeclare Reason"
      passiveModal
      className="results-dialog"
      preventCloseOnClickOutside
      onRequestClose={onClose}
    >
      <TextArea
        id="ms-undeclare-reason"
        labelText="Undeclare reason"
        rows={15}
        value={reason}
        onChange={(e) => {
          setReason(e.target.value);
          setNotice(null);
        }}
      />
      {notice === 'required' && (
        <p role="alert" className="milestones__notice">
          {UNDECLARE_REQUIRED}
        </p>
      )}
      {notice === 'tooLong' && (
        <div role="alertdialog" aria-label="Undeclare note too long" className="milestones__notice">
          <p>{UNDECLARE_TOO_LONG}</p>
          <div className="milestones__notice-actions">
            <Button size="sm" kind="tertiary" onClick={() => setNotice(null)}>
              Cancel
            </Button>
            <Button size="sm" onClick={() => onSubmit(reason.substring(0, UNDECLARE_MAX))}>
              OK
            </Button>
          </div>
        </div>
      )}
      <div className="results-dialog__actions">
        <Button kind="tertiary" onClick={onClose}>
          Close
        </Button>
        <Button kind="primary" onClick={save}>
          Save
        </Button>
      </div>
    </Modal>
  );
};

let newSeq = 0;

/** A comment tab of the popup: a saved comment, or a new one (no id). */
export interface CommentDraft {
  /** React key: `c<id>` for a saved comment, `n<seq>` for a new one. */
  uid: string;
  commentId: number | null;
  revisionCount: number | null;
  /** '' for a new comment (tab caption "New Comment"). */
  commentDate: string;
  commentText: string;
  updateUserid: string;
}

/**
 * results325MilestonesCommentEditor.jsp "View Comments": one tab per comment (caption = its date, or
 * "New Comment"). Read-only from the grid's Cmt link (Close only). From the edit area: Save (keeps the text
 * for the milestone Save, then closes) and Add New; with no comment a blank new one is shown.
 */
export const CommentEditorModal: FC<{
  open: boolean;
  readOnly: boolean;
  comments: CommentDraft[];
  onSave: (comments: CommentDraft[]) => void;
  onClose: () => void;
}> = ({ open, readOnly, comments, onSave, onClose }) => {
  const blank = (): CommentDraft => ({
    uid: `n${++newSeq}`,
    commentId: null,
    revisionCount: null,
    commentDate: '',
    commentText: '',
    updateUserid: '',
  });
  const [drafts, setDrafts] = useState<CommentDraft[]>(() =>
    !readOnly && comments.length === 0 ? [blank()] : comments,
  );
  const [selected, setSelected] = useState(0);

  const setText = (i: number, text: string) =>
    setDrafts((d) => d.map((c, j) => (j === i ? { ...c, commentText: text } : c)));

  return (
    <Modal
      open={open}
      passiveModal
      className="results-dialog"
      preventCloseOnClickOutside={!readOnly}
      modalHeading="View Comments"
      onRequestClose={onClose}
    >
      {drafts.length > 0 && (
        <Tabs selectedIndex={selected} onChange={({ selectedIndex }) => setSelected(selectedIndex)}>
          <TabList aria-label="Comments">
            {drafts.map((c) => (
              <Tab key={c.uid}>{c.commentDate || 'New Comment'}</Tab>
            ))}
          </TabList>
          <TabPanels>
            {drafts.map((c, i) => (
              <TabPanel key={c.uid}>
                <TextArea
                  id={`ms-comment-${c.uid}`}
                  labelText="Comment"
                  rows={10}
                  readOnly={readOnly}
                  value={c.commentText}
                  onChange={(e) => setText(i, e.target.value)}
                />
                <p className="milestones__comment-user">Comment entered by: {c.updateUserid}</p>
              </TabPanel>
            ))}
          </TabPanels>
        </Tabs>
      )}
      {!readOnly && (
        <Button
          size="sm"
          kind="tertiary"
          onClick={() => {
            setDrafts((d) => [...d, blank()]);
            setSelected(drafts.length);
          }}
        >
          Add New
        </Button>
      )}
      {!readOnly && (
        <div className="results-dialog__actions">
          <Button kind="tertiary" onClick={onClose}>
            Close
          </Button>
          <Button kind="primary" onClick={() => onSave(drafts)}>
            Save
          </Button>
        </div>
      )}
    </Modal>
  );
};
