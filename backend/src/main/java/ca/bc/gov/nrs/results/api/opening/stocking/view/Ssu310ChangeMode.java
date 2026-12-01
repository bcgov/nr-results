package ca.bc.gov.nrs.results.api.opening.stocking.view;

/**
 * The four RESULTS310 "No Approval Required" buttons that open RESULTS311, with the audit code
 * legacy put in {@code bucket.p_311_audit_mode_value} ({@code results310StockingStds.jsp:288-320},
 * {@code Results310StockingStdsAction.java:182-195}) and the 311 route mode the new app uses.
 */
public enum Ssu310ChangeMode {
  /** "Approved Variation" (audit VAR). */
  VARIATION("VAR", "Approved Variation", "variation"),
  /** "Site Plan Amendment" (audit SPA). The button's enable check used "Minor Amendment". */
  SITE_PLAN("SPA", "Site Plan Amendment", "siteplan"),
  /** "Correction" (audit COR). */
  CORRECTION("COR", "Correction", "correction"),
  /** "Minor Amendment" (audit MIN); 311 silently upgrades it to SPA when the SU has a regime. */
  MINOR("MIN", "Minor Amendment", "minor");

  private final String auditCode;
  private final String label;
  private final String routeMode;

  Ssu310ChangeMode(String auditCode, String label, String routeMode) {
    this.auditCode = auditCode;
    this.label = label;
    this.routeMode = routeMode;
  }

  /** {@code p_311_audit_mode_value}. */
  public String auditCode() {
    return auditCode;
  }

  /** The button label (WebADE action {@code RESULTS310STOCKINGSTDSACTION/<label>}). */
  public String label() {
    return label;
  }

  /** The {@code mode} query value of the 311 route ({@code edit?suId=&mode=}). */
  public String routeMode() {
    return routeMode;
  }
}
