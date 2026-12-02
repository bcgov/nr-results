import { apiFetch } from '@/services/apiFetch';
import { toRuleFailure } from '@/lib/ruleErrors';

/**
 * Reports run in the RESULTS API (in-process JasperReports, docs/reports.md), replacing the
 * legacy JCRS folder. The catalog comes from the API; each report's prompts are its legacy input
 * controls.
 */

export type ReportFormat = 'PDF' | 'CSV';
type PromptType = 'TEXT' | 'NUMBER' | 'DATE' | 'BOOLEAN' | 'LIST' | 'OPERATOR';

export interface ReportPrompt {
  name: string;
  label: string;
  type: PromptType;
  multi: boolean;
  required: boolean;
  /** Legacy input-control default; a comma list for a multi LIST. */
  defaultValue?: string | null;
}

export interface ReportSummary {
  id: string;
  title: string;
  group: string;
  formats: ReportFormat[];
  legacyLocation?: string | null;
  prompts: ReportPrompt[];
}

export interface PromptOption {
  value: string;
  label: string;
}

/** A prompt value as sent: text, or a list for a multi LIST. */
export type PromptValue = string | string[];

export interface ReportDownload {
  blob: Blob;
  filename: string;
}

const BASE = '/v1/results/reports';

let catalog: Promise<ReportSummary[]> | null = null;

/** The reports the caller may run. Cached for the session; a failure is not cached. */
export function getReports(): Promise<ReportSummary[]> {
  if (!catalog) {
    catalog = (async () => {
      const res = await apiFetch(BASE);
      if (!res.ok) throw await toRuleFailure(res, 'The report list could not be loaded.');
      return (await res.json()) as ReportSummary[];
    })();
    catalog.catch(() => {
      catalog = null;
    });
  }
  return catalog;
}

/** Whether the catalog holds `reportId` (false when the catalog can't be read). */
export async function hasReport(reportId: string): Promise<boolean> {
  try {
    return (await getReports()).some((r) => r.id.toUpperCase() === reportId.toUpperCase());
  } catch {
    return false;
  }
}

/** The choices of a LIST or OPERATOR prompt. */
export async function getPromptOptions(reportId: string, prompt: string): Promise<PromptOption[]> {
  const res = await apiFetch(
    `${BASE}/${encodeURIComponent(reportId)}/prompts/${encodeURIComponent(prompt)}/options`,
  );
  if (!res.ok) throw await toRuleFailure(res, 'The choices could not be loaded.');
  return (await res.json()) as PromptOption[];
}

/** `attachment; filename="RDD001.csv"` → `RDD001.csv`. */
export function filenameFrom(disposition: string | null, fallback: string): string {
  const m = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(disposition ?? '');
  return m ? decodeURIComponent(m[1].trim()) : fallback;
}

/** Reads a report file response (or its error) into a download. */
export async function toDownload(res: Response, fallbackName: string): Promise<ReportDownload> {
  if (!res.ok) throw await toRuleFailure(res, 'The report could not be produced.');
  return {
    blob: await res.blob(),
    filename: filenameFrom(res.headers.get('Content-Disposition'), fallbackName),
  };
}

/** Runs a report; prompt errors come back as rule failures (field = prompt name). */
export async function runReport(
  reportId: string,
  format: ReportFormat,
  parameters: Record<string, PromptValue>,
): Promise<ReportDownload> {
  const res = await apiFetch(`${BASE}/${encodeURIComponent(reportId)}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', 'Accept': '*/*' },
    body: JSON.stringify({ format, parameters }),
  });
  return toDownload(res, `${reportId}.${format.toLowerCase()}`);
}
