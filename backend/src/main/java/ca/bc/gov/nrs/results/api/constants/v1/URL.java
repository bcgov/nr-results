package ca.bc.gov.nrs.results.api.constants.v1;

/** API path constants. One class per API version; every path sits under {@link #BASE_URL}. */
public final class URL {

  private URL() {}

  public static final String BASE_URL = "/api/v1/results";

  /** The caller's RESULTS user context (roles, ministry/licensee, org unit, client). */
  public static final String ME = "/me";

  /** A forest client's display name. */
  public static final String CLIENT_NAME = "/clients/{clientNumber}/name";

  /** A legacy code list by lookup code, e.g. /code-lists/results.lookup.baseCodes?filter=... */
  public static final String CODE_LIST = "/code-lists/{lookupCode:.+}";

  /** SIL56 Opening Tenure Search. */
  public static final String OPENING_SEARCH = "/opening-search";

  public static final String OPENING_SEARCH_DEFAULTS = "/opening-search/defaults";

  /** Every available lookup code. */
  public static final String CODE_LISTS = "/code-lists";

  /** Reports (in-process JasperReports, docs/reports.md): the catalog. */
  public static final String REPORTS = "/reports";

  /** Run one report (POST {format, parameters}) and download it. */
  public static final String REPORT = "/reports/{reportId}";

  /** The choices of one LIST / OPERATOR prompt of a report. */
  public static final String REPORT_PROMPT_OPTIONS = "/reports/{reportId}/prompts/{promptName}/options";
}
