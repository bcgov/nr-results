import {
  Button,
  InlineNotification,
  SkeletonText,
  Tab,
  TabList,
  Tabs,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextArea,
  TextInput,
} from '@carbon/react';
import { useCallback, useEffect, useState, type FC, type ReactNode } from 'react';
import { useNavigate, useParams } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import ScreenUnavailable from '@/components/ScreenUnavailable';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { env } from '@/env';
import PageLayout from '@/pages/PageLayout';
import { triggerBrowserDownload } from '@/utils/download';

import {
  approveProposal,
  downloadAttachment,
  getProposal,
  notApproveProposal,
  preApproveProposal,
  type RegimeSpecies,
  type RegimeView,
  type Std205Screen,
} from './standardsApi';
import './standardsProposal.scss';

/** Legacy texts, verbatim. */
export const TITLE = 'Standards Proposal';
/** confirmPreApprove.jsp (kept verbatim, "an Amendment" included). */
export const PRE_APPROVE_TEXT = 'About to Pre-Approve an Amendment. Do you wish to proceed?';

/** Layer tabs in legacy order (results205tabs.jsp). */
export const LAYER_TABS: { code: string; label: string }[] = [
  { code: 'I', label: 'Single' },
  { code: '4', label: 'Layer 4 - Regen' },
  { code: '3', label: 'Layer 3 - Sapling' },
  { code: '2', label: 'Layer 2 - Pole' },
  { code: '1', label: 'Layer 1 - Mature' },
];

/** Single layer: only the Single tab is a link; multi layer: only Layers 4-1. */
export const tabEnabled = (r: RegimeView, code: string): boolean => {
  const l = r.layers;
  const multi =
    l.layer1Id !== null || l.layer2Id !== null || l.layer3Id !== null || l.layer4Id !== null;
  return code === 'I' ? !multi : multi;
};

interface Edits {
  effectiveDate: string;
  expiryDate: string;
  rejectNote: string;
}

const editsOf = (s: Std205Screen): Edits => ({
  effectiveDate: s.regime.header.effectiveDate,
  expiryDate: s.regime.header.expiryDate,
  rejectNote: s.regime.header.rejectNote,
});

/** One module-level Error, so the snackbar for a bad id is raised once. */

const toError = (e: unknown) => (e instanceof Error ? e : new Error(String(e)));

const Field: FC<{ label: string; children: ReactNode; className?: string }> = ({
  label,
  children,
  className,
}) => (
  <ReadOnlyField label={label} compact className={className}>
    {children}
  </ReadOnlyField>
);

const SpeciesTable: FC<{ title: string; rows: RegimeSpecies[] }> = ({ title, rows }) =>
  rows.length === 0 ? (
    <NoRecords compact body={`No ${title.toLowerCase()} are listed for this layer.`} />
  ) : (
    <Table size="sm" aria-label={title}>
      <TableHead>
        <TableRow>
          <TableHeader>{title}</TableHeader>
          <TableHeader>Min Height</TableHeader>
        </TableRow>
      </TableHead>
      <TableBody>
        {rows.map((s) => (
          <TableRow key={s.silvTreeSpeciesCode}>
            <TableCell>{s.speciesDescription}</TableCell>
            <TableCell>{s.minHeight}</TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  );

/**
 * RESULTS205 Standards Proposal, opened from the inbox Details of a submitted Standards row
 * (docs/legacy/screens.md "RESULTS205 Standards Proposal"). Read-only regime with layer tabs; Approve, Pre-Approve
 * and Not Approve with the editable Effective / Expiry dates and Reject Note. The button state comes from the
 * server (legacy StandardsButtonManager), which also enforces it.
 *
 * Pre-Approve replaces the legacy `window.showModalDialog("confirmPreApprove.jsp")`, which no current browser
 * supports (the button did nothing), with a modal carrying the same text and Comment box.
 */
const StandardsProposalScreen: FC = () => {
  const { regimeId: param } = useParams();
  const regimeId = Number(param);
  const navigate = useNavigate();

  const [screen, setScreen] = useState<Std205Screen | null>(null);
  const [edits, setEdits] = useState<Edits>({ effectiveDate: '', expiryDate: '', rejectNote: '' });
  const [failure, setFailure] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);
  const [preApproveOpen, setPreApproveOpen] = useState(false);
  const [comment, setComment] = useState('');

  const load = useCallback(
    (layer?: string, resetEdits = false) => {
      setBusy(true);
      getProposal(regimeId, layer)
        .then((s) => {
          setScreen(s);
          // Tab changes keep what was typed (legacy re-read the bean and lost it).
          if (resetEdits) setEdits(editsOf(s));
          setFailure(null);
        })
        .catch((e: unknown) => setFailure(toError(e)))
        .finally(() => setBusy(false));
    },
    [regimeId],
  );

  useEffect(() => {
    if (Number.isFinite(regimeId)) load(undefined, true);
  }, [regimeId, load]);

  const back = (message?: string) =>
    navigate('/inbox', message ? { state: { message } } : undefined);

  const decide = async (kind: 'approve' | 'reject') => {
    if (!screen) return;
    setBusy(true);
    setFailure(null);
    try {
      const d = { ...edits, revisionCount: screen.regime.header.revisionCount };
      const r =
        kind === 'approve'
          ? await approveProposal(regimeId, d)
          : await notApproveProposal(regimeId, d);
      back(r.messages.join(' '));
    } catch (e) {
      setFailure(toError(e));
      setBusy(false);
    }
  };

  const preApprove = async () => {
    const r = await preApproveProposal(regimeId, comment);
    setScreen(r.screen);
    setComment('');
  };

  if (!Number.isFinite(regimeId)) {
    return <ScreenUnavailable title="Standards not found" message="No standards id." />;
  }

  if (!screen) {
    return (
      <PageLayout title={TITLE}>
        <RuleErrorNotification failure={failure} />
        {!failure && <SkeletonText paragraph lineCount={6} />}
        <div className="results-form-actions">
          <Button kind="secondary" onClick={() => back()}>
            Back
          </Button>
        </div>
      </PageLayout>
    );
  }

  const { regime, buttons, preApproval } = screen;
  const h = regime.header;
  const layer = regime.layer;
  const fspBase = env.VITE_FSPTS_URL;
  const selectedIndex = Math.max(
    0,
    LAYER_TABS.findIndex((t) => t.code === regime.layerSelected),
  );

  return (
    <PageLayout title={TITLE}>
      <RuleErrorNotification failure={failure} />

      <section className="results-section" aria-labelledby="std205-regime-title">
        <div className="results-section__header">
          <h2 className="results-section__title" id="std205-regime-title">
            Standards Regime
          </h2>
        </div>
        <div className="results-form-grid">
          <Field label="Standards ID">{h.standardsRegimeId}</Field>
          <Field label="FSP ID">
            {regime.fspLinks.map((l, i) => (
              <span key={`${i}-${l.fspId}`}>
                {i > 0 && ','}
                {fspBase ? (
                  <a
                    href={`${fspBase}?fsp_id=${encodeURIComponent(l.fspId)}&fsp_amendment_number=${encodeURIComponent(l.amendmentNumber)}`}
                    target="_blank"
                    rel="noreferrer"
                  >
                    {l.fspId}
                  </a>
                ) : (
                  l.fspId
                )}
              </span>
            ))}
          </Field>
          <Field label="Name">{h.standardsRegimeName}</Field>
          <Field label="Ministry Default Standard">
            {h.mofDefaultStandardInd === 'Y' ? 'Yes' : 'No'}
          </Field>
          <Field label="Objective">{h.standardsObjective}</Field>
          <Field label="Regulation">
            {h.regulationCode && `${h.regulationCode} - ${h.regulationDescription}`}
          </Field>
          <Field label="Geographic">{h.geographicDescription}</Field>
          <Field label="Status">
            {h.standardsRegimeStatusCode} - {h.statusDescription}
          </Field>
          <Field label="Submitted By User">{h.submittedByUserId}</Field>
        </div>

        <Table size="sm" aria-label="Obligations">
          <TableHead>
            <TableRow>
              <TableHeader />
              <TableHeader>Regen Delay</TableHeader>
              <TableHeader>Free Growing Early</TableHeader>
              <TableHeader>Free Growing Late</TableHeader>
            </TableRow>
          </TableHead>
          <TableBody>
            <TableRow>
              <TableCell>Regen Obligations</TableCell>
              <TableCell>{h.regenDelayOffsetYrs}</TableCell>
              <TableCell>{h.freeGrowingEarlyOffsetYrs}</TableCell>
              <TableCell>{h.freeGrowingLateOffsetYrs}</TableCell>
            </TableRow>
            <TableRow>
              <TableCell>No Regen Obligations</TableCell>
              <TableCell />
              <TableCell>{h.noRegenEarlyOffsetYrs}</TableCell>
              <TableCell>{h.noRegenLateOffsetYrs}</TableCell>
            </TableRow>
          </TableBody>
        </Table>
        <div className="results-form-grid">
          <Field label="Additional Standards" className="results-form-grid__full">
            {h.additionalStandards}
          </Field>
          <Field label="Org Unit(s)" className="results-form-grid__wide">
            {regime.orgUnits.map((o) => o.orgUnitName).join(', ')}
          </Field>
          <Field label="Client(s)" className="results-form-grid__wide">
            {regime.clients.map((c) => c.clientName).join(', ')}
          </Field>
        </div>
      </section>

      <section className="results-section" aria-labelledby="std205-attachments-title">
        <div className="results-section__header">
          <h2 className="results-section__title" id="std205-attachments-title">
            Attachments
          </h2>
        </div>
        {regime.attachments.length === 0 ? (
          <NoRecords compact body="No attachments have been added to this standards regime." />
        ) : (
          <Table size="sm" aria-label="Attachments">
            <TableHead>
              <TableRow>
                <TableHeader>Description</TableHeader>
                <TableHeader>File Name</TableHeader>
                <TableHeader>File Size</TableHeader>
                <TableHeader />
              </TableRow>
            </TableHead>
            <TableBody>
              {regime.attachments.map((a) => (
                <TableRow key={a.standardsRegimeAttachId}>
                  <TableCell>{a.attachmentDescription}</TableCell>
                  <TableCell>{a.attachmentName}</TableCell>
                  <TableCell>{a.fileSize} KB</TableCell>
                  <TableCell>
                    <Button
                      kind="ghost"
                      size="sm"
                      onClick={() => {
                        downloadAttachment(regimeId, a.standardsRegimeAttachId)
                          .then((b) => triggerBrowserDownload(b, a.attachmentName))
                          .catch((e: unknown) => setFailure(toError(e)));
                      }}
                    >
                      View
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </section>

      <section className="results-section" aria-labelledby="std205-bgc-title">
        <div className="results-section__header">
          <h2 className="results-section__title" id="std205-bgc-title">
            BGC
          </h2>
        </div>
        {regime.bgcZones.length === 0 ? (
          <NoRecords compact body="No BGC site series are listed for this standards regime." />
        ) : (
          <Table size="sm" aria-label="BGC">
            <TableHead>
              <TableRow>
                {[
                  'BGC Zone',
                  'BGC Subzone',
                  'Variant',
                  'Phase',
                  'Site Series',
                  'Site Phase',
                  'Seral',
                ].map((c) => (
                  <TableHeader key={c}>{c}</TableHeader>
                ))}
              </TableRow>
            </TableHead>
            <TableBody>
              {regime.bgcZones.map((b) => (
                <TableRow key={b.standardRegimeSiteSeriesId}>
                  <TableCell>{b.bgcZoneCode}</TableCell>
                  <TableCell>{b.bgcSubzoneCode}</TableCell>
                  <TableCell>{b.bgcVariant}</TableCell>
                  <TableCell>{b.bgcPhase}</TableCell>
                  <TableCell>{b.becSiteSeriesCd}</TableCell>
                  <TableCell>{b.becSiteSeriesPhaseCd}</TableCell>
                  <TableCell>{b.becSeral}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </section>

      <section className="results-section" aria-labelledby="std205-layers-title">
        <div className="results-section__header">
          <h2 className="results-section__title" id="std205-layers-title">
            Layers
          </h2>
        </div>
        <Tabs
          selectedIndex={selectedIndex}
          onChange={({ selectedIndex: i }) => {
            const t = LAYER_TABS[i];
            if (t && t.code !== regime.layerSelected) load(t.code);
          }}
        >
          <TabList aria-label="Layers">
            {LAYER_TABS.map((t) => (
              <Tab key={t.code} disabled={busy || !tabEnabled(regime, t.code)}>
                {t.label}
              </Tab>
            ))}
          </TabList>
        </Tabs>
        <Table size="sm" aria-label="Layer">
          <TableHead>
            <TableRow>
              <TableHeader />
              <TableHeader>Well Spaced Trees / ha</TableHeader>
              <TableHeader>Residual Basal Area (m2ha)</TableHeader>
              <TableHeader>Post Spacing Density (st/ha)</TableHeader>
            </TableRow>
          </TableHead>
          <TableBody>
            <TableRow>
              <TableCell>Target</TableCell>
              <TableCell>{layer.targetStocking}</TableCell>
              <TableCell />
              <TableCell />
            </TableRow>
            <TableRow>
              <TableCell>Min Horiz (m)</TableCell>
              <TableCell>{layer.minHorizontalDistance}</TableCell>
              <TableCell />
              <TableCell />
            </TableRow>
            <TableRow>
              <TableCell>Min Pref</TableCell>
              <TableCell>{layer.minPrefStockingStandard}</TableCell>
              <TableCell />
              <TableCell />
            </TableRow>
            <TableRow>
              <TableCell>Min</TableCell>
              <TableCell>{layer.minStockingStandard}</TableCell>
              <TableCell>{layer.residualBasalArea}</TableCell>
              <TableCell>{layer.minPostSpacing}</TableCell>
            </TableRow>
            <TableRow>
              <TableCell>Max</TableCell>
              <TableCell />
              <TableCell />
              <TableCell>{layer.maxPostSpacing}</TableCell>
            </TableRow>
          </TableBody>
        </Table>
        <div className="results-form-grid">
          <Field label="Max Coniferous (st/ha)">{layer.maxConifer}</Field>
          <Field label="Height Relative to Comp(cm/%)">
            {layer.hghtRelativeToComp} {layer.treeSizeUnitCode}
          </Field>
        </div>
        <div className="results-form-grid">
          <div className="results-form-grid__wide">
            <SpeciesTable title="Preferred Species" rows={regime.preferred} />
          </div>
          <div className="results-form-grid__wide">
            <SpeciesTable title="Acceptable Species" rows={regime.acceptable} />
          </div>
        </div>
      </section>

      <section className="results-section">
        {preApproval && (
          <InlineNotification
            kind="info"
            lowContrast
            hideCloseButton
            title={`Pre-approved by ${preApproval.previewerUserid} on ${preApproval.datePreviewed}`}
            subtitle={preApproval.previewerComment}
          />
        )}

        <div className="results-form-grid">
          <TextInput
            id="std205-effective"
            labelText="Effective (YYYY-MM-DD)"
            value={buttons.datesEditable ? edits.effectiveDate : h.effectiveDate}
            readOnly={!buttons.datesEditable}
            invalid={!!fieldError(failure, 'effectiveDate')}
            invalidText={fieldError(failure, 'effectiveDate')}
            onChange={(e) => setEdits({ ...edits, effectiveDate: e.target.value })}
          />
          <TextInput
            id="std205-expiry"
            labelText="Expiry (YYYY-MM-DD)"
            value={buttons.datesEditable ? edits.expiryDate : h.expiryDate}
            readOnly={!buttons.datesEditable}
            invalid={!!fieldError(failure, 'expiryDate')}
            invalidText={fieldError(failure, 'expiryDate')}
            onChange={(e) => setEdits({ ...edits, expiryDate: e.target.value })}
          />
          <TextArea
            id="std205-reject-note"
            className="results-form-grid__full"
            labelText="Reject Note"
            rows={12}
            maxCount={2000}
            enableCounter
            value={edits.rejectNote}
            readOnly={!buttons.rejectNoteEditable}
            invalid={!!fieldError(failure, 'rejectNote')}
            invalidText={fieldError(failure, 'rejectNote')}
            onChange={(e) => setEdits({ ...edits, rejectNote: e.target.value })}
          />
        </div>

        <div className="results-form-actions">
          <Button kind="secondary" onClick={() => back()}>
            Back
          </Button>
          {buttons.approveVisible && (
            <Button
              disabled={busy || !buttons.approveEnabled}
              onClick={() => void decide('approve')}
            >
              Approve
            </Button>
          )}
          {buttons.preApproveVisible && (
            <Button kind="tertiary" disabled={busy} onClick={() => setPreApproveOpen(true)}>
              Pre-Approve
            </Button>
          )}
          <Button
            kind="danger"
            disabled={busy || !buttons.notApproveEnabled}
            onClick={() => void decide('reject')}
          >
            Not Approve
          </Button>
        </div>
      </section>

      <ConfirmationModal
        open={preApproveOpen}
        onClose={() => setPreApproveOpen(false)}
        heading="Pre-Approve"
        confirmLabel="Yes"
        cancelLabel="No"
        errorTitle="Pre-Approve failed"
        onConfirm={preApprove}
      >
        <p>{PRE_APPROVE_TEXT}</p>
        <TextArea
          id="std205-preview-comment"
          labelText="Comment"
          rows={8}
          maxCount={2000}
          enableCounter
          value={comment}
          onChange={(e) => setComment(e.target.value)}
        />
      </ConfirmationModal>
    </PageLayout>
  );
};

export default StandardsProposalScreen;
