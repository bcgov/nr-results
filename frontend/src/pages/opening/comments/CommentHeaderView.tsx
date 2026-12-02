import type { FC, ReactNode } from 'react';

import ReadOnlyField from '@/components/ReadOnlyField';

import type { CommentHeader } from './commentsApi';

const Field: FC<{ label: string; children: ReactNode; testId?: string }> = ({
  label,
  children,
  testId,
}) => (
  <ReadOnlyField label={label} compact data-testid={testId}>
    {children}
  </ReadOnlyField>
);

/**
 * The read-only header of RESULTS130/131/132 (legacy mainTable): opening mode,
 * or project mode when the header carries a project id. `source` adds the
 * SU / Activity fields of 131/132.
 */
const CommentHeaderView: FC<{
  header: CommentHeader;
  source?: string;
  activityTreatmentUnitId?: number;
  extra?: ReactNode;
}> = ({ header, source, activityTreatmentUnitId, extra }) => {
  if (header.projectId) {
    return (
      <div className="results-form-grid">
        <Field label="Project Id">{header.projectId}</Field>
        <Field label="Status">{header.status}</Field>
        <Field label="Contractor">{header.clientNumber}</Field>
        <Field label="Name">{header.clientName}</Field>
        <Field label="Org Unit">{header.orgDescription}</Field>
        {extra}
      </div>
    );
  }
  return (
    <div className="results-form-grid">
      <Field label="Org Unit">{header.orgDescription}</Field>
      <Field label="Client Number">{header.clientNumber}</Field>
      <Field label="Locn">{header.clientLocn}</Field>
      <Field label="Name">{header.clientName}</Field>
      <Field label="Opening ID" testId="header-opening-id">
        {header.openingId}
      </Field>
      <Field label="Opening">{header.openingNo}</Field>
      <Field label="Licence No">{header.forestFileId}</Field>
      <Field label="Cutting Permit">{header.cuttingPermitId}</Field>
      <Field label="Cut Block">{header.cutBlockId}</Field>
      <Field label="Open Category">{header.openCategory}</Field>
      <Field label="Status" testId="header-status">
        {header.status}
      </Field>
      <Field label="Location">{header.openingLocnName}</Field>
      {source === 'SU' && <Field label="SU">{header.standardsUnitId}</Field>}
      {source === 'RSLT' && <Field label="Activity">{activityTreatmentUnitId ?? ''}</Field>}
      {extra}
    </div>
  );
};

export default CommentHeaderView;
