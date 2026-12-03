import {
  Button,
  ComboBox,
  FilterableMultiSelect,
  InlineLoading,
  RadioButton,
  RadioButtonGroup,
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
import { useEffect, useMemo, useRef, useState, type FC } from 'react';
import { useSearchParams } from 'react-router-dom';

import DateField from '@/components/DateField';
import { NoRecords } from '@/components/EmptyState/NoResults';
import RuleErrorNotification, { fieldError } from '@/components/search/RuleErrorNotification';
import PageLayout from '@/pages/PageLayout';
import {
  getPromptOptions,
  getReports,
  runReport,
  type PromptOption,
  type PromptValue,
  type ReportFormat,
  type ReportPrompt,
  type ReportSummary,
} from '@/services/reports';
import { triggerBrowserDownload } from '@/utils/download';

import './reports.scss';

type Values = Record<string, PromptValue>;

/** The form's starting values: each prompt's legacy default (a comma list for a multi LIST). */
export function initialValues(report: ReportSummary): Values {
  const out: Values = {};
  for (const p of report.prompts) {
    const d = p.defaultValue ?? '';
    out[p.name] = p.multi
      ? d
          .split(',')
          .map((s) => s.trim())
          .filter(Boolean)
      : d;
  }
  return out;
}

/** Reports grouped as the catalog lists them (by group, then title). */
export function groupReports(reports: ReportSummary[]): [string, ReportSummary[]][] {
  const groups = new Map<string, ReportSummary[]>();
  for (const r of reports) groups.set(r.group, [...(groups.get(r.group) ?? []), r]);
  return [...groups.entries()];
}

const hasValue = (v: PromptValue | undefined) =>
  Array.isArray(v) ? v.length > 0 : (v ?? '').trim() !== '';

const labelOf = (p: ReportPrompt) => (p.required ? `${p.label} *` : p.label);

interface PromptFieldProps {
  reportId: string;
  prompt: ReportPrompt;
  value: PromptValue | undefined;
  options: PromptOption[] | undefined;
  invalidText?: string;
  onChange: (value: PromptValue) => void;
}

/** One prompt as a Carbon input, by type (docs/reports.md "Prompts"). */
const PromptField: FC<PromptFieldProps> = ({
  reportId,
  prompt,
  value,
  options,
  invalidText,
  onChange,
}) => {
  const id = `report-${reportId}-${prompt.name}`;
  const text = Array.isArray(value) ? value.join(',') : (value ?? '');
  const choices = options ?? [];

  switch (prompt.type) {
    case 'DATE':
      return (
        <DateField
          id={id}
          labelText={labelOf(prompt)}
          value={text}
          onChange={onChange}
          invalidText={invalidText}
        />
      );
    case 'BOOLEAN':
      return (
        <Select
          id={id}
          labelText={labelOf(prompt)}
          value={text}
          invalid={!!invalidText}
          invalidText={invalidText}
          onChange={(e) => onChange(e.target.value)}
        >
          <SelectItem value="" text="" />
          <SelectItem value="Y" text="Yes" />
          <SelectItem value="N" text="No" />
        </Select>
      );
    case 'OPERATOR':
      return (
        <Select
          id={id}
          labelText={labelOf(prompt)}
          value={text}
          invalid={!!invalidText}
          invalidText={invalidText}
          onChange={(e) => onChange(e.target.value)}
        >
          <SelectItem value="" text="" />
          {choices.map((o) => (
            <SelectItem key={o.value} value={o.value} text={o.label} />
          ))}
        </Select>
      );
    case 'LIST':
      if (options === undefined) return <SkeletonText />;
      if (prompt.multi) {
        const selected = Array.isArray(value) ? value : [];
        return (
          <FilterableMultiSelect<PromptOption>
            // Remount when the selection is reset (Clear), so the initial selection applies again.
            key={`${id}-${selected.length === 0 ? 'empty' : 'set'}`}
            id={id}
            titleText={labelOf(prompt)}
            placeholder="Choose one or more"
            items={choices}
            itemToString={(o) => (o ? o.label : '')}
            initialSelectedItems={choices.filter((o) => selected.includes(o.value))}
            selectionFeedback="top-after-reopen"
            invalid={!!invalidText}
            invalidText={invalidText}
            onChange={({ selectedItems }) => onChange((selectedItems ?? []).map((o) => o.value))}
          />
        );
      }
      return (
        <ComboBox<PromptOption>
          id={id}
          titleText={labelOf(prompt)}
          placeholder="Choose one"
          items={choices}
          itemToString={(o) => (o ? o.label : '')}
          selectedItem={choices.find((o) => o.value === text) ?? null}
          invalid={!!invalidText}
          invalidText={invalidText}
          onChange={({ selectedItem }) => onChange(selectedItem?.value ?? '')}
        />
      );
    default:
      return (
        <TextInput
          id={id}
          labelText={labelOf(prompt)}
          value={text}
          inputMode={prompt.type === 'NUMBER' ? 'decimal' : undefined}
          invalid={!!invalidText}
          invalidText={invalidText}
          onChange={(e) => onChange(e.target.value)}
        />
      );
  }
};

interface ReportFormProps {
  report: ReportSummary;
}

/** The selected report's prompts (legacy JCRS input controls), format and Run. */
const ReportForm: FC<ReportFormProps> = ({ report }) => {
  const [values, setValues] = useState<Values>(() => initialValues(report));
  const [format, setFormat] = useState<ReportFormat>(report.formats[0] ?? 'PDF');
  const [options, setOptions] = useState<Record<string, PromptOption[]>>({});
  const [failure, setFailure] = useState<Error | null>(null);
  const [missing, setMissing] = useState<string[]>([]);
  const [running, setRunning] = useState(false);
  const titleRef = useRef<HTMLHeadingElement>(null);

  // Picking a report scrolls to the top (ReportsPage.select); move focus to the form too, so a
  // keyboard or screen reader user lands on the criteria rather than on the list below.
  useEffect(() => {
    titleRef.current?.focus({ preventScroll: true });
  }, [report]);

  useEffect(() => {
    let live = true;
    const withChoices = report.prompts.filter((p) => p.type === 'LIST' || p.type === 'OPERATOR');
    Promise.all(
      withChoices.map(async (p) => [p.name, await getPromptOptions(report.id, p.name)] as const),
    )
      .then((loaded) => {
        if (live) setOptions(Object.fromEntries(loaded));
      })
      .catch((e: unknown) => {
        if (live)
          setFailure(e instanceof Error ? e : new Error('The choices could not be loaded.'));
      });
    return () => {
      live = false;
    };
  }, [report]);

  const set = (name: string, value: PromptValue) => {
    setValues((v) => ({ ...v, [name]: value }));
    setMissing((m) => m.filter((n) => n !== name));
  };

  const clear = () => {
    setValues(initialValues(report));
    setMissing([]);
    setFailure(null);
  };

  const run = async () => {
    // Required prompts are checked here first, as JCRS did before running; the API checks again.
    const empty = report.prompts.filter((p) => p.required && !hasValue(values[p.name]));
    setMissing(empty.map((p) => p.name));
    if (empty.length > 0) return;
    setFailure(null);
    setRunning(true);
    try {
      const file = await runReport(report.id, format, values);
      triggerBrowserDownload(file.blob, file.filename);
    } catch (e) {
      setFailure(e instanceof Error ? e : new Error('The report could not be produced.'));
    } finally {
      setRunning(false);
    }
  };

  const invalidText = (p: ReportPrompt) =>
    missing.includes(p.name) ? `${p.label} is required.` : fieldError(failure, p.name);

  return (
    <section className="results-section" aria-labelledby="report-form-title">
      <div className="results-section__header">
        <h2 className="results-section__title" id="report-form-title" ref={titleRef} tabIndex={-1}>
          {report.title}
        </h2>
      </div>
      <RuleErrorNotification failure={failure} />
      {report.prompts.length > 0 ? (
        <div className="results-form-grid">
          {report.prompts.map((p) => (
            <PromptField
              key={p.name}
              reportId={report.id}
              prompt={p}
              value={values[p.name]}
              options={options[p.name]}
              invalidText={invalidText(p)}
              onChange={(v) => set(p.name, v)}
            />
          ))}
        </div>
      ) : (
        <p>This report has no parameters.</p>
      )}
      {report.formats.length > 1 && (
        <RadioButtonGroup
          legendText="Format"
          name={`report-${report.id}-format`}
          valueSelected={format}
          onChange={(v) => setFormat(v as ReportFormat)}
        >
          {report.formats.map((f) => (
            <RadioButton key={f} id={`report-${report.id}-format-${f}`} labelText={f} value={f} />
          ))}
        </RadioButtonGroup>
      )}
      <div className="results-form-actions">
        <Button kind="secondary" onClick={clear} disabled={running}>
          Clear
        </Button>
        <Button
          kind="primary"
          className="reports__run"
          onClick={() => void run()}
          disabled={running}
          aria-busy={running}
        >
          {running ? <InlineLoading description="Running…" /> : 'Run report'}
        </Button>
      </div>
    </section>
  );
};

/**
 * Reports (legacy menu Reports > JCRS Reports, docs/legacy/screens.md "R Reports and printables").
 * Legacy opened the JCRS folder `/JCRS/RESULTS/Reports`; the reports now run in the RESULTS API
 * (docs/reports.md). The list comes from the API's catalog; pick one, fill its prompts, run it and
 * the PDF or CSV downloads. `?report=<id>` selects one.
 */
const ReportsPage: FC = () => {
  const [reports, setReports] = useState<ReportSummary[] | null>(null);
  const [failure, setFailure] = useState<Error | null>(null);
  const [params, setParams] = useSearchParams();
  const selectedId = params.get('report');

  useEffect(() => {
    let live = true;
    getReports()
      .then((r) => {
        if (live) setReports(r);
      })
      .catch((e: unknown) => {
        if (live) {
          setReports([]);
          setFailure(e instanceof Error ? e : new Error('The report list could not be loaded.'));
        }
      });
    return () => {
      live = false;
    };
  }, []);

  const groups = useMemo(() => groupReports(reports ?? []), [reports]);
  const selected = reports?.find((r) => r.id === selectedId) ?? null;
  // The criteria form sits above the list, so picking a report (often far down the list)
  // scrolls back up to it.
  const select = (id: string) => {
    setParams({ report: id });
    const reduced = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    window.scrollTo({ top: 0, behavior: reduced ? 'auto' : 'smooth' });
  };

  return (
    <PageLayout title="Reports" subtitle="RESULTS reports (PDF) and extracts (CSV).">
      <RuleErrorNotification failure={failure} />
      {selected && <ReportForm key={selected.id} report={selected} />}
      <section className="results-section reports" aria-labelledby="reports-list">
        <div className="results-section__header">
          <h2 className="results-section__title" id="reports-list">
            Available Reports
          </h2>
        </div>
        {reports === null ? (
          <SkeletonText paragraph lineCount={4} />
        ) : reports.length === 0 ? (
          <NoRecords
            title="No reports available"
            body="No reports have been set up in RESULTS yet."
          />
        ) : (
          groups.map(([group, rows]) => (
            <div className="reports__group" key={group}>
              <h3 className="results-section__subtitle">{group}</h3>
              <div className="results-table-scroll">
                <Table size="md" aria-label={group}>
                  <TableHead>
                    <TableRow>
                      <TableHeader>Report</TableHeader>
                      <TableHeader>Format</TableHeader>
                    </TableRow>
                  </TableHead>
                  <TableBody>
                    {rows.map((r) => (
                      <TableRow key={r.id} isSelected={r.id === selectedId}>
                        <TableCell>
                          <Button kind="ghost" size="sm" onClick={() => select(r.id)}>
                            {r.title}
                          </Button>
                        </TableCell>
                        <TableCell>{r.formats.join(', ')}</TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </div>
            </div>
          ))
        )}
      </section>
    </PageLayout>
  );
};

export default ReportsPage;
