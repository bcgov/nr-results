package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import java.util.Locale;

/**
 * The RESULTS311 audit mode ({@code ResultsBucket.p_311_audit_mode_value}), set by the RESULTS310 "no approval"
 * buttons (docs/legacy/business-rules-java.md §4.3/§4.4; screens.md S310 note 2): Correction ({@code COR}),
 * Approved Variation ({@code VAR}), Minor Amendment ({@code MIN}) and Site Plan Amendment ({@code SPA}).
 * The slug is the frontend route's {@code ?mode=}; the title is {@code Results311AppVarForm.getPageTitle}.
 */
public enum Su311Mode {
  COR("correction", "Correction"),
  VAR("variation", "Approved Variation"),
  MIN("minor", "Minor Amendment"),
  SPA("siteplan", "Site Plan Amendment");

  private final String slug;
  private final String title;

  Su311Mode(String slug, String title) {
    this.slug = slug;
    this.title = title;
  }

  public String slug() {
    return slug;
  }

  /** {@code getPageTitle()}: "Correction", "Approved Variation", "Minor Amendment", "Site Plan Amendment". */
  public String title() {
    return title;
  }

  /** The mode by its audit code or route slug (case-insensitive); null when neither. */
  public static Su311Mode of(String value) {
    if (value == null) return null;
    String v = value.trim();
    for (Su311Mode m : values()) {
      if (m.name().equalsIgnoreCase(v) || m.slug.equals(v.toLowerCase(Locale.ROOT))) return m;
    }
    return null;
  }

  /**
   * {@code Results311AppVarAction.handleGet} (:655-665): a Minor Amendment of an SU that has a standards regime
   * is a FRPA 197 rollover that already happened, so the mode silently becomes Site Plan Amendment.
   */
  public Su311Mode upgradedFor(String standardsRegimeId) {
    return this == MIN && standardsRegimeId != null && !standardsRegimeId.isEmpty() ? SPA : this;
  }
}
