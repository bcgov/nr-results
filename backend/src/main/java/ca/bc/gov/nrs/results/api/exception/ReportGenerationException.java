package ca.bc.gov.nrs.results.api.exception;

/**
 * Thrown when JasperReports fails to compile, fill, or export a
 * report. {@link RestExceptionHandler} maps this to HTTP 500 with a
 * generic message; the cause is logged.
 */
public class ReportGenerationException extends RuntimeException {
  public ReportGenerationException(String message) {
    super(message);
  }

  public ReportGenerationException(String message, Throwable cause) {
    super(message, cause);
  }
}
