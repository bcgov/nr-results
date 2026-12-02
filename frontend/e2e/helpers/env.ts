/**
 * Optional inputs for the signed-in smoke and write projects. Every id is
 * optional: when unset, the specs discover a value through the UI (search,
 * then take the first row) or skip the part that needs it. See e2e/README.md.
 */
const opt = (name: string): string | undefined => {
  const v = process.env[name]?.trim();
  return v ? v : undefined;
};

/** YYYY-MM-DD, `days` days from today (negative = past). */
export const isoDate = (days = 0): string => {
  const d = new Date();
  d.setDate(d.getDate() + days);
  return d.toISOString().slice(0, 10);
};

export const E2E = {
  /** Opening for the opening shell, tabs, maps and opening-id searches. Discovered via SIL56 when unset. */
  openingId: opt('E2E_OPENING_ID'),
  /** Opening discovery: Disturbance date "from" for the SIL56 search (default: two years ago). */
  discoveryFrom: opt('E2E_DISCOVERY_FROM') ?? isoDate(-730),
  /** SIL21 Client Search: a client number that exists (zero rows is an error on SIL21). */
  clientNumber: opt('E2E_CLIENT_NUMBER') ?? '00001271',
  /** SIL52 BGC search zone. */
  bgcZone: opt('E2E_BGC_ZONE') ?? 'IDF',
  /** RESULTS501/505: a standards regime to open directly (else the first Details row of a search). */
  standardsId: opt('E2E_STANDARDS_ID'),
  /** RESULTS520/525: a project to search for and open (else Org Unit + status defaults). */
  projectId: opt('E2E_PROJECT_ID'),
  /** RESULTS205 from the inbox: a submitted standards regime id (else the first inbox Standards row). */
  inboxStandardsId: opt('E2E_INBOX_STANDARDS_ID'),
  /** RESULTS210: an amalgamation id (else the first inbox Amalgamate row). */
  amalgamationId: opt('E2E_AMALGAMATION_ID'),
  /** XML submission detail to open directly (else the first row of the list). */
  xmlSubmissionId: opt('E2E_XML_SUBMISSION_ID'),

  /** Opt-in write project gate. */
  allowWrites: process.env.E2E_ALLOW_WRITES === 'true',
  /** Designated test opening the write project may add/delete a comment and attachment on. Never discovered. */
  writeOpeningId: opt('E2E_WRITE_OPENING_ID'),
  /** Comment type for the comment write flow (default: first type offered other than STOCKING). */
  commentType: opt('E2E_COMMENT_TYPE'),
  /** Path to a valid RESULTS XML file for the validation-only upload. */
  xmlFile: opt('E2E_XML_FILE'),
} as const;
