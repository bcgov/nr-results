package ca.bc.gov.nrs.results.api.opening.forestcover;

/**
 * One row the forest cover validation wrote to {@code RESULTS_VAL_XML_SUBS_TEMP}:
 * {@code INSERT_XML_ERRORS(p_error, p_error_string, p_error_message)} (body V9.00862 lines 45-80). The stored text is
 * {@code get_formatted_esf_message(number) || suffix}, or the literal {@code message} when {@code number = 0}.
 * {@link FcErrorText} renders it for the online screens and (phase 9) for ESF.
 *
 * @param number  the {@code RESULTS_ERROR_REFERENCE} id, or 0 for a literal message
 * @param suffix  {@code p_error_string} (NULL appends nothing, as Oracle {@code ||} did)
 * @param literal {@code p_error_message} when {@code number = 0}
 */
public record FcError(int number, String suffix, String literal) {

  public static FcError of(int number, String suffix) {
    return new FcError(number, suffix, null);
  }

  public static FcError literal(String message) {
    return new FcError(0, null, message);
  }
}
