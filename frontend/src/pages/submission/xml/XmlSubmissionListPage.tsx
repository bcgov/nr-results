import {
  Button,
  Checkbox,
  InlineNotification,
  Select,
  SelectItem,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableHeader,
  TableRow,
  Tag,
} from '@carbon/react';
import { useCallback, useEffect, useState, type FC } from 'react';
import { Link } from 'react-router-dom';

import DragDropFileInput from '@/components/DragDropFileInput';
import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import PageLayout from '@/pages/PageLayout';

import './xmlSubmission.scss';

import {
  isPending,
  listSubmissions,
  MAX_FILE_BYTES,
  uploadSubmission,
  type SubmissionList,
  type SubmissionStatus,
  type SubmissionSummary,
} from './xmlSubmissionApi';

/** How often the list refreshes while a submission is pending. */
export const POLL_MS = 5000;

const STATUS_OPTIONS: { value: SubmissionStatus | ''; label: string }[] = [
  { value: '', label: 'All statuses' },
  { value: 'SUB', label: 'Submitted' },
  { value: 'PRO', label: 'In progress' },
  { value: 'ACC', label: 'Accepted' },
  { value: 'PTL', label: 'Partial' },
  { value: 'REJ', label: 'Rejected' },
];

type TagType = 'blue' | 'cyan' | 'green' | 'teal' | 'red' | 'gray';

const TAG: Record<SubmissionStatus, TagType> = {
  SUB: 'blue',
  PRO: 'cyan',
  ACC: 'green',
  PTL: 'teal',
  REJ: 'red',
};

export const StatusBadge: FC<{ row: Pick<SubmissionSummary, 'status' | 'statusDescription'> }> = ({
  row,
}) => (
  <Tag type={TAG[row.status] ?? 'gray'} size="sm">
    {row.statusDescription}
  </Tag>
);

export const formatInstant = (iso: string | null): string =>
  iso ? new Date(iso).toLocaleString('en-CA', { hour12: false }) : '';

/** Upload form + my submissions (ESF replacement), at `/submission/xml`. */
const XmlSubmissionListPage: FC = () => {
  const [file, setFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<string | undefined>();
  const [validationOnly, setValidationOnly] = useState(false);
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<Error | null>(null);
  const [submitted, setSubmitted] = useState<SubmissionSummary | null>(null);
  const [status, setStatus] = useState<SubmissionStatus | ''>('');
  const [list, setList] = useState<SubmissionList | null>(null);
  const [listFailure, setListFailure] = useState<Error | null>(null);

  const load = useCallback(() => {
    listSubmissions({ status })
      .then((l) => {
        setList(l);
        setListFailure(null);
      })
      .catch((e: unknown) => {
        const err = e instanceof Error ? e : new Error(String(e));
        // The same failure on a later poll keeps the snackbar as it is (not raised again).
        setListFailure((prev) => (prev?.message === err.message ? prev : err));
      });
  }, [status]);

  useEffect(() => {
    load();
  }, [load]);

  const pending = list?.rows.some((r) => isPending(r.status)) ?? false;
  useEffect(() => {
    if (!pending) return undefined;
    const t = window.setInterval(load, POLL_MS);
    return () => window.clearInterval(t);
  }, [pending, load]);

  const pick = (f: File) => {
    setSubmitted(null);
    if (f.size > MAX_FILE_BYTES) {
      setFile(null);
      setFileError('The file is larger than 100 MB.');
      return;
    }
    setFileError(undefined);
    setFile(f);
  };

  const submit = () => {
    if (!file) {
      setFileError('Choose an XML file to submit.');
      return;
    }
    setBusy(true);
    setFailure(null);
    uploadSubmission(file, validationOnly)
      .then((s) => {
        setSubmitted(s);
        setFile(null);
        load();
      })
      .catch((e: unknown) => setFailure(e instanceof Error ? e : new Error(String(e))))
      .finally(() => setBusy(false));
  };

  return (
    <PageLayout
      title="XML Submission"
      subtitle="Submit a RESULTS XML/GML file (the ESF submission format, schema version 5). The file is checked against the schema now and processed in the background; its status and messages appear below."
    >
      <section aria-label="Upload" className="results-section xml-submission">
        <div className="results-section__header">
          <h2 className="results-section__title">Upload</h2>
        </div>
        <div className="results-form-grid">
          <div className="results-form-grid__wide">
            <DragDropFileInput
              label="Submission file"
              helperText="XML, up to 100 MB."
              accept={['.xml', '.gml']}
              file={file}
              disabled={busy}
              invalid={!!fileError || !!fieldError(failure, 'file')}
              invalidText={fileError ?? fieldError(failure, 'file')}
              onSelect={pick}
              onRemove={() => setFile(null)}
            />
          </div>
          <div className="results-form-grid__full">
            <Checkbox
              id="xml-validation-only"
              labelText="Validation only (check the file, save nothing)"
              checked={validationOnly}
              disabled={busy}
              onChange={(_, { checked }) => setValidationOnly(checked)}
            />
          </div>
        </div>
        <div className="results-form-actions">
          <Button onClick={submit} disabled={busy}>
            {busy ? 'Submitting...' : 'Submit'}
          </Button>
        </div>
        <RuleErrorNotification failure={failure} />
        {submitted && (
          <InlineNotification
            kind="success"
            lowContrast
            hideCloseButton
            title={`Submission ${submitted.submissionId} received`}
            subtitle={
              submitted.validationOnly
                ? 'Validation only: nothing will be saved.'
                : 'It is being processed.'
            }
          />
        )}
      </section>

      <section aria-label="Submissions" className="results-section xml-submission">
        <div className="results-section__header">
          <h2 className="results-section__title">
            {list?.allUsers ? 'All submissions' : 'My submissions'}
          </h2>
        </div>
        <div className="results-form-grid">
          <Select
            id="xml-status-filter"
            labelText="Status"
            value={status}
            onChange={(e) => setStatus(e.target.value as SubmissionStatus | '')}
          >
            {STATUS_OPTIONS.map((o) => (
              <SelectItem key={o.value} value={o.value} text={o.label} />
            ))}
          </Select>
        </div>
        <RuleErrorNotification failure={listFailure} />
        {list && list.rows.length === 0 && (
          <NoRecords
            compact
            title="No submissions found"
            body={
              status
                ? 'No submissions have this status.'
                : 'Upload an XML file above to make your first submission.'
            }
          />
        )}
        {list && list.rows.length > 0 && (
          <div className="xml-submission__table">
            <TableContainer>
              <Table size="sm" aria-label="Submissions">
                <TableHead>
                  <TableRow>
                    <TableHeader>Submission</TableHeader>
                    <TableHeader>Status</TableHeader>
                    <TableHeader>File</TableHeader>
                    <TableHeader>Openings</TableHeader>
                    <TableHeader>Submitted</TableHeader>
                    {list.allUsers && <TableHeader>Submitted by</TableHeader>}
                    <TableHeader>Completed</TableHeader>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {list.rows.map((r) => (
                    <TableRow key={r.submissionId}>
                      <TableCell>
                        <Link to={String(r.submissionId)}>{r.submissionId}</Link>
                        {r.validationOnly && ' (validation only)'}
                      </TableCell>
                      <TableCell>
                        <StatusBadge row={r} />
                      </TableCell>
                      <TableCell>{r.fileName}</TableCell>
                      <TableCell>{r.openingCount}</TableCell>
                      <TableCell>{formatInstant(r.submittedAt)}</TableCell>
                      {list.allUsers && <TableCell>{r.submittedBy}</TableCell>}
                      <TableCell>{formatInstant(r.completedAt)}</TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
            </TableContainer>
          </div>
        )}
      </section>
    </PageLayout>
  );
};

export default XmlSubmissionListPage;
