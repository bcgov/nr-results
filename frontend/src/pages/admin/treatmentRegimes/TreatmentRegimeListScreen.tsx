import {
  Button,
  InlineNotification,
  Pagination,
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
  Tile,
} from '@carbon/react';
import { useCallback, useEffect, useRef, useState, type FC } from 'react';
import { useLocation, useNavigate, useSearchParams } from 'react-router-dom';

import ConfirmationModal from '@/components/ConfirmationModal';
import { NoRecords } from '@/components/EmptyState/NoResults';
import ReadOnlyField from '@/components/ReadOnlyField';
import BecFieldsInput from '@/components/search/BecFieldsInput';
import BgcLookup from '@/components/search/BgcLookup';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useCodeList } from '@/hooks/useCodeList';
import { EMPTY_BEC, type BecFields } from '@/services/bgcSearch';
import { getTombstone } from '@/services/openingTombstone';

import {
  A530,
  deleteRegime,
  listRegimes,
  saveRegime,
  type Regime,
  type RegimeList,
} from './treatmentRegimeApi';
import './treatmentRegimes.scss';

export const GO = `${A530}/Go`;
export const SAVE = `${A530}/Save`;
export const CANCEL = `${A530}/Cancel`;
export const DETAILS = `${A530}/Details`;
export const UPDATE = `${A530}/Update`;
export const DELETE = `${A530}/Delete`;
export const SEARCH_BGC = `${A530}/searchBgc`;

/** Legacy texts, verbatim. */
export const SAVE_SUCCESS = 'Save successful.';
export const DELETE_SUCCESS = 'Delete successful.';
export const CONFIRM_DELETE = 'Do you wish to delete this treatment regime?';

/** Legacy `pg:pager maxPageItems="<%= maxRecords %>"` (header.jsp: 50). */
export const PAGE_SIZE = 50;

/** The edit area (legacy `treatmentRegime` bean). */
interface EditArea {
  treatmentRegimeId: number | null;
  revisionCount: number | null;
  treatmentRegimeName: string;
  bec: BecFields;
}

const EMPTY_EDIT: EditArea = {
  treatmentRegimeId: null,
  revisionCount: null,
  treatmentRegimeName: '',
  bec: EMPTY_BEC,
};

const becOf = (r: Regime): BecFields => ({
  bgcZoneCode: r.bgcZoneCode,
  bgcSubzoneCode: r.bgcSubzoneCode,
  bgcVariant: r.bgcVariant,
  bgcPhase: r.bgcPhase,
  becSiteSeriesCd: r.becSiteSeriesCd,
  becSiteSeriesPhaseCd: r.becSiteSeriesPhaseCd,
  becSeral: r.becSeral,
});

const toError = (e: unknown) => (e instanceof Error ? e : new Error(String(e)));

/**
 * RESULTS530 Treatment Regime List (legacy results530TreatmentRegime.jsp, docs/legacy/screens.md AD530).
 * With `?copyToOpening=<id>` (RESULTS315 "Copy Regime") the screen is read-only: the org unit is the opening's
 * tombstone org unit, and Details opens RESULTS531 in copy mode.
 */
const TreatmentRegimeListScreen: FC = () => {
  const { me, can } = useMe();
  const navigate = useNavigate();
  const location = useLocation();
  const [params] = useSearchParams();
  const copyTo = params.get('copyToOpening');
  const copyMode = !!copyTo;
  const orgUnits = useCodeList('sil.lookup.districtOrgUnitCode');

  const [orgUnit, setOrgUnit] = useState('');
  const [list, setList] = useState<RegimeList | null>(null);
  const [edit, setEdit] = useState<EditArea>(EMPTY_EDIT);
  const [failure, setFailure] = useState<Error | null>(null);
  const [message, setMessage] = useState<string | null>(
    (location.state as { message?: string } | null)?.message ?? null,
  );
  const [loading, setLoading] = useState(false);
  const [page, setPage] = useState(1);
  const [toDelete, setToDelete] = useState<Regime | null>(null);
  const startedRef = useRef(false);

  const load = useCallback(async (org: string, after?: string) => {
    setFailure(null);
    setLoading(true);
    try {
      const l = await listRegimes(org === '' ? null : Number(org));
      setList(l);
      setPage(1);
      // An empty list shows the empty state below (legacy "No records found.").
      setMessage(after ?? null);
    } catch (e) {
      setList(null);
      setFailure(toError(e));
    } finally {
      setLoading(false);
    }
  }, []);

  // Entry: legacy defaulted a district user's own org unit and searched it at once; from RESULTS315 the
  // tombstone's org unit (processActivitiesRequest); a Delete in RESULTS531 came back with the regime's org unit.
  useEffect(() => {
    if (startedRef.current || !me) return;
    startedRef.current = true;
    const back = (location.state as { orgUnitNo?: number } | null)?.orgUnitNo;
    const keep = (location.state as { message?: string } | null)?.message;
    const start = (org: string) => {
      setOrgUnit(org);
      if (org) void load(org, keep);
    };
    if (back != null) {
      start(String(back));
    } else if (copyTo) {
      getTombstone(copyTo)
        .then((t) => start(t.keys.orgUnitNo))
        .catch((e: unknown) => setFailure(toError(e)));
    } else if (me.orgLevel === 'D' && me.orgUnitNo != null) {
      start(String(me.orgUnitNo));
    }
  }, [me, copyTo, location.state, load]);

  const loaded = list != null;
  const canMaintain = !!list?.canMaintain;
  const ministry = !!me?.ministry;
  const fieldsEnabled = loaded && !copyMode;

  const go = () => {
    setEdit(EMPTY_EDIT);
    void load(orgUnit);
  };

  const save = async () => {
    setFailure(null);
    setMessage(null);
    try {
      const l = await saveRegime({
        treatmentRegimeId: edit.treatmentRegimeId,
        revisionCount: edit.revisionCount,
        orgUnitNo: list?.orgUnitNo ?? null,
        treatmentRegimeName: edit.treatmentRegimeName,
        bec: edit.bec,
      });
      setList(l);
      setEdit(EMPTY_EDIT);
      setMessage(SAVE_SUCCESS);
    } catch (e) {
      setFailure(toError(e));
    }
  };

  const remove = async (r: Regime) => {
    setFailure(null);
    setMessage(null);
    try {
      const l = await deleteRegime(r.treatmentRegimeId, r.revisionCount);
      setList(l);
      // Legacy handleGet cleared the form (formBean.clear) before re-reading.
      setEdit(EMPTY_EDIT);
      setMessage(DELETE_SUCCESS);
    } catch (e) {
      setFailure(toError(e));
    }
  };

  const details = (r: Regime) => {
    const q = copyTo ? `?copyToOpening=${encodeURIComponent(copyTo)}` : '';
    navigate(`${r.treatmentRegimeId}${q}`);
  };

  const rows = list?.regimes ?? [];
  const shown = rows.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE);

  return (
    <div className="results-search-page treatment-regimes">
      <div className="results-search__header">
        <div>
          <h1>Treatment Regime List</h1>
          <p className="results-search__subtitle">
            {copyMode
              ? `Select a treatment regime to copy to opening ${copyTo}.`
              : 'Treatment regimes of an org unit.'}
          </p>
        </div>
      </div>

      <RuleErrorNotification failure={failure} />
      {message && <InlineNotification kind="success" lowContrast hideCloseButton title={message} />}

      <Tile className="results-criteria">
        <form
          className="results-criteria"
          aria-label="Org unit"
          onSubmit={(e) => {
            e.preventDefault();
            go();
          }}
        >
          <div className="results-form-grid">
            <Select
              id="tr530-org"
              labelText="Org Unit"
              value={orgUnit}
              onChange={(e) => setOrgUnit(e.target.value)}
              invalid={!!fieldError(failure, 'orgUnitNo')}
              invalidText={fieldError(failure, 'orgUnitNo')}
            >
              <SelectItem value="" text="" />
              {orgUnits.entries.map((o) => (
                <SelectItem key={o.code} value={o.code} text={o.description} />
              ))}
            </Select>
          </div>
          <div className="results-form-actions">
            <Button type="submit" size="md" disabled={!can(GO)}>
              Go
            </Button>
          </div>
        </form>
      </Tile>

      <section className="results-section" aria-labelledby="tr530-results-title">
        <div className="results-section__header">
          <h2 className="results-section__title" id="tr530-results-title">
            Treatment Regimes
          </h2>
          <div className="results-section__actions">
            <span>
              <strong>{rows.length}</strong> rows returned
            </span>
          </div>
        </div>

        <form
          className="results-criteria"
          aria-label="Treatment regime"
          onSubmit={(e) => {
            e.preventDefault();
            void save();
          }}
        >
          <div className="results-form-grid">
            <ReadOnlyField label="ID" data-testid="tr530-id">
              {edit.treatmentRegimeId == null ? '' : String(edit.treatmentRegimeId)}
            </ReadOnlyField>
            <TextInput
              id="tr530-name"
              labelText="Name"
              maxLength={30}
              value={edit.treatmentRegimeName}
              disabled={!fieldsEnabled}
              invalid={!!fieldError(failure, 'treatmentRegimeName')}
              invalidText={fieldError(failure, 'treatmentRegimeName')}
              onChange={(e) => setEdit({ ...edit, treatmentRegimeName: e.target.value })}
            />
            <BecFieldsInput
              idPrefix="tr530"
              value={edit.bec}
              onChange={(bec) => setEdit({ ...edit, bec })}
              failure={failure}
              disabled={!fieldsEnabled}
              lookup={
                <BgcLookup
                  current={edit.bec}
                  disabled={!fieldsEnabled || !can(SEARCH_BGC)}
                  onSelect={(bec) => setEdit({ ...edit, bec })}
                />
              }
            />
          </div>
          <div className="results-form-actions">
            <Button
              type="button"
              size="md"
              kind="secondary"
              disabled={!(loaded && !copyMode && ministry)}
              onClick={() => {
                setFailure(null);
                setEdit(EMPTY_EDIT);
              }}
            >
              Cancel
            </Button>
            <Button
              type="submit"
              size="md"
              disabled={!(can(SAVE) && canMaintain && loaded && !copyMode)}
            >
              Save
            </Button>
          </div>
        </form>

        {loading ? (
          <SkeletonText paragraph lineCount={4} />
        ) : loaded && rows.length === 0 ? (
          <NoRecords compact body="This org unit has no treatment regimes." />
        ) : (
          rows.length > 0 && (
            <div className="treatment-regimes__table-wrap">
              <Table size="md" aria-label="Treatment regimes">
                <TableHead>
                  <TableRow>
                    {[
                      'ID',
                      'Name',
                      'BGC Zone',
                      'Sub Zone',
                      'Variant',
                      'Phase',
                      'Site Series',
                      'Site Series Phase',
                      'Seral',
                    ].map((h) => (
                      <TableHeader key={h}>{h}</TableHeader>
                    ))}
                    <TableHeader>
                      <span className="cds--visually-hidden">Actions</span>
                    </TableHeader>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {shown.map((r) => (
                    <TableRow key={r.treatmentRegimeId}>
                      <TableCell>{r.treatmentRegimeId}</TableCell>
                      <TableCell>{r.treatmentRegimeName}</TableCell>
                      <TableCell>{r.bgcZoneCode}</TableCell>
                      <TableCell>{r.bgcSubzoneCode}</TableCell>
                      <TableCell>{r.bgcVariant}</TableCell>
                      <TableCell>{r.bgcPhase}</TableCell>
                      <TableCell>{r.becSiteSeriesCd}</TableCell>
                      <TableCell>{r.becSiteSeriesPhaseCd}</TableCell>
                      <TableCell>{r.becSeral}</TableCell>
                      <TableCell>
                        <div className="treatment-regimes__row-actions">
                          <Button
                            size="sm"
                            kind="ghost"
                            disabled={!can(DETAILS)}
                            onClick={() => details(r)}
                          >
                            Details
                          </Button>
                          <Button
                            size="sm"
                            kind="ghost"
                            disabled={!(can(UPDATE) && canMaintain && !copyMode)}
                            onClick={() => {
                              setFailure(null);
                              setEdit({
                                treatmentRegimeId: r.treatmentRegimeId,
                                revisionCount: r.revisionCount,
                                treatmentRegimeName: r.treatmentRegimeName,
                                bec: becOf(r),
                              });
                            }}
                          >
                            Update
                          </Button>
                          <Button
                            size="sm"
                            kind="ghost"
                            disabled={
                              !(
                                can(DELETE) &&
                                canMaintain &&
                                !copyMode &&
                                r.hasActivityInd.toUpperCase() !== 'Y'
                              )
                            }
                            onClick={() => setToDelete(r)}
                          >
                            Delete
                          </Button>
                        </div>
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
              {rows.length > PAGE_SIZE && (
                <Pagination
                  page={page}
                  pageSize={PAGE_SIZE}
                  pageSizes={[PAGE_SIZE]}
                  totalItems={rows.length}
                  onChange={({ page: p }) => setPage(p)}
                />
              )}
            </div>
          )
        )}
      </section>

      {toDelete != null && (
        <ConfirmationModal
          open
          onClose={() => setToDelete(null)}
          heading="Delete treatment regime"
          confirmLabel="Delete"
          danger
          onConfirm={async () => {
            const r = toDelete;
            setToDelete(null);
            await remove(r);
          }}
        >
          {CONFIRM_DELETE}
        </ConfirmationModal>
      )}
    </div>
  );
};

export default TreatmentRegimeListScreen;
