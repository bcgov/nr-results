package ca.bc.gov.nrs.results.api.xml.pipeline;

/**
 * A geometry from the submission, parsed, validated and reprojected the way legacy's GML extractors did
 * (docs/legacy/esf-submissions.md §2.5), held as WKT so it never needs an Oracle type in Java. Write it with
 * {@link #SQL} as the column value, binding {@code wkt} and {@code srid} (e.g. {@code :geomWkt} / {@code :geomSrid}).
 *
 * @param wkt  well-known text
 * @param srid the Oracle SRID legacy stored (BC Albers)
 */
public record XmlGeometryValue(String wkt, int srid) {

  /** Column expression for an INSERT/UPDATE: replace {@code WKT} and {@code SRID} with your bind names. */
  public static final String SQL = "SDO_GEOMETRY(TO_CLOB(:WKT), :SRID)";

  /** {@link #SQL} with the given bind names. */
  public static String sql(String wktParam, String sridParam) {
    return SQL.replace(":WKT", ":" + wktParam).replace(":SRID", ":" + sridParam);
  }
}
