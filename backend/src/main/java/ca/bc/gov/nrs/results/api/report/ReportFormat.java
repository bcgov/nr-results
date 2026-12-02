package ca.bc.gov.nrs.results.api.report;

import java.util.Locale;

/** Output formats a report can be run in (legacy JCRS offered PDF/HTML or CSV; HTML is not carried over). */
public enum ReportFormat {
  PDF("application/pdf", "pdf"),
  CSV("text/csv", "csv");

  private final String mediaType;
  private final String extension;

  ReportFormat(String mediaType, String extension) {
    this.mediaType = mediaType;
    this.extension = extension;
  }

  public String mediaType() {
    return mediaType;
  }

  public String extension() {
    return extension;
  }

  /** {@code "pdf"} / {@code "CSV"} (any case); null for blank or unknown. */
  public static ReportFormat parse(String value) {
    if (value == null || value.isBlank()) return null;
    try {
      return valueOf(value.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }
}
