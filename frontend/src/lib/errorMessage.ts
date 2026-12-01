/**
 * User-facing error sanitisation.
 *
 * Backend/API failures can carry raw technical text — Oracle errors
 * (ORA-…), SQL, Java stack traces, Spring's default error JSON, etc. None
 * of that should ever reach a toast or an inline error message. These
 * helpers gate what the UI is allowed to show: short, clean sentences pass
 * through (e.g. a validation message like "Summary of changes is
 * required."), anything technical is swapped for a friendly fallback.
 */

/** Default friendly message when we can't show the original safely. */
export const GENERIC_ERROR_MESSAGE = 'Please try again later.';

// Markers that identify a string as raw/technical rather than a message
// meant for a human.
const TECHNICAL_MARKERS: readonly RegExp[] = [
  /ORA-\d/i, // Oracle error codes
  /\bSQL(?:State|Exception|Data|Syntax)?\b/i,
  /\bException\b/,
  /\bat [\w$.]+\([\w.]+:\d+\)/, // Java stack frame: at pkg.Class(File.java:12)
  /\bat (?:ca\.bc|org\.springframework|java\.|jakarta\.|oracle\.|io\.undertow)/,
  /value larger than specified precision/i,
  /nested exception|Caused by:/i,
  /\bBEGIN\b[\s\S]*\bEND\b/i, // PL/SQL call block
  /"(?:timestamp|status|error|path|trace)"\s*:/, // Spring default error JSON
  /server_http_/,
  /JdbcTemplate|Undertow|Servlet|DataIntegrityViolation|DataAccess/i,
  // Spring request-plumbing phrases — technical, never meant for a user.
  /malformed json/i,
  /json parse error/i,
  /required request (?:body|parameter)/i,
  /failed to read (?:request|http message)/i,
  /HttpMessage(?:NotReadable|NotWritable|Conversion)/i,
  /MethodArgument(?:NotValid|TypeMismatch)/i,
  /could not (?:read|parse|resolve)/i,
];

/** Longest line a human-readable message has; anything longer is a dump. */
const MAX_LINE_LENGTH = 240;

/**
 * True when `text` looks like a raw/technical error dump rather than a
 * human-readable message: a technical marker, or a line too long to be a message.
 */
export function isTechnicalError(text: string): boolean {
  const t = text.trim();
  if (!t) return false;
  if (TECHNICAL_MARKERS.some((re) => re.test(t))) return true;
  // Judged line by line (as nr-fta): a list of legacy rule messages, one per line, is meant for a
  // person; a stack trace or serialized body shows up as one over-long line or a marker above.
  return t.split(/\r\n|\r|\n/).some((line) => line.trim().length > MAX_LINE_LENGTH);
}

/**
 * Convert any caught value (Error, string, unknown) into a message that
 * is safe to show a user. Clean short messages are returned as-is;
 * empty/technical input yields `fallback`.
 */
export function safeErrorMessage(input: unknown, fallback: string = GENERIC_ERROR_MESSAGE): string {
  const raw =
    typeof input === 'string'
      ? input
      : input instanceof Error
        ? input.message
        : input == null
          ? ''
          : String(input);
  const t = raw.trim();
  if (!t || isTechnicalError(t)) return fallback;
  return t;
}
