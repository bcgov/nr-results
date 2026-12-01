import { safeErrorMessage } from '@/lib/errorMessage';

/** One legacy business-rule message from the API (backend ApiRuleError). */
export interface RuleError {
  key: string;
  severity: 'ERROR' | 'WARNING' | 'MESSAGE';
  field?: string;
  message: string;
}

/** A failed request: the summary message plus any legacy rule messages. */
export class ApiRuleFailure extends Error {
  readonly rules: RuleError[];
  readonly status: number;

  constructor(message: string, rules: RuleError[], status: number) {
    super(message);
    this.rules = rules;
    this.status = status;
  }

  /** The first message for a field, for inline `invalidText`. */
  forField(field: string): string | undefined {
    return this.rules.find((r) => r.field === field)?.message;
  }
}

/** Reads an error response into an ApiRuleFailure (422 carries the legacy rule messages). */
export async function toRuleFailure(res: Response, fallback: string): Promise<ApiRuleFailure> {
  let message = '';
  let rules: RuleError[] = [];
  try {
    const body = (await res.json()) as { message?: string; subErrors?: Partial<RuleError>[] };
    message = body.message ?? '';
    rules = (body.subErrors ?? [])
      .filter((s): s is RuleError => typeof s.message === 'string' && typeof s.key === 'string')
      .map((s) => ({ ...s, message: safeErrorMessage(s.message) }));
  } catch {
    // not JSON
  }
  return new ApiRuleFailure(safeErrorMessage(message, fallback), rules, res.status);
}
