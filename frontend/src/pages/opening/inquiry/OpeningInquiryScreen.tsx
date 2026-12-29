import {
  Checkbox,
  Dropdown,
  SkeletonText,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
  TextInput,
  Tile,
} from '@carbon/react';
import {
  useCallback,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type FC,
  type ReactNode,
} from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';

import ClearableDropdown from '@/components/ClearableDropdown';
import { NoRecords } from '@/components/EmptyState/NoResults';
import MapsheetKeyField from '@/components/MapsheetKeyField/MapsheetKeyField';
import ReadOnlyField from '@/components/ReadOnlyField';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { openingStatus } from '@/components/StatusTag/openingStatus';
import StatusTag from '@/components/StatusTag/StatusTag';
import { useMe } from '@/context/me/useMe';
import { useNotification } from '@/context/notification/useNotification';
import { useOpening } from '@/context/opening/useOpening';
import { useDirtyForm, useUnsavedChanges } from '@/context/unsaved/useUnsavedChanges';
import { useCodeList } from '@/hooks/useCodeList';
import { A342, overlayMapPath } from '@/pages/maps/mapPaths';
import {
  apiFailureMessages,
  EmptyValue,
  formatYesNo,
  orEmpty,
  RequiredLabel,
  yesNoText,
} from '@/pages/opening/openingFormat';
import { extCodeDescription, isCurrent, type CodeEntry } from '@/services/codeLists';
import {
  getOpeningInquiry,
  saveOpeningInquiry,
  type InquiryEdit,
  type OpeningInquiry,
  type UiMessage,
} from '@/services/openingInquiry';
import type { Tombstone } from '@/services/openingTombstone';

import {
  COMMENTS,
  exhibitAShown,
  isDeclaredDate,
  saveEnabled,
  spExemptEnabled,
  statusEnabled,
} from './inquiryRules';
import './OpeningInquiryScreen.scss';

/** Dirty-form id (legacy multiformSaveCheck). */
const FORM_ID = 'opening-inquiry';

const PLACEHOLDER = 'Choose an option';

interface DropdownOption {
  value: string;
  label: string;
}

const SP_EXEMPT_OPTIONS: DropdownOption[] = [
  { value: 'Y', label: 'Yes' },
  { value: 'N', label: 'No' },
];

const STATUS_OPTIONS: DropdownOption[] = [
  { value: 'APP', label: 'APP - Approved' },
  { value: 'FG', label: 'FG - Free growing' },
];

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

/** Single-select clearable FDS Dropdown for code-table values ("Choose an option", size="sm"). */
const CodeDropdown: FC<{
  id: string;
  label: string;
  value: string;
  options: DropdownOption[];
  onChange: (v: string) => void;
  disabled?: boolean;
  required?: boolean;
  invalidText?: string;
}> = ({ id, label, value, options, onChange, disabled, required, invalidText }) => {
  const wrapRef = useRef<HTMLDivElement>(null);
  const items = useMemo(() => {
    if (!value || options.some((o) => o.value === value)) return options;
    return [{ value, label: value }, ...options];
  }, [options, value]);
  const selectedItem = items.find((o) => o.value === value) ?? null;

  // Carbon Dropdown does not forward aria-required onto its inner combobox button.
  useEffect(() => {
    const btn = wrapRef.current?.querySelector<HTMLButtonElement>('button[role="combobox"]');
    if (!btn) return;
    if (required) btn.setAttribute('aria-required', 'true');
    else btn.removeAttribute('aria-required');
  }, [required]);

  return (
    <div ref={wrapRef} className="results-inquiry__dropdown-wrap">
      <ClearableDropdown<DropdownOption | null>
        id={id}
        size="sm"
        titleText={required ? <RequiredLabel text={label} /> : label}
        label={PLACEHOLDER}
        items={items}
        selectedItem={selectedItem}
        itemToString={(item) => item?.label ?? ''}
        disabled={disabled}
        invalid={!!invalidText}
        invalidText={invalidText}
        onChange={({ selectedItem: next }) => onChange(next?.value ?? '')}
      />
    </div>
  );
};

/** White card section inside the grey `$layer` tab body (Figma Inquiry-01 / UI patterns §3.4). */
const InquiryCard: FC<{ title: string; children: ReactNode }> = ({ title, children }) => {
  const headingId = useId();
  return (
    <Tile className="results-inquiry__card" aria-labelledby={headingId} role="region">
      <h3 id={headingId} className="results-section__subtitle">
        {title}
      </h3>
      {children}
    </Tile>
  );
};

/**
 * RESULTS301 Opening Inquiry (tab "inquiry"): 5 white cards on the grey `$layer` tab surface
 * (`Opening`, `Administration`, `Key dates`, `Pre-harvest stand label`, `Maps`).
 *
 * Primary `Save changes` sits in the shared page header; `Retire`, `Delete`, `Create an opening`,
 * `Download report`, `Site plan map`, `Map view`, and `History` live in the header Actions menu.
 */
const OpeningInquiryScreen: FC = () => {
  const navigate = useNavigate();
  const location = useLocation();
  const { me, can } = useMe();
  const { display } = useNotification();
  const {
    openingId,
    tombstone,
    keyCheck,
    reload,
    saveEnabled: saveEnabledFor,
    setHeaderSave,
    setHeaderNotice,
    clearHeaderNotice,
  } = useOpening();
  const { confirmDiscard } = useUnsavedChanges();

  const [data, setData] = useState<OpeningInquiry | null>(null);
  const [edit, setEdit] = useState<InquiryEdit | null>(null);
  const [loaded, setLoaded] = useState<InquiryEdit | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);

  const arrivalHandledRef = useRef(false);
  const focusSeqRef = useRef(0);
  const nextFocusKey = () => {
    focusSeqRef.current += 1;
    return focusSeqRef.current;
  };

  // Convert RESULTS302 Add New Opening arrival messages into modern toast / header notice
  // instead of legacy inline "Save successful." (Issue #35 / M7).
  useEffect(() => {
    if (arrivalHandledRef.current || openingId === null) return;
    const state = location.state as { inquiryMessages?: UiMessage[]; tombstone?: Tombstone } | null;
    const incoming = state?.inquiryMessages;
    if (!incoming || incoming.length === 0) return;
    arrivalHandledRef.current = true;

    const hasSaveSuccess = incoming.some(
      (m) => m.kind !== 'ERROR' && m.text.trim() === 'Save successful.',
    );
    const errors = incoming.filter((m) => m.kind === 'ERROR').map((m) => m.text);
    const warnings = incoming
      .filter((m) => m.kind !== 'ERROR' && m.text.trim() !== 'Save successful.')
      .map((m) => m.text);

    if (hasSaveSuccess) {
      display({
        kind: 'success',
        title: 'Opening saved',
        subtitle: `Changes to opening ${openingId} were saved.`,
        timeout: 6000,
      });
    }
    if (errors.length > 0) {
      setHeaderNotice({
        kind: 'error',
        title: 'Please correct the following',
        messages: errors,
        closable: true,
        focusKey: nextFocusKey(),
      });
    } else if (warnings.length > 0) {
      setHeaderNotice({
        kind: 'info',
        title: 'Note',
        messages: warnings,
        closable: true,
      });
    }

    const nextState = state?.tombstone ? { tombstone: state.tombstone } : null;
    navigate(`${location.pathname}${location.search}`, { replace: true, state: nextState });
  }, [
    openingId,
    location.state,
    location.pathname,
    location.search,
    navigate,
    display,
    setHeaderNotice,
  ]);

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
        if (!cancelled) {
          setFailure(null);
          show(d);
        }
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

  const toOptions = useCallback(
    (entries: CodeEntry[], labelOf: (e: CodeEntry) => string = extCodeDescription) =>
      entries.map((e) => ({ value: e.code, label: labelOf(e) })),
    [],
  );

  const categoryOptions = useMemo(
    () => toOptions(categories.entries),
    [categories.entries, toOptions],
  );
  const adminZoneOptions = useMemo(
    () => toOptions(adminZones.entries),
    [adminZones.entries, toOptions],
  );
  const tsbOptions = useMemo(
    () => toOptions(tsbCodes.entries, (e) => `${isCurrent(e) ? '' : '*'}${e.description}`),
    [tsbCodes.entries, toOptions],
  );
  const standTypeOptions = useMemo(
    () => toOptions(standTypes.entries),
    [standTypes.entries, toOptions],
  );
  const speciesOptions = useMemo(() => toOptions(species.entries), [species.entries, toOptions]);
  const ageClassOptions = useMemo(
    () => toOptions(ageClasses.entries),
    [ageClasses.entries, toOptions],
  );
  const heightClassOptions = useMemo(
    () => toOptions(heightClasses.entries),
    [heightClasses.entries, toOptions],
  );
  const stockingClassOptions = useMemo(
    () => toOptions(stockingClasses.entries),
    [stockingClasses.entries, toOptions],
  );
  const siteIndexSourceOptions = useMemo(
    () => toOptions(siteIndexSources.entries),
    [siteIndexSources.entries, toOptions],
  );

  const set = (k: keyof InquiryEdit) => (v: string) => setEdit((e) => (e ? { ...e, [k]: v } : e));

  const canSave = saveEnabled(tombstone, saveEnabledFor);
  const statusSelect = statusEnabled(tombstone, me);
  const spExempt = spExemptEnabled(me);
  const spExemptRequired = !!tombstone && tombstone.keys.cutBlockId.trim() !== '';
  const showExhibitA = !!data && exhibitAShown(data.openCategoryCode);

  const save = useCallback(async () => {
    if (!edit || !data || openingId === null) return;
    setBusy(true);
    setFailure(null);
    clearHeaderNotice();
    try {
      const updated = await saveOpeningInquiry(openingId, edit, data.revisionCount, keyCheck());
      const errors = updated.messages.filter((m) => m.kind === 'ERROR').map((m) => m.text);
      const warnings = updated.messages
        .filter((m) => m.kind !== 'ERROR' && m.text.trim() !== 'Save successful.')
        .map((m) => m.text);

      if (errors.length > 0) {
        setHeaderNotice({
          kind: 'error',
          title: 'Please correct the following',
          messages: errors,
          closable: true,
          focusKey: nextFocusKey(),
        });
      } else if (warnings.length > 0) {
        setHeaderNotice({
          kind: 'warning',
          title: 'Note',
          messages: warnings,
          closable: true,
        });
      } else {
        clearHeaderNotice();
      }

      display({
        kind: 'success',
        title: 'Opening saved',
        subtitle: `Changes to opening ${openingId} were saved.`,
        timeout: 6000,
      });
      await reload();
    } catch (e) {
      const err = e instanceof Error ? e : new Error('The opening could not be saved.');
      setFailure(err);
      setHeaderNotice({
        kind: 'error',
        title: 'Please correct the following',
        messages: apiFailureMessages(err),
        closable: true,
        focusKey: nextFocusKey(),
      });
    } finally {
      setBusy(false);
    }
  }, [edit, data, openingId, keyCheck, reload, display, setHeaderNotice, clearHeaderNotice]);

  // Register the header `Save changes` button on this tab only.
  const saveHandlerRef = useRef<() => void>(() => undefined);
  saveHandlerRef.current = () => {
    confirmDiscard(() => void save(), FORM_ID);
  };
  const hasData = !!data && !!edit;
  useEffect(() => {
    if (!hasData) {
      setHeaderSave(null);
      return;
    }
    setHeaderSave({
      disabled: !canSave || busy,
      busy,
      onSave: () => saveHandlerRef.current(),
    });
  }, [openingId, data, hasData, canSave, busy, setHeaderSave]);
  useEffect(() => () => setHeaderSave(null), [setHeaderSave]);

  if (!tombstone) return null;
  if (!data || !edit) {
    return failure ? (
      <RuleErrorNotification failure={failure} inline />
    ) : (
      <SkeletonText paragraph lineCount={6} />
    );
  }

  const ms = data.milestones;
  const err = (f: string) => fieldError(failure, f);
  const selectedStatusOption =
    STATUS_OPTIONS.find((o) => o.value === edit.openingStatusCode.toUpperCase()) ??
    STATUS_OPTIONS[0];
  const commentsYesNo = yesNoText(data.commentInd);
  const regenOverdue = yesNoText(data.regenOverdueInd);
  const freeGrowOverdue = yesNoText(data.freeGrowOverdueInd);
  const frpaPath = `/submission/frpa-108?openingId=${openingId}`;

  return (
    <section className="results-section results-inquiry">
      <div className="results-section__header">
        <h2 className="results-section__title">Opening inquiry</h2>
      </div>

      {/* Card 1: Opening */}
      <InquiryCard title="Opening">
        <div className="results-form-grid">
          {/* Row 1: Licensee opening ID · Opening number · Mapsheet key (2 cols) */}
          <TextInput
            id="inquiry-licenseeOpeningId"
            size="sm"
            labelText="Licensee opening ID"
            helperText="ID the licensee uses for this opening"
            maxLength={30}
            value={edit.licenseeOpeningId}
            onChange={(e) => set('licenseeOpeningId')(e.target.value)}
          />
          <MapsheetKeyField
            id="inquiry-openingKey"
            value={{
              openingNumber1: edit.openingNumber1,
              openingNumber2: edit.openingNumber2,
              openingNumber3: edit.openingNumber3,
              openingNumber4: edit.openingNumber4,
            }}
            invalidText={err('openingNumber')}
            onChange={(parts) => setEdit((e) => (e ? { ...e, ...parts } : e))}
          />

          {/* Row 2: SP exempt · Opening category · [Include Exhibit A spatial] · Dist admin zone */}
          {spExempt ? (
            <div className="results-form-grid__row-start">
              <CodeDropdown
                id="inquiry-spExemptInd"
                label="SP exempt"
                value={edit.spExemptInd}
                options={SP_EXEMPT_OPTIONS}
                required={spExemptRequired}
                invalidText={err('spExemptInd')}
                onChange={set('spExemptInd')}
              />
            </div>
          ) : (
            <ReadOnlyField label="SP exempt" className="results-form-grid__row-start">
              {formatYesNo(data.spExemptInd)}
            </ReadOnlyField>
          )}
          <CodeDropdown
            id="inquiry-openCategoryCode"
            label="Opening category"
            value={edit.openCategoryCode}
            options={categoryOptions}
            required
            invalidText={err('openCategoryCode')}
            onChange={set('openCategoryCode')}
          />
          {showExhibitA && (
            <div className="results-inquiry__checkbox-cell">
              <Checkbox
                id="inquiry-includeExhibitAInd"
                labelText="Include Exhibit A spatial"
                checked={edit.includeExhibitAInd === 'Y'}
                onChange={(_, { checked }) => set('includeExhibitAInd')(checked ? 'Y' : 'N')}
              />
            </div>
          )}
          <CodeDropdown
            id="inquiry-distAdminZone"
            label="Dist admin zone"
            value={edit.distAdminZone}
            options={adminZoneOptions}
            onChange={set('distAdminZone')}
          />

          {/* Row 3: [Opening status dropdown with Tag] · Tenure type · Block status · Opening location */}
          {statusSelect && (
            <div className="results-form-grid__row-start results-inquiry__status-dropdown">
              <Dropdown<DropdownOption>
                id="inquiry-openingStatusCode"
                size="sm"
                titleText="Opening status"
                label={PLACEHOLDER}
                items={STATUS_OPTIONS}
                selectedItem={selectedStatusOption}
                itemToString={(item) => item?.label ?? ''}
                renderSelectedItem={(item) => {
                  const st = openingStatus(item?.value);
                  return st ? <StatusTag status={st.label} tagType={st.type} size="sm" /> : null;
                }}
                onChange={({ selectedItem }) => {
                  if (selectedItem) set('openingStatusCode')(selectedItem.value);
                }}
              />
            </div>
          )}
          <ReadOnlyField
            label="Tenure type"
            className={!statusSelect ? 'results-form-grid__row-start' : undefined}
          >
            {orEmpty(data.tenureTypeCode ? `${data.tenureTypeCode} - ${data.tenureTypeDesc}` : '')}
          </ReadOnlyField>
          <ReadOnlyField label="Block status">
            {orEmpty(data.blockStatusSt ? `${data.blockStatusSt} - ${data.blockStatusDesc}` : '')}
          </ReadOnlyField>
          <ReadOnlyField label="Opening location">{orEmpty(data.openingLocnName)}</ReadOnlyField>

          {/* Row 4 (conditional): FRPA 108 application */}
          {data.frpaAppInd === 'Y' && (
            <ReadOnlyField
              label="FRPA 108 application"
              compact
              className="results-form-grid__row-start"
            >
              <Link
                to={frpaPath}
                className="cds--link"
                onClick={(e) => {
                  if (dirty) {
                    e.preventDefault();
                    confirmDiscard(() => navigate(frpaPath));
                  }
                }}
              >
                Yes (view application)
              </Link>
            </ReadOnlyField>
          )}
        </div>
      </InquiryCard>

      {/* Card 2: Administration */}
      <InquiryCard title="Administration">
        <div className="results-form-grid">
          <ReadOnlyField label="Admin forest org">{orEmpty(data.adminDistrictDesc)}</ReadOnlyField>
          <ReadOnlyField label="Tenure admin org">{orEmpty(data.tenureAdminOrgDesc)}</ReadOnlyField>
          <ReadOnlyField label="Management unit type">
            {orEmpty(
              data.mgmtUnitTypeCode ? `${data.mgmtUnitTypeCode} - ${data.mgmtUnitTypeDesc}` : '',
            )}
          </ReadOnlyField>
          <ReadOnlyField label="Management unit ID">
            {orEmpty(`${data.mgmtUnitId}   ${data.mgmtUnitIdDesc}`.trim())}
          </ReadOnlyField>
          {data.tsbDisplayOnly === 'N' ? (
            <CodeDropdown
              id="inquiry-tsbNumber"
              label="TSB"
              value={edit.tsbNumber}
              options={tsbOptions}
              invalidText={err('tsbNumber')}
              onChange={set('tsbNumber')}
            />
          ) : (
            <ReadOnlyField label="TSB">{orEmpty(data.tsbDescriptionDisplay)}</ReadOnlyField>
          )}
          <ReadOnlyField label="Timber sales office">
            {formatYesNo(data.isBcTimberSales)}
          </ReadOnlyField>
          <ReadOnlyField label="Original approval">{orEmpty(data.originalApproval)}</ReadOnlyField>
          <ReadOnlyField label="Current amendment">{orEmpty(data.currentAmendment)}</ReadOnlyField>
        </div>
      </InquiryCard>

      {/* Card 3: Key dates */}
      <InquiryCard title="Key dates">
        <div className="results-form-grid">
          <ReadOnlyField label="Actual disturbance start" compact>
            {orEmpty(data.actHarvStartDt)}
          </ReadOnlyField>
          <ReadOnlyField label="Post harvest declared date" compact>
            {isDeclaredDate(ms.phDeclaredDate) ? ms.phDeclaredDate : <EmptyValue />}
          </ReadOnlyField>
          <ReadOnlyField label="Declared to the extent practicable" compact>
            {formatYesNo(ms.extentFeasibleDeclaredInd)}
          </ReadOnlyField>

          <ReadOnlyField
            label="Regeneration declared date"
            compact
            className="results-form-grid__row-start"
          >
            {orEmpty(ms.rgDeclaredDate)}
          </ReadOnlyField>
          <ReadOnlyField label="Regeneration offset" compact>
            {orEmpty(ms.rgOffsetYrs)}
          </ReadOnlyField>
          <ReadOnlyField label="Regeneration due date" compact>
            {orEmpty(ms.rgDueDate)}
          </ReadOnlyField>
          <ReadOnlyField label="Regeneration overdue" compact>
            {regenOverdue ? (
              <span className={regenOverdue === 'Yes' ? 'results-inquiry__overdue' : undefined}>
                {regenOverdue}
              </span>
            ) : (
              <EmptyValue />
            )}
          </ReadOnlyField>

          <ReadOnlyField
            label="Free grow declared date"
            compact
            className="results-form-grid__row-start"
          >
            {orEmpty(ms.fgDeclaredDate)}
          </ReadOnlyField>
          <ReadOnlyField label="Free grow offset" compact>
            {orEmpty(ms.fgOffsetYrs)}
          </ReadOnlyField>
          <ReadOnlyField label="Free grow due date" compact>
            {orEmpty(ms.fgDueDate)}
          </ReadOnlyField>
          <ReadOnlyField label="Free growing overdue" compact>
            {freeGrowOverdue ? (
              <span className={freeGrowOverdue === 'Yes' ? 'results-inquiry__overdue' : undefined}>
                {freeGrowOverdue}
              </span>
            ) : (
              <EmptyValue />
            )}
          </ReadOnlyField>
        </div>
      </InquiryCard>

      {/* Card 4: Pre-harvest stand label */}
      <InquiryCard title="Pre-harvest stand label">
        <div className="results-form-grid">
          <CodeDropdown
            id="inquiry-prevStandTypeCode"
            label="Previous stand type"
            value={edit.prevStandTypeCode}
            options={standTypeOptions}
            invalidText={err('prevStandTypeCode')}
            onChange={set('prevStandTypeCode')}
          />
          <CodeDropdown
            id="inquiry-prevTreeSpp1Code"
            label="Previous timber type - species 1"
            value={edit.prevTreeSpp1Code}
            options={speciesOptions}
            invalidText={err('prevTreeSpp1Code')}
            onChange={set('prevTreeSpp1Code')}
          />
          <CodeDropdown
            id="inquiry-prevTreeSpp2Code"
            label="Species 2"
            value={edit.prevTreeSpp2Code}
            options={speciesOptions}
            invalidText={err('prevTreeSpp2Code')}
            onChange={set('prevTreeSpp2Code')}
          />
          <CodeDropdown
            id="inquiry-ageClassCode"
            label="Age class"
            value={edit.ageClassCode}
            options={ageClassOptions}
            invalidText={err('ageClassCode')}
            onChange={set('ageClassCode')}
          />
          <CodeDropdown
            id="inquiry-prevHeightClassCode"
            label="Height class"
            value={edit.prevHeightClassCode}
            options={heightClassOptions}
            invalidText={err('prevHeightClassCode')}
            onChange={set('prevHeightClassCode')}
          />
          <CodeDropdown
            id="inquiry-prevStockingClassCode"
            label="Stocking class"
            value={edit.prevStockingClassCode}
            options={stockingClassOptions}
            invalidText={err('prevStockingClassCode')}
            onChange={set('prevStockingClassCode')}
          />
          <TextInput
            id="inquiry-prevSiteIndex"
            size="sm"
            labelText="Site index"
            maxLength={5}
            value={edit.prevSiteIndex}
            invalid={!!err('prevSiteIndex')}
            invalidText={err('prevSiteIndex')}
            onChange={(e) => set('prevSiteIndex')(e.target.value)}
          />
          <CodeDropdown
            id="inquiry-prevSiteIndexSourceCode"
            label="Site index source"
            value={edit.prevSiteIndexSourceCode}
            options={siteIndexSourceOptions}
            invalidText={err('prevSiteIndexSourceCode')}
            onChange={set('prevSiteIndexSourceCode')}
          />
          <TextInput
            id="inquiry-maxAllowPermntAccessPct"
            size="sm"
            labelText="Maximum allowable permanent access (%)"
            maxLength={4}
            value={edit.maxAllowPermntAccessPct}
            invalid={!!err('maxAllowPermntAccessPct')}
            invalidText={err('maxAllowPermntAccessPct')}
            onChange={(e) => set('maxAllowPermntAccessPct')(e.target.value)}
          />
          <TextInput
            id="inquiry-openingGrossArea"
            size="sm"
            labelText={<RequiredLabel text="Opening gross area (ha)" />}
            aria-required="true"
            maxLength={12}
            value={edit.openingGrossArea}
            invalid={!!err('openingGrossArea')}
            invalidText={err('openingGrossArea')}
            onChange={(e) => set('openingGrossArea')(e.target.value)}
          />
          <ReadOnlyField label="Last updated">
            {orEmpty(`${data.updateUserid} ${data.updateTimestamp}`.trim())}
          </ReadOnlyField>
          <ReadOnlyField label="Opening comments">
            {commentsYesNo ? (
              can(COMMENTS) ? (
                <Link
                  to="comments"
                  className="cds--link"
                  onClick={(e) => {
                    if (dirty) {
                      e.preventDefault();
                      confirmDiscard(() => navigate('comments'));
                    }
                  }}
                >
                  {`${commentsYesNo} (view comments)`}
                </Link>
              ) : (
                commentsYesNo
              )
            ) : (
              <EmptyValue />
            )}
          </ReadOnlyField>
          <ReadOnlyField label="Spatial data exists" compact>
            {formatYesNo(data.spatialInd)}
          </ReadOnlyField>
        </div>
      </InquiryCard>

      {/* Card 5: Maps */}
      <InquiryCard title="Maps">
        {data.maps.length === 0 ? (
          <NoRecords
            compact
            title="No maps for this opening"
            body="No site plan or forest cover maps exist for this opening."
          />
        ) : (
          <div className="results-table-scroll">
            <Table size="md" className="results-inquiry__maps">
              <TableHead>
                <TableRow>
                  <TableHeader>Site plan/forest cover map date</TableHeader>
                  <TableHeader>Map</TableHeader>
                </TableRow>
              </TableHead>
              <TableBody>
                {data.maps.map((m) => (
                  <TableRow key={m.openingMapImageId ?? `current-${m.openingMapDate}`}>
                    <TableCell>{orEmpty(m.openingMapDate)}</TableCell>
                    {/* "Y" opens the RESULTS342 live overlay (current site plan over current forest cover). */}
                    <TableCell>
                      {m.ovlInd === 'Y' && openingId !== null && can(A342) ? (
                        <Link to={overlayMapPath(openingId)} className="cds--link">
                          {m.ovlInd}
                        </Link>
                      ) : (
                        orEmpty(m.ovlInd)
                      )}
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        )}
      </InquiryCard>
    </section>
  );
};

export default OpeningInquiryScreen;
