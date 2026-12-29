/**
 * Pure helpers mapping between the 4-part legacy Opening number tuple
 * (`openingNumber1..4`, see backend `OpeningNumber.java`) and the modernized
 * 6-field UI representation (`openingNumber` + 5-part `Mapsheet key`).
 */

/** Standard two- and three-digit BCGS/NTS mapsheet grids accepted by `OpeningNumber.java`. */
export const MAPSHEET_GRIDS = [
  '82',
  '83',
  '92',
  '93',
  '94',
  '102',
  '103',
  '104',
  '105',
  '114',
] as const;

/** Standard mapsheet letters accepted by `OpeningNumber.java` (`A`–`P`, `W`). */
export const MAPSHEET_LETTERS = [
  'A',
  'B',
  'C',
  'D',
  'E',
  'F',
  'G',
  'H',
  'I',
  'J',
  'K',
  'L',
  'M',
  'N',
  'O',
  'P',
  'W',
] as const;

/** Standard mapsheet quadrant / sub-quadrant digits (`0`–`4`). */
export const MAPSHEET_QUADS = ['0', '1', '2', '3', '4'] as const;

/** Legacy 4-part opening number shape used by the API and forms. */
export interface OpeningNumberParts {
  openingNumber1: string;
  openingNumber2: string;
  openingNumber3: string;
  openingNumber4: string;
}

/** Modernized 5-part Mapsheet key + Opening number UI state. */
export interface MapsheetKeyParts {
  grid: string;
  letter: string;
  square: string;
  quad: string;
  subquad: string;
  openingNumber: string;
}

function parseOpeningNumber1(raw: string): { grid: string; letter: string } {
  const trimmed = raw.trim();
  if (!trimmed) return { grid: '', letter: '' };

  if (/^\d+$/.test(trimmed)) {
    return { grid: trimmed, letter: '' };
  }
  if (/^[A-Za-z]$/.test(trimmed)) {
    return { grid: '', letter: trimmed.toUpperCase() };
  }

  const standard = trimmed.match(/^(\d{2,3})([A-Za-z])$/);
  if (standard) {
    return { grid: standard[1], letter: standard[2].toUpperCase() };
  }

  const trailingLetter = trimmed.match(/^(.+?)([A-Za-z])$/);
  if (trailingLetter) {
    return { grid: trailingLetter[1], letter: trailingLetter[2] };
  }

  return { grid: trimmed, letter: '' };
}

function parseOpeningNumber3(raw: string): { quad: string; subquad: string } {
  const trimmed = raw.trim();
  if (!trimmed) return { quad: '', subquad: '' };

  const dot = trimmed.indexOf('.');
  if (dot >= 0) {
    return {
      quad: trimmed.slice(0, dot),
      subquad: trimmed.slice(dot + 1),
    };
  }

  return { quad: trimmed, subquad: '' };
}

/**
 * Parses legacy `openingNumber1..4` into UI fields without mutating the source object.
 * Leading-space padding on `openingNumber1` (e.g. `" 82A"`) and `openingNumber4` (e.g. `"  12"`)
 * is stripped for display while preserving typed trailing/internal spaces in `openingNumber`.
 */
export function parseOpeningNumberParts(parts: OpeningNumberParts): MapsheetKeyParts {
  const { grid, letter } = parseOpeningNumber1(parts.openingNumber1 ?? '');
  const { quad, subquad } = parseOpeningNumber3(parts.openingNumber3 ?? '');
  return {
    grid,
    letter,
    square: parts.openingNumber2 ?? '',
    quad,
    subquad,
    openingNumber: (parts.openingNumber4 ?? '').trimStart(),
  };
}

/**
 * Recomposes UI fields back into `openingNumber1..4`.
 * When `previous` is passed, unchanged logical groups preserve their original padding
 * (e.g. `" 82A"` or `"  12"`) so unchanged loaded openings stay non-dirty.
 */
export function composeOpeningNumberParts(
  next: MapsheetKeyParts,
  previous?: OpeningNumberParts,
): OpeningNumberParts {
  const prevParsed = previous ? parseOpeningNumberParts(previous) : null;

  const part1 =
    previous && prevParsed && next.grid === prevParsed.grid && next.letter === prevParsed.letter
      ? previous.openingNumber1
      : next.grid || next.letter
        ? `${next.grid}${next.letter}`
        : '';

  const part2 =
    previous && prevParsed && next.square === prevParsed.square
      ? previous.openingNumber2
      : next.square;

  const part3 =
    previous && prevParsed && next.quad === prevParsed.quad && next.subquad === prevParsed.subquad
      ? previous.openingNumber3
      : next.quad || next.subquad
        ? `${next.quad}.${next.subquad}`
        : '';

  const part4 =
    previous && prevParsed && next.openingNumber === prevParsed.openingNumber
      ? previous.openingNumber4
      : next.openingNumber;

  return {
    openingNumber1: part1,
    openingNumber2: part2,
    openingNumber3: part3,
    openingNumber4: part4,
  };
}

/**
 * Includes an unexpected/legacy non-empty value at the top of the option list so
 * loaded openings never blank out or lose their current value.
 */
export function optionsWithCurrent(standard: readonly string[], current: string): string[] {
  if (!current || standard.includes(current)) {
    return [...standard];
  }
  return [current, ...standard];
}
