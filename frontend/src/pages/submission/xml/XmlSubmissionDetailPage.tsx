import { Button, InlineNotification, SkeletonText, Tile } from '@carbon/react';
import { useCallback, useEffect, useState, type FC } from 'react';
import { Link, useParams } from 'react-router-dom';

import ReadOnlyField from '@/components/ReadOnlyField';
import ScreenUnavailable from '@/components/ScreenUnavailable';
import RuleErrorNotification from '@/components/search/RuleErrorNotification';
import PageLayout from '@/pages/PageLayout';
import { triggerBrowserDownload } from '@/utils/download';

import './xmlSubmission.scss';

import { renderLegacyText } from './legacyText';
import { formatInstant, POLL_MS, StatusBadge } from './XmlSubmissionListPage';
import {
  downloadSubmissionFile,
  getSubmission,
  isPending,
  type OpeningOutcome,
  type SubmissionDetail,
} from './xmlSubmissionApi';

const KIND_LABEL: Record<string, string> = {
  GML: 'GML',
  VALIDATION: 'Validation',
  PROCESSING: 'Processing',
};

const OpeningResult: FC<{ o: OpeningOutcome; helpBaseUrl: string }> = ({ o, helpBaseUrl }) => (
  <Tile className="xml-submission__opening">
    <h3 className="results-section__subtitle">
      Opening {o.index}
      {o.openingId != null && (
        <>
          {' '}
          (<Link to={`/openings/${o.openingId}`}>Opening ID {o.openingId}</Link>)
        </>
      )}
    </h3>
    <p>{o.openingLabel}</p>
    <InlineNotification
      kind={o.accepted ? 'success' : 'error'}
      lowContrast
      hideCloseButton
      title={o.messageText}
    />
    {o.messages.length > 0 && (
      <ul className="xml-submission__messages" aria-label={`Messages for opening ${o.index}`}>
        {o.messages.map((m, i) => (
          <li key={i}>
            <strong>{KIND_LABEL[m.kind] ?? m.kind}:</strong> {renderLegacyText(m.text, helpBaseUrl)}
          </li>
        ))}
      </ul>
    )}
  </Tile>
);

/** One module-level Error, so the snackbar for a bad id is raised once, not on every render. */

/** One submission with its outcome, at `/submission/xml/:submissionId`. */
const XmlSubmissionDetailPage: FC = () => {
  const { submissionId } = useParams();
  const id = Number(submissionId);
  const [detail, setDetail] = useState<SubmissionDetail | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);
  const [downloadFailure, setDownloadFailure] = useState<Error | null>(null);

  const invalidId = !Number.isInteger(id) || id <= 0;

  const load = useCallback(() => {
    if (invalidId) return;
    getSubmission(id)
      .then((d) => {
        setDetail(d);
        setFailure(null);
      })
      .catch((e: unknown) => {
        const err = e instanceof Error ? e : new Error(String(e));
        // The same failure on a later poll keeps the snackbar as it is (not raised again).
        setFailure((prev) => (prev?.message === err.message ? prev : err));
      });
  }, [id, invalidId]);

  useEffect(() => {
    load();
  }, [load]);

  const pending = detail ? isPending(detail.summary.status) : false;
  useEffect(() => {
    if (!pending) return undefined;
    const t = window.setInterval(load, POLL_MS);
    return () => window.clearInterval(t);
  }, [pending, load]);

  const download = () => {
    if (!detail) return;
    setDownloadFailure(null);
    downloadSubmissionFile(id)
      .then((blob) => triggerBrowserDownload(blob, detail.summary.fileName))
      .catch((e: unknown) => setDownloadFailure(e instanceof Error ? e : new Error(String(e))));
  };

  const s = detail?.summary;
  const o = detail?.outcome;
  return (
    <PageLayout
      title={`XML Submission ${Number.isInteger(id) ? id : ''}`}
      actions={<Link to="..">Back to submissions</Link>}
    >
      {invalidId ? (
        <ScreenUnavailable title="Submission not found" message="Unknown submission." />
      ) : (
        <RuleErrorNotification failure={failure} />
      )}
      {!detail && !failure && !invalidId && <SkeletonText paragraph />}
      {s && (
        <section aria-label="Summary" className="results-section xml-submission">
          <div className="results-form-grid">
            <ReadOnlyField label="Status">
              <StatusBadge row={s} />
              {s.validationOnly && ' Validation only'}
            </ReadOnlyField>
            <ReadOnlyField label="File">
              {s.fileName}{' '}
              <Button kind="ghost" size="sm" onClick={download}>
                Download
              </Button>
            </ReadOnlyField>
            <ReadOnlyField label="Submitted">
              {formatInstant(s.submittedAt)} by {s.submittedBy}
            </ReadOnlyField>
            {s.clientNumber && <ReadOnlyField label="Client">{s.clientNumber}</ReadOnlyField>}
            <ReadOnlyField label="District">{s.districtCode}</ReadOnlyField>
            {s.completedAt && (
              <ReadOnlyField label="Completed">{formatInstant(s.completedAt)}</ReadOnlyField>
            )}
            {s.status === 'SUB' && s.nextAttemptAt && (
              <ReadOnlyField label="Next attempt">{formatInstant(s.nextAttemptAt)}</ReadOnlyField>
            )}
          </div>
        </section>
      )}
      <RuleErrorNotification failure={downloadFailure} />
      {s && pending && !o?.recoverable && (
        <InlineNotification
          kind="info"
          lowContrast
          hideCloseButton
          title="The submission is being processed."
        />
      )}
      {o && o.fileMessages.length > 0 && (
        <InlineNotification
          kind={o.recoverable ? 'warning' : 'error'}
          lowContrast
          hideCloseButton
          title="Submission"
        >
          <ul>
            {o.fileMessages.map((m, i) => (
              <li key={i}>{renderLegacyText(m, detail.helpBaseUrl)}</li>
            ))}
          </ul>
        </InlineNotification>
      )}
      {o?.openings.map((op) => (
        <OpeningResult key={op.index} o={op} helpBaseUrl={detail?.helpBaseUrl ?? ''} />
      ))}
    </PageLayout>
  );
};

export default XmlSubmissionDetailPage;
