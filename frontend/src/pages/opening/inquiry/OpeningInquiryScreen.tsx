import {
  Button,
  Checkbox,
  InlineNotification,
  Select,
  SelectItem,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
} from '@carbon/react';
import { useCallback, useEffect, useMemo, useState, type FC } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useMessageToasts } from '@/context/notification/useErrorToast';
import { useOpening } from '@/context/opening/useOpening';
import { A342, overlayMapPath } from '@/pages/maps/mapPaths';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';
import { extCodeDescription, isCurrent, type CodeEntry } from '@/services/codeLists';
import {
  getOpeningInquiry,
  getSummaryReport,
  SUMMARY_REPORT_ID,
  retireOpening,
  saveOpeningInquiry,
  type InquiryEdit,
  type OpeningInquiry,
  type UiMessage,
} from '@/services/openingInquiry';
import type { Tombstone } from '@/services/openingTombstone';
import { hasReport } from '@/services/reports';
import { triggerBrowserDownload } from '@/utils/download';

import DeleteOpeningButton from './DeleteOpeningButton';
import {
  ADD,
  COMMENTS,
  exhibitAShown,
  isDeclaredDate,
  retireEnabled,
  saveEnabled,
  spExemptEnabled,
  statusEnabled,
  SUMMARY_REPORT,
} from './inquiryRules';
import './OpeningInquiryScreen.scss';

/** Dirty-form id (legacy multiformSaveCheck). */
const FORM_ID = 'opening-inquiry';

/** Legacy confirmRetire() text, verbatim. */
export const CONFIRM_RETIRE =
  'This will set the status of the opening to Retired.  Are you sure you want to retire the opening?';

/** The 302 Add New Opening route (registered in App.tsx). */
const ADD_OPENING_PATH = '/openings/new';

/** The editable fields as loaded (legacy saveBean). */
function editOf(d: OpeningInquiry, t: Tombstone): InquiryEdit {
  return {
    openingNumber1: d.openingNumber1,
    openingNumber2: d.openingNumber2,
    openingNumber3: d.openingNumber3,
    openingNumber4: d.openingNumber4,
    licenseeOpeningId: d.licenseeOpeningId,
    spExemptInd: d.spExemptInd,
    openingStatusCode: t.openingStatusCode,
    openCategoryCode: d.openCategoryCode,
    distAdminZone: d.distAdminZone,
    tsbNumber: d.tsbNumber,
    prevStandTypeCode: d.prevStandTypeCode,
    prevTreeSpp1Code: d.prevTreeSpp1Code,
    prevTreeSpp2Code: d.prevTreeSpp2Code,
    ageClassCode: d.ageClassCode,
    prevHeightClassCode: d.prevHeightClassCode,
    prevStockingClassCode: d.prevStockingClassCode,
    prevSiteIndex: d.prevSiteIndex,
    prevSiteIndexSourceCode: d.prevSiteIndexSourceCode,
    maxAllowPermntAccessPct: d.maxAllowPermntAccessPct,
    openingGrossArea: d.openingGrossArea,
    // The checkbox is unchecked on every load (legacy reset() set "N" when it was not posted).
    includeExhibitAInd: 'N',
  };
}

/** A code dropdown: blank first, then legacy "code-description" labels ("*" for expired codes). */
const CodeSelect: FC<{
  id: string;
  label: string;
  value: string;
  entries: CodeEntry[];
  onChange: (v: string) => void;
  disabled?: boolean;
  invalidText?: string;
  labelOf?: (e: CodeEntry) => string;
}> = ({
  id,
  label,
  value,
  entries,
  onChange,
  disabled,
  invalidText,
  labelOf = extCodeDescription,
}) => {
  const known = value === '' || entries.some((e) => e.code === value);
  return (
    <Select
      id={id}
      labelText={label}
      value={value}
      disabled={disabled}
      invalid={!!invalidText}
      invalidText={invalidText}
      onChange={(e) => onChange(e.target.value)}
    >
      <SelectItem value="" text="" />
      {!known && <SelectItem value={value} text={value} />}
      {entries.map((e) => (
        <SelectItem key={e.code} value={e.code} text={labelOf(e)} />
      ))}
    </Select>
  );
};

/**
 * RESULTS301 Opening Inquiry (tab "inquiry"): the opening header below the
 * tombstone, with Save, Delete, Add and Retire (legacy results301OpeningInquiry.jsp).
 */
const OpeningInquiryScreen: FC = () => {
  const navigate = useNavigate();
  const { me, can } = useMe();
  const { openingId, tombstone, keyCheck, reload, saveEnabled: saveEnabledFor } = useOpening();
  const { confirmDiscard } = useUnsavedChanges();

  const [data, setData] = useState<OpeningInquiry | null>(null);
  const [edit, setEdit] = useState<InquiryEdit | null>(null);
  const [loaded, setLoaded] = useState<InquiryEdit | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);
  const location = useLocation();
  // 302 Add New Opening lands here with its "Save successful." messages.
  const [messages, setMessages] = useState<UiMessage[]>(
    () => (location.state as { inquiryMessages?: UiMessage[] } | null)?.inquiryMessages ?? [],
  );
  const [busy, setBusy] = useState(false);
  const [retireOpen, setRetireOpen] = useState(false);
  // ERROR messages go to the error snackbar; the confirmations stay inline.
  const shownMessages = useMessageToasts(messages);

  const show = useCallback(
    (d: OpeningInquiry) => {
      if (!tombstone) return;
      const e = editOf(d, tombstone);
      setData(d);
      setEdit(e);
      setLoaded(e);
    },
    [tombstone],
  );

  useEffect(() => {
    if (openingId === null) return;
    let cancelled = false;
    getOpeningInquiry(openingId)
      .then((d) => {
        if (!cancelled) show(d);
      })
      .catch((e: unknown) => {
        if (!cancelled)
          setFailure(e instanceof Error ? e : new Error('The opening could not be loaded.'));
      });
    return () => {
      cancelled = true;
    };
    // Reload when the opening (or its revision after a write elsewhere) changes.
  }, [openingId, tombstone?.openingRevisionCount]);

  const dirty = !!edit && !!loaded && JSON.stringify(edit) !== JSON.stringify(loaded);
  useDirtyForm(FORM_ID, dirty);

  const orgUnitNo = tombstone?.keys.orgUnitNo ?? '';
  const categories = useCodeList('results.lookup.categoryCodes');
  const adminZones = useCodeList('results.lookup.adminZoneCodes', orgUnitNo);
  const tsbCodes = useCodeList('results.lookup.tsbNumberCodes');
  const standTypes = useCodeList('results.lookup.stockingStatusCodes');
  const species = useCodeList('results.lookup.treeSpeciesCodes');
  const ageClasses = useCodeList('results.lookup.ageClassCodes');
  const heightClasses = useCodeList('results.lookup.heightClassCodes');
  const stockingClasses = useCodeList('results.lookup.stockingClassCodes');
  const siteIndexSources = useCodeList('results.lookup.siteIndexSrcCodes');

  const set = (k: keyof InquiryEdit) => (v: string) => setEdit((e) => (e ? { ...e, [k]: v } : e));

  const canSave = saveEnabled(tombstone, saveEnabledFor);
  const canRetire = retireEnabled(tombstone, me, can);
  const canAdd = saveEnabledFor(ADD);
  const statusSelect = statusEnabled(tombstone, me);
  const spExempt = spExemptEnabled(me);
  const showExhibitA = !!data && exhibitAShown(data.openCategoryCode);

  // After a write: show its messages and reload the tombstone; the new revision re-fetches the screen.
  const afterWrite = useCallback(
    async (d: OpeningInquiry) => {
      setMessages(d.messages);
      await reload();
    },
    [reload],
  );

  const save = async () => {
    if (!edit || !data || openingId === null) return;
    setBusy(true);
    setFailure(null);
    setMessages([]);
    try {
      await afterWrite(await saveOpeningInquiry(openingId, edit, data.revisionCount, keyCheck()));
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error('The opening could not be saved.'));
    } finally {
      setBusy(false);
    }
  };

  const retire = async () => {
    if (!data || openingId === null) return;
    setFailure(null);
    setMessages([]);
    try {
      await afterWrite(await retireOpening(openingId, data.revisionCount, keyCheck()));
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error('The opening could not be retired.'));
    }
  };

  // The Opening Summary report runs in the API now (docs/reports.md). Until its port
  // (opening_summary_4) is in the report catalog, the button stays hidden.
  const [summaryAvailable, setSummaryAvailable] = useState(false);
  const [summaryBusy, setSummaryBusy] = useState(false);
  useEffect(() => {
    let live = true;
    void hasReport(SUMMARY_REPORT_ID).then((has) => {
      if (live) setSummaryAvailable(has);
    });
    return () => {
      live = false;
    };
  }, []);

  const summaryReport = async () => {
    if (openingId === null) return;
    setSummaryBusy(true);
    try {
      const file = await getSummaryReport(openingId);
      triggerBrowserDownload(file.blob, file.filename);
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error('The summary report is not available.'));
    } finally {
      setSummaryBusy(false);
    }
  };

  const tsbLabel = useMemo(
    () => (e: CodeEntry) => `${isCurrent(e) ? '' : '*'}${e.description}`,
    [],
  );

  if (!tombstone) return null;
  if (!data || !edit) {
    return failure ? (
      <RuleErrorNotification failure={failure} />
    ) : (
      <SkeletonText paragraph lineCount={6} />
    );
  }
  const ms = data.milestones;
  const err = (f: string) => fieldError(failure, f);

  return (
    <section className="results-section results-inquiry">
      <div className="results-section__header">
        <h2 className="results-section__title">Opening Inquiry</h2>
        <div className="results-section__actions">
          {can(SUMMARY_REPORT) && summaryAvailable && (
            <Button
              kind="ghost"
              size="sm"
              disabled={summaryBusy}
              onClick={() => void summaryReport()}
            >
              {summaryBusy ? 'Running report…' : 'Opening Summary Report'}
            </Button>
          )}
          {data.frpaAppInd === 'Y' && (
            <span title="RESULTS108 is not yet available in the new RESULTS application">
              FRPA 108 Application
            </span>
          )}
        </div>
      </div>

      {shownMessages.map((m) => (
        <InlineNotification
          key={m.text}
          kind={m.kind === 'ERROR' ? 'error' : 'success'}
          lowContrast
          title={m.text}
          onClose={() => setMessages((all) => all.filter((x) => x !== m))}
        />
      ))}
      <RuleErrorNotification failure={failure} />

      <div className="results-form-grid">
        <fieldset className="results-search__opening">
          <legend className="cds--label">Opening</legend>
          <div className="results-search__opening-parts">
            {(
              [
                ['openingNumber1', 4, 'Mapsheet grid and letter'],
                ['openingNumber2', 3, 'Mapsheet square'],
                ['openingNumber3', 3, 'Quadrant.subquadrant'],
                ['openingNumber4', 4, 'Opening number'],
              ] as const
            ).map(([k, max, label]) => (
              <TextInput
                key={k}
                id={`inquiry-${k}`}
                labelText={label}
                hideLabel
                maxLength={max}
                value={edit[k]}
                invalid={k === 'openingNumber1' && !!err('openingNumber')}
                invalidText={k === 'openingNumber1' ? err('openingNumber') : undefined}
                onChange={(e) => set(k)(e.target.value)}
              />
            ))}
          </div>
        </fieldset>
        <TextInput
          id="inquiry-licenseeOpeningId"
          labelText="Licensee Opening Id"
          maxLength={30}
          value={edit.licenseeOpeningId}
          onChange={(e) => set('licenseeOpeningId')(e.target.value)}
        />
        <Select
          id="inquiry-spExemptInd"
          labelText="SP Exempt"
          value={edit.spExemptInd}
          disabled={!spExempt}
          invalid={!!err('spExemptInd')}
          invalidText={err('spExemptInd')}
          onChange={(e) => set('spExemptInd')(e.target.value)}
        >
          <SelectItem value="" text="" />
          <SelectItem value="Y" text="Y" />
          <SelectItem value="N" text="N" />
        </Select>
        {statusSelect ? (
          <Select
            id="inquiry-openingStatusCode"
            labelText="Opening Status"
            value={edit.openingStatusCode}
            onChange={(e) => set('openingStatusCode')(e.target.value)}
          >
            <SelectItem value="FG" text="FG" />
            <SelectItem value="APP" text="APP" />
          </Select>
        ) : (
          <ReadOnlyField label="Opening Status">{tombstone.openingStatusCode}</ReadOnlyField>
        )}
        <CodeSelect
          id="inquiry-openCategoryCode"
          label="Opening Category"
          value={edit.openCategoryCode}
          entries={categories.entries}
          invalidText={err('openCategoryCode')}
          onChange={set('openCategoryCode')}
        />
        <CodeSelect
          id="inquiry-distAdminZone"
          label="Dist Admin Zone"
          value={edit.distAdminZone}
          entries={adminZones.entries}
          onChange={set('distAdminZone')}
        />
        <ReadOnlyField label="Tenure Type">
          {data.tenureTypeCode && `${data.tenureTypeCode} - ${data.tenureTypeDesc}`}
        </ReadOnlyField>
        <ReadOnlyField label="Block Status">
          {data.blockStatusSt && `${data.blockStatusSt} - ${data.blockStatusDesc}`}
        </ReadOnlyField>
        <ReadOnlyField label="Admin Forest Org">{data.adminDistrictDesc}</ReadOnlyField>
        {data.tsbDisplayOnly === 'N' ? (
          <CodeSelect
            id="inquiry-tsbNumber"
            label="TSB"
            value={edit.tsbNumber}
            entries={tsbCodes.entries}
            labelOf={tsbLabel}
            invalidText={err('tsbNumber')}
            onChange={set('tsbNumber')}
          />
        ) : (
          <ReadOnlyField label="TSB">{data.tsbDescriptionDisplay}</ReadOnlyField>
        )}
        <ReadOnlyField label="Management Unit Type">
          {data.mgmtUnitTypeCode && `${data.mgmtUnitTypeCode} - ${data.mgmtUnitTypeDesc}`}
        </ReadOnlyField>
        <ReadOnlyField label="Management Unit ID">
          {`${data.mgmtUnitId}   ${data.mgmtUnitIdDesc}`.trim()}
        </ReadOnlyField>
        <ReadOnlyField label="Tenure Admin Org">{data.tenureAdminOrgDesc}</ReadOnlyField>
        <ReadOnlyField label="Opening Location">{data.openingLocnName}</ReadOnlyField>
        <ReadOnlyField label="Timber Sales Office">{data.isBcTimberSales}</ReadOnlyField>
        <ReadOnlyField label="Original Approval">{data.originalApproval}</ReadOnlyField>
        <ReadOnlyField label="Current Amendment">{data.currentAmendment}</ReadOnlyField>
        <ReadOnlyField label="Actual Disturbance Start">{data.actHarvStartDt}</ReadOnlyField>
      </div>

      <div className="results-form-grid">
        <ReadOnlyField label="Post Harvest Declared Date">
          {isDeclaredDate(ms.phDeclaredDate) ? ms.phDeclaredDate : ''}
        </ReadOnlyField>
        <ReadOnlyField label="Regeneration Declared Date" className="results-form-grid__row-start">
          {ms.rgDeclaredDate}
        </ReadOnlyField>
        <ReadOnlyField label="Regeneration Offset">{ms.rgOffsetYrs}</ReadOnlyField>
        <ReadOnlyField label="Regeneration Due Date">{ms.rgDueDate}</ReadOnlyField>
        <ReadOnlyField label="Regeneration Overdue">
          <span className={data.regenOverdueInd === 'Yes' ? 'results-inquiry__overdue' : undefined}>
            {data.regenOverdueInd}
          </span>
        </ReadOnlyField>
        <ReadOnlyField label="Free Grow Declared Date" className="results-form-grid__row-start">
          {ms.fgDeclaredDate}
        </ReadOnlyField>
        <ReadOnlyField label="Free Grow Offset">{ms.fgOffsetYrs}</ReadOnlyField>
        <ReadOnlyField label="Free Grow Due Date">{ms.fgDueDate}</ReadOnlyField>
        <ReadOnlyField label="Free Growing Overdue">
          <span
            className={data.freeGrowOverdueInd === 'Yes' ? 'results-inquiry__overdue' : undefined}
          >
            {data.freeGrowOverdueInd}
          </span>
        </ReadOnlyField>
        <ReadOnlyField
          label="Declared to the Extent Practicable"
          className="results-form-grid__row-start"
        >
          {ms.extentFeasibleDeclaredInd}
        </ReadOnlyField>
      </div>

      <div className="results-section">
        <h3 className="results-section__subtitle">Pre-Harvest Stand Label</h3>
        <div className="results-form-grid">
          <CodeSelect
            id="inquiry-prevStandTypeCode"
            label="Previous Stand Type"
            value={edit.prevStandTypeCode}
            entries={standTypes.entries}
            invalidText={err('prevStandTypeCode')}
            onChange={set('prevStandTypeCode')}
          />
          <CodeSelect
            id="inquiry-prevTreeSpp1Code"
            label="Previous Timber Type - Species 1"
            value={edit.prevTreeSpp1Code}
            entries={species.entries}
            invalidText={err('prevTreeSpp1Code')}
            onChange={set('prevTreeSpp1Code')}
          />
          <CodeSelect
            id="inquiry-prevTreeSpp2Code"
            label="Species 2"
            value={edit.prevTreeSpp2Code}
            entries={species.entries}
            invalidText={err('prevTreeSpp2Code')}
            onChange={set('prevTreeSpp2Code')}
          />
          <CodeSelect
            id="inquiry-ageClassCode"
            label="Age Class"
            value={edit.ageClassCode}
            entries={ageClasses.entries}
            invalidText={err('ageClassCode')}
            onChange={set('ageClassCode')}
          />
          <CodeSelect
            id="inquiry-prevHeightClassCode"
            label="Height Class"
            value={edit.prevHeightClassCode}
            entries={heightClasses.entries}
            invalidText={err('prevHeightClassCode')}
            onChange={set('prevHeightClassCode')}
          />
          <CodeSelect
            id="inquiry-prevStockingClassCode"
            label="Stocking Class"
            value={edit.prevStockingClassCode}
            entries={stockingClasses.entries}
            invalidText={err('prevStockingClassCode')}
            onChange={set('prevStockingClassCode')}
          />
          <TextInput
            id="inquiry-prevSiteIndex"
            labelText="Site Index"
            maxLength={5}
            value={edit.prevSiteIndex}
            invalid={!!err('prevSiteIndex')}
            invalidText={err('prevSiteIndex')}
            onChange={(e) => set('prevSiteIndex')(e.target.value)}
          />
          <CodeSelect
            id="inquiry-prevSiteIndexSourceCode"
            label="Site Index Source"
            value={edit.prevSiteIndexSourceCode}
            entries={siteIndexSources.entries}
            invalidText={err('prevSiteIndexSourceCode')}
            onChange={set('prevSiteIndexSourceCode')}
          />
        </div>
      </div>

      <div className="results-form-grid">
        <TextInput
          id="inquiry-maxAllowPermntAccessPct"
          labelText="Maximum Allowable Permanent Access (%)"
          maxLength={4}
          value={edit.maxAllowPermntAccessPct}
          invalid={!!err('maxAllowPermntAccessPct')}
          invalidText={err('maxAllowPermntAccessPct')}
          onChange={(e) => set('maxAllowPermntAccessPct')(e.target.value)}
        />
        <TextInput
          id="inquiry-openingGrossArea"
          labelText="Opening Gross Area (ha)"
          maxLength={12}
          value={edit.openingGrossArea}
          invalid={!!err('openingGrossArea')}
          invalidText={err('openingGrossArea')}
          onChange={(e) => set('openingGrossArea')(e.target.value)}
        />
        <ReadOnlyField label="Last Updated">
          {`${data.updateUserid} ${data.updateTimestamp}`.trim()}
        </ReadOnlyField>
        <ReadOnlyField label="Opening Comments">
          {can(COMMENTS) ? (
            <Link to="comments" onClick={(e) => dirty && e.preventDefault()}>
              {data.commentInd}
            </Link>
          ) : (
            data.commentInd
          )}
        </ReadOnlyField>
        <ReadOnlyField label="Spatial data exists">{data.spatialInd}</ReadOnlyField>
      </div>

      {showExhibitA && (
        <Checkbox
          id="inquiry-includeExhibitAInd"
          labelText="Include Exhibit A Spatial"
          checked={edit.includeExhibitAInd === 'Y'}
          onChange={(_, { checked }) => set('includeExhibitAInd')(checked ? 'Y' : 'N')}
        />
      )}

      {data.maps.length === 0 ? (
        <NoRecords compact body="No site plan or forest cover maps exist for this opening." />
      ) : (
        <Table size="sm" className="results-inquiry__maps">
          <TableHead>
            <TableRow>
              <TableHeader>Site Plan/Forest Cover Map Date</TableHeader>
              <TableHeader>Map</TableHeader>
            </TableRow>
          </TableHead>
          <TableBody>
            {data.maps.map((m) => (
              <TableRow key={m.openingMapImageId ?? `current-${m.openingMapDate}`}>
                <TableCell>{m.openingMapDate}</TableCell>
                {/* "Y" opens the RESULTS342 live overlay (current site plan over current forest cover). */}
                <TableCell>
                  {m.ovlInd === 'Y' && openingId !== null && can(A342) ? (
                    <Link to={overlayMapPath(openingId)}>{m.ovlInd}</Link>
                  ) : (
                    m.ovlInd
                  )}
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}

      <div className="results-form-actions">
        <Button
          kind="primary"
          disabled={!canSave || busy}
          onClick={() => confirmDiscard(() => void save(), FORM_ID)}
        >
          Save
        </Button>
        <DeleteOpeningButton />
        <Button
          kind="secondary"
          disabled={!canAdd}
          onClick={() => confirmDiscard(() => navigate(ADD_OPENING_PATH))}
        >
          Add
        </Button>
        <Button
          kind="danger--tertiary"
          disabled={!canRetire}
          onClick={() => confirmDiscard(() => setRetireOpen(true), FORM_ID)}
        >
          Retire
        </Button>
      </div>

      <ConfirmationModal
        open={retireOpen}
        onClose={() => setRetireOpen(false)}
        heading="Retire opening"
        confirmLabel="OK"
        danger
        onConfirm={() => retire()}
      >
        {CONFIRM_RETIRE}
      </ConfirmationModal>
    </section>
  );
};

export default OpeningInquiryScreen;
