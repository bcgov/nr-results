package ca.bc.gov.nrs.results.api.xml.pipeline;

import java.util.Optional;
import org.w3c.dom.Element;

/**
 * Reads the GML geometry of a submitted feature (legacy {@code GMLGeometryExtractor} / {@code ExtentOfExtractor},
 * docs/legacy/esf-submissions.md §2.5, and {@code RESULTS_SPATIAL_UTIL.validate_and_fix_geometry}). Implemented by
 * the submission infrastructure (phase 9); used by every area that stores geometry.
 */
public interface XmlGeometryReader {

  /**
   * The geometry of {@code feature} (its GML child as the schema places it), or empty when the feature has none.
   * Invalid geometry adds the legacy GML/validation message (with {@code prefix}, e.g. "Opening", "Standards Unit
   * A") to {@code w} and returns empty.
   */
  Optional<XmlGeometryValue> read(Element feature, String prefix, XmlOpeningWork w);
}
