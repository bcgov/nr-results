package ca.bc.gov.nrs.results.api.xml.pipeline;

/**
 * One message about an opening in a submission, before rendering. Rendered by the submission infrastructure exactly
 * as legacy did (docs/legacy/esf-submissions.md §3.5, §5 "Fatal vs warning"):
 * <ul>
 *   <li>{@link #number} set: {@code RESULTS_XML_ERRORS.get_formatted_esf_message(n)} + {@link #suffix}
 *       ({@code '%helpURL:...errormessage_<n>.htm:[<n>]% ' || error_out_string || suffix}); text from the
 *       {@code results.esf.error.<n>} keys (see opening.forestcover.FcErrorText);</li>
 *   <li>{@link #key} set: {@code insert_errors(key, pkg)} (error number looked up by {@code error_in_string} = the key
 *       before the first {@code :}; the rest of the key after it, with {@code ', '} for {@code ','}, then the package
 *       name);</li>
 *   <li>otherwise {@link #literal} as-is (raw {@code insert_xml_errors} text, Java agent messages).</li>
 * </ul>
 *
 * @param kind which list legacy put it in; every kind is fatal for the opening (§3.1)
 */
public record XmlMessage(Kind kind, Integer number, String suffix, String key, String packageName, String literal) {

  /** Legacy error categories (§3.1). */
  public enum Kind {
    /** GML parse / geometry errors. */
    GML,
    /** {@code RESULTS_VAL_XML_SUBS_TEMP}: the *_VALIDATION packages. */
    VALIDATION,
    /** {@code RESULTS_PRO_XML_SUBS_TEMP}: accumulate and process errors, security failures. */
    PROCESSING
  }

  public static XmlMessage number(Kind kind, int number, String suffix) {
    return new XmlMessage(kind, number, suffix == null ? "" : suffix, null, null, null);
  }

  public static XmlMessage key(Kind kind, String key, String packageName) {
    return new XmlMessage(kind, null, null, key, packageName, null);
  }

  public static XmlMessage literal(Kind kind, String text) {
    return new XmlMessage(kind, null, null, null, null, text);
  }
}
