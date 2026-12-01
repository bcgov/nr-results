import { Button, Checkbox, Select, SelectItem, TextInput } from '@carbon/react';
import { useState, type FC } from 'react';
import { useNavigate } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import type { Me } from '@/context/me/MeContext';
import { useMe } from '@/context/me/useMe';
import { useCodeList } from '@/hooks/useCodeList';
import NotAuthorized from '@/pages/opening/NotAuthorized';
import PageLayout from '@/pages/PageLayout';
import { extCodeDescription, isCurrent, type CodeEntry } from '@/services/codeLists';
import { addOpening, type AddOpeningForm } from '@/services/openingAdd';

export const SCREEN = 'RESULTS302ADDOPENINGACTION';
export const SAVE = `${SCREEN}/Save`;

/** confirm302SaveApprovedRecord.jsp, verbatim (register T6: the popup now works). */
export const EXHIBIT_A_HEADING = 'Confirm Exhibit A Spatial Save';
export const EXHIBIT_A_TEXT =
  'Spatial has been saved, however, will not appear until after Standard Units have been entered.';

/** Where a new opening's confirmation messages travel to the inquiry tab (navigation state). */
export const INQUIRY_MESSAGES_STATE = 'inquiryMessages';

const EMPTY: AddOpeningForm = {
  adminDistrictNo: '',
  openCategoryCode: '',
  openingNumber1: '',
  openingNumber2: '',
  openingNumber3: '',
  openingNumber4: '',
  openingLocnName: '',
  forestFileId: '',
  cuttingPermitId: '',
  cutBlockId: '',
  maxAllowPermntAccessPct: '',
  openingGrossArea: '',
  approveDate: '',
  prevStandTypeCode: '',
  prevTreeSpp1Code: '',
  prevTreeSpp2Code: '',
  ageClassCode: '',
  prevHeightClassCode: '',
  prevStockingClassCode: '',
  prevSiteIndex: '',
  prevSiteIndexSourceCode: '',
  includeExhibitAInd: 'N',
};

/** setDefaultValues: the user's org unit unless the user is at HQ (org level H). */
export function defaultForm(me: Me | null): AddOpeningForm {
  if (me && me.orgLevel.toUpperCase() !== 'H' && me.orgUnitNo !== null) {
    return { ...EMPTY, adminDistrictNo: String(me.orgUnitNo) };
  }
  return EMPTY;
}

/**
 * RESULTS302 Add New Opening (no tombstone, no tab bar), opened by the 301 "Add"
 * button at `/openings/new`. Save creates the opening and opens its Opening Inquiry
 * tab; Cancel goes back.
 */
const AddOpeningPage: FC = () => {
  const navigate = useNavigate();
  const { me, can } = useMe();
  const [form, setForm] = useState<AddOpeningForm>(() => defaultForm(me));
  const [failure, setFailure] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirmOpen, setConfirmOpen] = useState(false);

  const orgUnits = useCodeList('sil.lookup.orgunit');
  const categories = useCodeList('results.lookup.categoryCodes');
  const standTypes = useCodeList('results.lookup.stockingStatusCodes');
  const species = useCodeList('results.lookup.treeSpeciesCodes');
  const ageClasses = useCodeList('results.lookup.ageClassCodes');
  const heightClasses = useCodeList('results.lookup.heightClassCodes');
  const stockingClasses = useCodeList('results.lookup.stockingClassCodes');
  const siteIndexSources = useCodeList('results.lookup.siteIndexSrcCodes');

  if (!can(SCREEN)) {
    return (
      <PageLayout title="Add New Opening">
        <NotAuthorized subtitle="You are not authorized to view Add New Opening." />
      </PageLayout>
    );
  }

  const set = (k: keyof AddOpeningForm) => (v: string) => setForm((f) => ({ ...f, [k]: v }));
  const err = (f: string) => fieldError(failure, f);
  const woodlot = form.openCategoryCode.endsWith('WL');

  const setCategory = (v: string) =>
    // displayExhibitASpatial(): the box is hidden and unchecked unless the category ends with WL.
    setForm((f) => ({
      ...f,
      openCategoryCode: v,
      includeExhibitAInd: v.endsWith('WL') ? f.includeExhibitAInd : 'N',
    }));

  const save = async () => {
    setBusy(true);
    setFailure(null);
    try {
      const r = await addOpening(form);
      navigate(`/openings/${r.openingId}/inquiry`, {
        state: { [INQUIRY_MESSAGES_STATE]: r.messages },
      });
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error('The opening could not be saved.'));
    } finally {
      setBusy(false);
    }
  };

  const select = (
    id: keyof AddOpeningForm,
    label: string,
    entries: CodeEntry[],
    labelOf: (e: CodeEntry) => string = extCodeDescription,
    onChange: (v: string) => void = set(id),
  ) => (
    <Select
      id={`add-${id}`}
      labelText={label}
      value={form[id]}
      invalid={!!err(id)}
      invalidText={err(id)}
      onChange={(e) => onChange(e.target.value)}
    >
      <SelectItem value="" text="" />
      {entries.map((e) => (
        <SelectItem key={e.code} value={e.code} text={labelOf(e)} />
      ))}
    </Select>
  );
  const text = (id: keyof AddOpeningForm, label: string, max: number) => (
    <TextInput
      id={`add-${id}`}
      labelText={label}
      maxLength={max}
      value={form[id]}
      invalid={!!err(id)}
      invalidText={err(id)}
      onChange={(e) => set(id)(e.target.value)}
    />
  );

  return (
    <PageLayout title="Add New Opening">
      <div className="results-section">
        <RuleErrorNotification failure={failure} />
        <div className="results-form-grid">
          {select('adminDistrictNo', 'Org Unit', orgUnits.entries, (e) => e.description)}
          {/* removeExpiredCodes: only current categories are offered. */}
          {select(
            'openCategoryCode',
            'Opening Category',
            categories.entries.filter((e) => isCurrent(e)),
            extCodeDescription,
            setCategory,
          )}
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
                  id={`add-${k}`}
                  labelText={label}
                  hideLabel
                  maxLength={max}
                  value={form[k]}
                  invalid={k === 'openingNumber1' && !!err('openingNumber')}
                  invalidText={k === 'openingNumber1' ? err('openingNumber') : undefined}
                  onChange={(e) => set(k)(e.target.value)}
                />
              ))}
            </div>
          </fieldset>
          {text('openingLocnName', 'Opening Location', 30)}
          {text('forestFileId', 'Licence No', 10)}
          {text('cuttingPermitId', 'Cutting Permit', 3)}
          {text('cutBlockId', 'Cut Block', 10)}
          {text('maxAllowPermntAccessPct', 'Max Allowable Permanent Access', 3)}
          {text('openingGrossArea', 'Opening Gross Area', 6)}
          {text('approveDate', 'Approval Date (YYYY-MM-DD)', 10)}
        </div>
        <div className="results-section">
          <h2 className="results-section__subtitle">Pre-Harvest Stand Label</h2>
          <div className="results-form-grid">
            {select('prevStandTypeCode', 'Previous Stand Type', standTypes.entries)}
            {select('prevTreeSpp1Code', 'Previous Timber Type - Species 1', species.entries)}
            {select('prevTreeSpp2Code', 'Species 2', species.entries)}
            {select('ageClassCode', 'Age Class', ageClasses.entries)}
            {select('prevHeightClassCode', 'Height Class', heightClasses.entries)}
            {select('prevStockingClassCode', 'Stocking Class', stockingClasses.entries)}
            {text('prevSiteIndex', 'Site Index', 5)}
            {select('prevSiteIndexSourceCode', 'Site Index Source', siteIndexSources.entries)}
          </div>
        </div>
        {woodlot && (
          <Checkbox
            id="add-includeExhibitAInd"
            labelText="Include Exhibit A Spatial"
            checked={form.includeExhibitAInd === 'Y'}
            onChange={(_, { checked }) => set('includeExhibitAInd')(checked ? 'Y' : 'N')}
          />
        )}
        <div className="results-form-actions">
          <Button kind="secondary" onClick={() => navigate(-1)}>
            Cancel
          </Button>
          <Button
            kind="primary"
            disabled={!can(SAVE) || busy}
            onClick={() => (form.includeExhibitAInd === 'Y' ? setConfirmOpen(true) : void save())}
          >
            Save
          </Button>
        </div>
        <ConfirmationModal
          open={confirmOpen}
          onClose={() => setConfirmOpen(false)}
          heading={EXHIBIT_A_HEADING}
          confirmLabel="Yes"
          cancelLabel="No"
          onConfirm={() => save()}
        >
          {EXHIBIT_A_TEXT}
        </ConfirmationModal>
      </div>
    </PageLayout>
  );
};

export default AddOpeningPage;
