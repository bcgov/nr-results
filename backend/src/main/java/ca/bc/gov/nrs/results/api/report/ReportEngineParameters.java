package ca.bc.gov.nrs.results.api.report;

import java.util.Set;

/**
 * Parameters the engine sets on every fill (docs/reports.md "Engine-supplied parameters"). A JRXML
 * declares only the ones it uses; a prompt may never have one of these names, so a request can't
 * set them.
 */
public final class ReportEngineParameters {

  private ReportEngineParameters() {}

  /** Directory (with trailing separator) holding the report's compiled subreports and the {@code _shared} ones. */
  public static final String SUBREPORT_DIR = "SUBREPORT_DIR";
  /** {@code .jasper}. Use as {@code $P{SUBREPORT_DIR} + "RSLTRPT_HEADER" + $P{SUBREPORT_EXT}}. */
  public static final String SUBREPORT_EXT = "SUBREPORT_EXT";
  /** Directory (with trailing separator) holding {@code _images}: {@code $P{IMAGE_DIR} + "BC_Govt_Logo.png"}. */
  public static final String IMAGE_DIR = "IMAGE_DIR";
  /**
   * The caller's legacy user id, {@code IDIR\JSMITH} / {@code BCEID\x} (what the JCRS
   * {@code $P{LoggedInUser}.getUsername()} gave, and what RESULTS writes to audit columns).
   */
  public static final String P_USER_ID = "P_USER_ID";
  /** {@code java.util.Collection<String>} of the caller's forest client numbers; empty for a ministry user. */
  public static final String P_USER_CLIENTS = "P_USER_CLIENTS";
  /** {@code Boolean}: legacy {@code isMinistryUser}. */
  public static final String P_IS_MINISTRY = "P_IS_MINISTRY";
  /** MapView base URL (legacy {@code CRS_GET_MAPVIEW_URL('1','RESULTSRPT')}); "" when unknown. */
  public static final String P_MAPVIEW_URL = "P_MAPVIEW_URL";
  /**
   * {@code java.util.function.BiFunction<String, String, java.awt.Image>}: the live map of an opening,
   * {@code $P{P_MAP_RENDERER}.apply(openingId, kind)} ({@code map.ReportMapRenderer}); null when no
   * renderer is configured. Set only for reports that declare it (docs/reports.md "WP1 notes").
   */
  public static final String P_MAP_RENDERER = "P_MAP_RENDERER";

  public static final Set<String> ALL = Set.of(SUBREPORT_DIR, SUBREPORT_EXT, IMAGE_DIR, P_USER_ID,
      P_USER_CLIENTS, P_IS_MINISTRY, P_MAPVIEW_URL, P_MAP_RENDERER);

  /** Engine names and JasperReports' own built-in parameters ({@code REPORT_*} etc.). */
  public static boolean isReserved(String name) {
    return ALL.contains(name) || name.startsWith("REPORT_") || name.startsWith("JASPER_")
        || name.equals("IS_IGNORE_PAGINATION") || name.equals("SORT_FIELDS") || name.equals("FILTER");
  }
}
