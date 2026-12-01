package ca.bc.gov.nrs.results.api.xml;

import java.sql.SQLException;
import java.util.List;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.ParseException;
import org.locationtech.jts.io.WKTReader;
import org.locationtech.jts.operation.valid.IsValidOp;
import org.locationtech.jts.operation.valid.TopologyValidationError;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Legacy {@code RESULTS_SPATIAL_UTIL.validate_and_fix_geometry} (docs/legacy/esf-submissions.md §2.5): "validate the
 * geometry and attempt to fix common problems (duplicate points, self intersections due to spikes created by
 * tolerance)"; the fixed geometry replaces the submitted one; on failure {@code format_error} maps the Oracle error.
 *
 * <p>Legacy delegated to {@code MOF_SPATIAL_VALIDATION.VALIDATE_AND_FIX(geom, C_BCALBERS_SDO_TOLERANCE)}, an external
 * package that is in no repo (Q8). This port uses Oracle Spatial's own repair and validation at the legacy tolerance
 * (0.0005 m, the commented-out local constant and {@code clean_gaps}): {@code SDO_UTIL.RECTIFY_GEOMETRY} then
 * {@code SDO_GEOM.VALIDATE_GEOMETRY_WITH_CONTEXT}. <b>SQL unverified against Oracle.</b> With
 * {@code results.xml.spatial.db-fix-enabled=false} (no database) JTS validity is used instead and nothing is fixed.
 *
 * <p>A spatial error (ORA-13xxx) is a validation message; any other database error is thrown (a recoverable
 * infrastructure error: the whole file is retried).
 */
@Repository
public class XmlSpatialFixDao {

  /** Legacy tolerance in metres. */
  static final double TOLERANCE = 0.0005;

  private static final String SQL = "SELECT SDO_UTIL.TO_WKTGEOMETRY(g) AS wkt,"
      + " SDO_GEOM.VALIDATE_GEOMETRY_WITH_CONTEXT(g, :tol) AS v"
      + " FROM (SELECT SDO_UTIL.RECTIFY_GEOMETRY(SDO_GEOMETRY(TO_CLOB(:wkt), :srid), :tol) AS g FROM dual)";

  private final NamedParameterJdbcTemplate jdbc;
  private final boolean dbFix;

  public XmlSpatialFixDao(NamedParameterJdbcTemplate jdbc,
      @Value("${results.xml.spatial.db-fix-enabled:true}") boolean dbFix) {
    this.jdbc = jdbc;
    this.dbFix = dbFix;
  }

  /**
   * The fixed geometry, or the error text as {@code format_error} produced it.
   *
   * @param wkt   fixed WKT (null on error)
   * @param error {@code format_error} text (null when valid)
   */
  public record Fix(String wkt, String error) {}

  public Fix validateAndFix(String wkt, int oracleSrid) {
    if (!dbFix) return jts(wkt);
    try {
      List<Fix> rows = jdbc.query(SQL, new MapSqlParameterSource("wkt", wkt).addValue("srid", oracleSrid)
          .addValue("tol", TOLERANCE), (rs, i) -> {
            String v = rs.getString("v");
            if (v != null && !"TRUE".equalsIgnoreCase(v.trim())) {
              return new Fix(null, formatError(v.startsWith("ORA-") ? v : "ORA-" + v));
            }
            return new Fix(rs.getString("wkt"), null);
          });
      return rows.isEmpty() ? new Fix(wkt, null) : rows.get(0);
    } catch (DataAccessException e) {
      SQLException sql = sqlCause(e);
      if (sql != null && sql.getErrorCode() >= 13000 && sql.getErrorCode() <= 13999) {
        String m = sql.getMessage() == null ? "" : sql.getMessage().trim();
        return new Fix(null, formatError(m));
      }
      throw e;
    }
  }

  /** No database: JTS validity, no repair. */
  static Fix jts(String wkt) {
    try {
      Geometry g = new WKTReader().read(wkt);
      TopologyValidationError err = new IsValidOp(g).getValidationError();
      return err == null ? new Fix(wkt, null) : new Fix(null, err.toString());
    } catch (ParseException e) {
      return new Fix(null, e.getMessage());
    }
  }

  /**
   * {@code RESULTS_SPATIAL_UTIL.format_error} (prod dump lines 187-229): the 5 characters after "ORA-" are matched
   * against the common codes; the mapped text is followed by the rest of the input from its 10th character.
   */
  static String formatError(String in) {
    String code = in.length() >= 9 ? in.substring(4, 9) : "";
    String mapped = switch (code) {
      case "13022" -> "ORA-13367: Polygon crosses itself.";
      case "13023" -> "ORA-13023: Interior element intracts with exterior element.";
      case "13349" -> "ORA-13349: Polygon boundary crosses itself.";
      case "13350" -> "ORA-13350: Two or more rings of a complex polygon touch.";
      case "13351" -> "ORA-13351: Two or more rings of a complex polygon overlap.";
      case "13366" -> "ORA-13366: Invalid combination of interior/exterior rings.";
      case "13367" -> "ORA-13367: Wrong orientation for interior/exterior rings";
      case "13356" -> "ORA-13356: Duplicate points detected.";
      default -> in;
    };
    return mapped + (in.length() > 9 ? in.substring(9) : "");
  }

  private static SQLException sqlCause(Throwable t) {
    for (Throwable c = t; c != null; c = c.getCause()) {
      if (c instanceof SQLException s) return s;
    }
    return null;
  }
}
