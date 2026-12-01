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
import { useState, type FC } from 'react';

import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import { useMe } from '@/context/me/useMe';
import { useCodeList } from '@/hooks/useCodeList';
import { extCodeDescription, isCurrent, type CodeEntry } from '@/services/codeLists';

import { A510, listXrefs, saveXref, type Xref, type XrefList } from './activityCodesApi';
import './activityCodes.scss';

export const GO = `${A510}/Go`;
export const SAVE = `${A510}/Save`;
export const CANCEL = `${A510}/Cancel`;
export const UPDATE = `${A510}/Update`;

/** Legacy texts, verbatim. */
export const SAVE_SUCCESS = 'Save successful.';

/** Legacy `pg:pager maxPageItems="20"` (results510ActivityMaint.jsp). */
export const PAGE_SIZE = 20;

/** The edit row (legacy `saveBean`). */
interface EditRow {
  silvActivityXrefId: number | null;
  revisionCount: number | null;
  silvBaseCode: string;
  silvTechniqueCode: string;
  silvMethodCode: string;
  silvActivityMeasureCode: string;
  estimatedUnitCost: string;
  description: string;
}

const EMPTY_EDIT: EditRow = {
  silvActivityXrefId: null,
  revisionCount: null,
  silvBaseCode: '',
  silvTechniqueCode: '',
  silvMethodCode: '',
  silvActivityMeasureCode: '',
  estimatedUnitCost: '',
  description: '',
};

const toError = (e: unknown) => (e instanceof Error ? e : new Error(String(e)));

/** Legacy `ExtCodeBean.getExtCode()`: the code, "*"-prefixed when it is not valid today (edit-row selects). */
const extCode = (c: CodeEntry) => `${isCurrent(c) ? '' : '*'}${c.code}`;

/**
 * RESULTS510 Activity Maintenance (legacy results510ActivityMaint.jsp, docs/legacy/screens.md AD510): the
 * base/technique/method cross-reference with its unit of measure and estimated unit cost. Go lists a base (and
 * technique); Save adds a combination or, after Update, changes its unit cost (the code selects are then disabled).
 */
const ActivityCodesPage: FC = () => {
  const { can } = useMe();
  const bases = useCodeList('results.lookup.baseCodes');
  const techniques = useCodeList('results.lookup.techniqueCodes');
  const methods = useCodeList('results.lookup.methodCodes');
  const uoms = useCodeList('results.lookup.activityMeasurementCodes');

  const [base, setBase] = useState('');
  const [technique, setTechnique] = useState('');
  const [list, setList] = useState<XrefList | null>(null);
  const [edit, setEdit] = useState<EditRow>(EMPTY_EDIT);
  const [failure, setFailure] = useState<Error | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [page, setPage] = useState(1);

  // Legacy Results510FieldManager.getSaveEnable(): the code selects are enabled only for a new xref.
  const isNew = edit.silvActivityXrefId === null;

  const go = async () => {
    setFailure(null);
    setMessage(null);
    // forceFormats on Go: the list, the pager and the edit row are cleared.
    setEdit(EMPTY_EDIT);
    setLoading(true);
    try {
      const l = await listXrefs(base, technique);
      setList(l);
      setPage(1);
    } catch (e) {
      setList(null);
      setFailure(toError(e));
    } finally {
      setLoading(false);
    }
  };

  const save = async () => {
    setFailure(null);
    setMessage(null);
    try {
      // The criteria are a separate legacy form: the list is re-read with the last Go's criteria.
      const l = await saveXref({
        silvActivityXrefId: edit.silvActivityXrefId,
        revisionCount: edit.revisionCount,
        silvBaseCode: edit.silvBaseCode,
        silvTechniqueCode: edit.silvTechniqueCode,
        silvMethodCode: edit.silvMethodCode,
        silvActivityMeasureCode: edit.silvActivityMeasureCode,
        estimatedUnitCost: edit.estimatedUnitCost,
        searchBaseCode: list?.silvBaseCode ?? '',
        searchTechniqueCode: list?.silvTechniqueCode ?? '',
      });
      setList(l);
      setEdit(EMPTY_EDIT);
      setMessage(SAVE_SUCCESS);
    } catch (e) {
      setFailure(toError(e));
    }
  };

  const update = (r: Xref) => {
    setFailure(null);
    setMessage(null);
    setEdit({
      silvActivityXrefId: r.silvActivityXrefId,
      revisionCount: r.revisionCount,
      silvBaseCode: r.silvBaseCode,
      silvTechniqueCode: r.silvTechniqueCode,
      silvMethodCode: r.silvMethodCode,
      silvActivityMeasureCode: r.silvActivityMeasureCode,
      estimatedUnitCost: r.estimatedUnitCost,
      description: r.description,
    });
  };

  const rows = list?.rows ?? [];
  const shown = rows.slice((page - 1) * PAGE_SIZE, page * PAGE_SIZE);

  const codeSelect = (
    id: string,
    label: string,
    field: keyof Pick<
      EditRow,
      'silvBaseCode' | 'silvTechniqueCode' | 'silvMethodCode' | 'silvActivityMeasureCode'
    >,
    entries: CodeEntry[],
  ) => (
    <Select
      id={id}
      labelText={label}
      value={edit[field]}
      disabled={!isNew}
      invalid={!!fieldError(failure, field)}
      invalidText={fieldError(failure, field)}
      onChange={(e) => setEdit({ ...edit, [field]: e.target.value })}
    >
      <SelectItem value="" text="" />
      {entries.map((c) => (
        <SelectItem key={c.code} value={c.code} text={extCode(c)} />
      ))}
    </Select>
  );

  return (
    <div className="results-search-page activity-codes">
      <div className="results-search__header">
        <div>
          <h1>Activity Maintenance</h1>
          <p className="results-search__subtitle">
            Activity code combinations (base, technique, method) with their unit of measure and
            estimated unit cost.
          </p>
        </div>
      </div>

      <RuleErrorNotification failure={failure} />
      {message && <InlineNotification kind="success" lowContrast hideCloseButton title={message} />}

      <Tile className="results-criteria">
        <form
          className="results-criteria"
          aria-label="Activity code criteria"
          onSubmit={(e) => {
            e.preventDefault();
            void go();
          }}
        >
          <div className="results-form-grid">
            <Select
              id="ac510-base"
              labelText="Base"
              value={base}
              onChange={(e) => setBase(e.target.value)}
              invalid={!!fieldError(failure, 'searchBaseCode')}
              invalidText={fieldError(failure, 'searchBaseCode')}
            >
              <SelectItem value="" text="" />
              {bases.entries.map((c) => (
                <SelectItem key={c.code} value={c.code} text={extCodeDescription(c)} />
              ))}
            </Select>
            <Select
              id="ac510-technique"
              labelText="Technique"
              value={technique}
              onChange={(e) => setTechnique(e.target.value)}
            >
              <SelectItem value="" text="" />
              {techniques.entries.map((c) => (
                <SelectItem key={c.code} value={c.code} text={extCodeDescription(c)} />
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

      <section className="results-section" aria-labelledby="ac510-results-title">
        <div className="results-section__header">
          <h2 className="results-section__title" id="ac510-results-title">
            Activity Codes
          </h2>
          <div className="results-section__actions">
            <span>
              <strong>{rows.length}</strong> rows returned
            </span>
          </div>
        </div>

        <form
          className="results-criteria"
          aria-label="Activity code"
          onSubmit={(e) => {
            e.preventDefault();
            void save();
          }}
        >
          <div className="results-form-grid">
            {codeSelect('ac510-edit-base', 'Base', 'silvBaseCode', bases.entries)}
            {codeSelect(
              'ac510-edit-technique',
              'Technique',
              'silvTechniqueCode',
              techniques.entries,
            )}
            {codeSelect('ac510-edit-method', 'Method', 'silvMethodCode', methods.entries)}
            {codeSelect('ac510-edit-uom', 'UOM', 'silvActivityMeasureCode', uoms.entries)}
            <TextInput
              id="ac510-edit-cost"
              labelText="Unit Cost"
              maxLength={10}
              value={edit.estimatedUnitCost}
              invalid={!!fieldError(failure, 'estimatedUnitCost')}
              invalidText={fieldError(failure, 'estimatedUnitCost')}
              onChange={(e) => setEdit({ ...edit, estimatedUnitCost: e.target.value })}
            />
            <TextInput
              id="ac510-edit-desc"
              className="results-form-grid__wide"
              labelText="Description"
              readOnly
              value={edit.description}
            />
          </div>
          <div className="results-form-actions">
            <Button
              type="button"
              size="md"
              kind="secondary"
              disabled={!can(CANCEL)}
              onClick={() => {
                setFailure(null);
                setEdit(EMPTY_EDIT);
              }}
            >
              Cancel
            </Button>
            <Button type="submit" size="md" disabled={!can(SAVE)}>
              Save
            </Button>
          </div>
        </form>

        {loading ? (
          <SkeletonText paragraph lineCount={4} />
        ) : list && rows.length === 0 ? (
          // Legacy "No records found." after Go.
          <NoRecords compact body="No activity codes match this base and technique." />
        ) : (
          rows.length > 0 && (
            <div className="activity-codes__table-wrap">
              <Table size="md" aria-label="Activity codes">
                <TableHead>
                  <TableRow>
                    {['Base', 'Technique', 'Method', 'UOM', 'Unit Cost', 'Description'].map((h) => (
                      <TableHeader key={h}>{h}</TableHeader>
                    ))}
                    <TableHeader>
                      <span className="cds--visually-hidden">Actions</span>
                    </TableHeader>
                  </TableRow>
                </TableHead>
                <TableBody>
                  {shown.map((r) => (
                    <TableRow key={r.silvActivityXrefId}>
                      <TableCell>{r.silvBaseCode}</TableCell>
                      <TableCell>{r.silvTechniqueCode}</TableCell>
                      <TableCell>{r.silvMethodCode}</TableCell>
                      <TableCell>{r.silvActivityMeasureCode}</TableCell>
                      <TableCell className="activity-codes__number">
                        {r.estimatedUnitCost}
                      </TableCell>
                      <TableCell>{r.description}</TableCell>
                      <TableCell>
                        <Button
                          size="sm"
                          kind="ghost"
                          disabled={!can(UPDATE)}
                          onClick={() => update(r)}
                        >
                          Update
                        </Button>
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
    </div>
  );
};

export default ActivityCodesPage;
