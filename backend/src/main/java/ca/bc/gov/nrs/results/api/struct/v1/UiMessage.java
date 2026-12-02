package ca.bc.gov.nrs.results.api.struct.v1;

/**
 * A screen message legacy showed on success paths: a confirmation (INFO) or an
 * error that did not stop the request (ERROR, e.g. SIL21's "No records found.").
 */
public record UiMessage(Kind kind, String text) {

  public enum Kind { INFO, ERROR }

  public static UiMessage info(String text) {
    return new UiMessage(Kind.INFO, text);
  }

  public static UiMessage error(String text) {
    return new UiMessage(Kind.ERROR, text);
  }
}
