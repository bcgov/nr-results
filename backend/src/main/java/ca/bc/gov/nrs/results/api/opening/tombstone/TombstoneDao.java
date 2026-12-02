package ca.bc.gov.nrs.results.api.opening.tombstone;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of {@code RESULTS_TOMBSTONE} (D2: no PL/SQL), translated from
 * {@code nr-mof-db PACKAGE_BODIES/V9.00897__RESULTS_TOMBSTONE.sql}.
 *
 * <p>The dynamic statement keeps legacy's FROM lists and Oracle outer-join
 * syntax verbatim so the row semantics (and so the 0 / 1 / many count) are
 * identical; only the quoted literals became bind variables. Legacy inserted
 * the rows into the global temporary table {@code RESULTS_TOMBSTONE_TEMP} and
 * counted them; here at most two rows are fetched, which is all the count
 * decides (1 = found, 2 = too many). The temp table's column rounding of the
 * areas is applied by {@link AreaFormat}.
 *
 * <p>Areas are the legacy functions inlined as scalar subqueries:
 * {@code RESULTS_GET_EXHIBIT_A_AREA} (SUM, NULL when no row),
 * {@code GET_DISTURBANCE_AREA}, {@code RESULTS_OPENING.GET_NAR_AREA} and
 * {@code GET_FOREST_COVER_AREA} (NVL(SUM,0)).
 */
@Repository
public class TombstoneDao implements TombstoneCriteria.NrfChecks {

  private final NamedParameterJdbcTemplate jdbc;

  public TombstoneDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** One row legacy inserted into RESULTS_TOMBSTONE_TEMP (client columns only on a client search). */
  public record Row(
      Long adminDistrictNo,
      String openingStatusCode,
      String openingStatusDesc,
      String clientNumber,
      String clientLocnCode,
      String clientName,
      String openingNumber1,
      String openingNumber2,
      String openingNumber3,
      String openingNumber4,
      Long openingId,
      String licenseeOpeningId,
      String forestFileId,
      String cuttingPermitId,
      String timberMark,
      String cutBlockId,
      BigDecimal exhibitAArea,
      BigDecimal disturbanceGrossArea,
      BigDecimal narArea,
      BigDecimal forestCoverArea) {}

  /** The first CUT_BLOCK_OPEN_ADMIN row of the opening ({@code c_opening_tenure}, no ORDER BY in legacy). */
  public record Tenure(String openCategoryCode, String cutBlockId, String cuttingPermitId, String forestFileId) {}

  /** The display client ({@code c_client_final}). */
  public record DisplayClient(String clientNumber, String clientLocnCode) {}

  /** OPENING facts the shell needs beside the tombstone. */
  public record OpeningFacts(Long revisionCount, String openCategoryCode) {}

  record Query(String sql, MapSqlParameterSource params) {}

  private static final String SELECT_COMMON =
      ", LPAD(o.mapsheet_grid, 3) || o.mapsheet_letter AS opening_number_1"
          + ", LPAD(o.mapsheet_square, 3, '0') AS opening_number_2"
          + ", DECODE(o.mapsheet_quad, NULL, NULL, o.mapsheet_quad || '.' || o.mapsheet_sub_quad) AS opening_number_3"
          + ", LPAD(o.opening_number, 4) AS opening_number_4"
          + ", o.opening_id, o.licensee_opening_id"
          + ", cboa.forest_file_id, cboa.cutting_permit_id, cboa.timber_mark, cboa.cut_block_id"
          + ", (SELECT SUM(a.planned_gross_block_area) FROM the.cut_block_open_admin a"
          + "    WHERE a.opening_id = o.opening_id) AS exhibit_a_area"
          + ", (SELECT NVL(SUM(a.disturbance_gross_area), 0) FROM the.cut_block_open_admin a"
          + "    WHERE a.opening_id = o.opening_id) AS disturbance_gross_area"
          + ", (SELECT NVL(SUM(ssu.net_area), 0) FROM the.stocking_standard_unit ssu"
          + "    WHERE ssu.opening_id = o.opening_id) AS nar_area"
          + ", (SELECT NVL(SUM(fc.silv_polygon_area), 0) FROM the.forest_cover fc"
          + "    WHERE fc.opening_id = o.opening_id) AS forest_cover_area";

  /** GET lines 689-905: the dynamic SELECT (without the INSERT into the temp table). */
  static Query build(TombstoneCriteria.Resolved r) {
    MapSqlParameterSource p = new MapSqlParameterSource();
    StringBuilder where = new StringBuilder();
    if (r.openingId() != null) {
      // Lines 740-744: an opening id replaces the whole clause.
      where.append(" AND o.opening_id = :openingId AND cboa.opening_prime_licence_ind = 'Y'");
      p.addValue("openingId", r.openingId());
    } else {
      if (r.openingNumber1() != null) {
        where.append(" AND LPAD(o.mapsheet_grid, 3) = :grid AND o.mapsheet_letter = :letter");
        p.addValue("grid", substr(r.openingNumber1(), 1, 3)).addValue("letter", substr(r.openingNumber1(), 4, 1));
      }
      if (r.openingNumber2() != null) {
        where.append(" AND LPAD(o.mapsheet_square, 3, '0') = :square");
        p.addValue("square", r.openingNumber2());
      }
      if (r.openingNumber3() != null) {
        where.append(" AND o.mapsheet_quad = :quad AND o.mapsheet_sub_quad = :subQuad");
        p.addValue("quad", substr(r.openingNumber3(), 1, 1)).addValue("subQuad", substr(r.openingNumber3(), 3, 1));
      }
      if (r.openingNumber4() != null) {
        where.append(" AND TRIM(LPAD(o.opening_number, 4)) = :openingNumber");
        p.addValue("openingNumber", trim(r.openingNumber4()));
      }
      if (r.licenseeOpeningId() != null) {
        where.append(" AND o.licensee_opening_id = :licenseeOpeningId");
        p.addValue("licenseeOpeningId", r.licenseeOpeningId());
      }
      if (r.clientNumber() != null && r.clientSearch()) {
        where.append(" AND ffc.client_number = :clientNumber");
        p.addValue("clientNumber", r.clientNumber());
      }
      if (r.clientLocnCode() != null && r.clientSearch()) {
        where.append(" AND ffc.client_locn_code = :clientLocnCode");
        p.addValue("clientLocnCode", r.clientLocnCode());
      }
      if (r.timberMark() != null) {
        where.append(" AND cboa.timber_mark = :timberMark");
        p.addValue("timberMark", r.timberMark());
      }
      if (r.cutBlockId() != null) {
        where.append(" AND cboa.cut_block_id = :cutBlockId");
        p.addValue("cutBlockId", r.cutBlockId());
      }
      if (r.forestFileId() != null) {
        where.append(" AND cboa.forest_file_id = :forestFileId");
        p.addValue("forestFileId", r.forestFileId());
      }
      if (r.cuttingPermitId() != null) {
        where.append(" AND cboa.cutting_permit_id = :cuttingPermitId");
        p.addValue("cuttingPermitId", r.cuttingPermitId());
      }
      if (r.adminDistrictNo() != null) {
        where.append(" AND o.admin_district_no = :adminDistrictNo");
        p.addValue("adminDistrictNo", r.adminDistrictNo());
      }
    }
    String prime = r.cutBlockId() == null ? " AND cboa.opening_prime_licence_ind = 'Y'" : "";
    String sql;
    if (r.clientSearch()) {
      sql = "SELECT o.admin_district_no, o.opening_status_code, osc.description AS opening_status_desc"
          + ", ffc.client_number, ffc.client_locn_code, vcp.client_name"
          + SELECT_COMMON
          + " FROM the.opening o, the.cut_block_open_admin cboa, the.cut_block c, the.forest_file_client ffc"
          + ", the.v_client_public vcp, the.opening_status_code osc"
          + " WHERE 1 = 1" + where
          + " AND o.opening_id = cboa.opening_id"
          + " AND o.opening_status_code = osc.opening_status_code"
          + prime
          + " AND cboa.cb_skey(+) = c.cb_skey"
          + " AND ffc.forest_file_client_type_code = 'A'"
          + " AND c.forest_file_id(+) = ffc.forest_file_id"
          + " AND ffc.client_number = vcp.client_number(+)";
    } else {
      sql = "SELECT o.admin_district_no, o.opening_status_code, osc.description AS opening_status_desc"
          + ", NULL AS client_number, NULL AS client_locn_code, NULL AS client_name"
          + SELECT_COMMON
          + " FROM the.opening o, the.cut_block_open_admin cboa, the.opening_status_code osc"
          + " WHERE 1 = 1" + where
          + " AND o.opening_id = cboa.opening_id"
          + " AND o.opening_status_code = osc.opening_status_code"
          + prime;
    }
    // Only 0, 1 or "more than 1" matters (c_count).
    return new Query("SELECT * FROM (" + sql + ") WHERE ROWNUM <= 2", p);
  }

  /** The matching rows; at most two (legacy only distinguished 0, 1 and many). */
  public List<Row> find(TombstoneCriteria.Resolved r) {
    Query q = build(r);
    return jdbc.query(q.sql(), q.params(), TombstoneDao::row);
  }

  private static Row row(ResultSet rs, int i) throws SQLException {
    return new Row(
        toLong(rs.getBigDecimal("ADMIN_DISTRICT_NO")),
        rs.getString("OPENING_STATUS_CODE"),
        rs.getString("OPENING_STATUS_DESC"),
        rs.getString("CLIENT_NUMBER"),
        rs.getString("CLIENT_LOCN_CODE"),
        rs.getString("CLIENT_NAME"),
        rs.getString("OPENING_NUMBER_1"),
        rs.getString("OPENING_NUMBER_2"),
        rs.getString("OPENING_NUMBER_3"),
        rs.getString("OPENING_NUMBER_4"),
        toLong(rs.getBigDecimal("OPENING_ID")),
        rs.getString("LICENSEE_OPENING_ID"),
        rs.getString("FOREST_FILE_ID"),
        rs.getString("CUTTING_PERMIT_ID"),
        rs.getString("TIMBER_MARK"),
        rs.getString("CUT_BLOCK_ID"),
        rs.getBigDecimal("EXHIBIT_A_AREA"),
        rs.getBigDecimal("DISTURBANCE_GROSS_AREA"),
        rs.getBigDecimal("NAR_AREA"),
        rs.getBigDecimal("FOREST_COVER_AREA"));
  }

  // ---- view security facts (GET lines 369-471) ----

  /** {@code c_opening_tenure}: the first CBOA row of the opening, or null. */
  public Tenure firstTenure(long openingId) {
    List<Tenure> rows = jdbc.query(
        "SELECT o.open_category_code, cboa.cut_block_id, cboa.cutting_permit_id, cboa.forest_file_id"
            + " FROM the.opening o, the.cut_block_open_admin cboa"
            + " WHERE o.opening_id = :id AND o.opening_id = cboa.opening_id AND ROWNUM = 1",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new Tenure(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)));
    return rows.isEmpty() ? null : rows.get(0);
  }

  /** {@code c_bcts_org}: the first DISTINCT HARVEST_SALE.BCTS_ORG_UNIT of the licence, or null. */
  public Long bctsOrgUnit(String forestFileId) {
    List<Long> v = jdbc.queryForList(
        "SELECT bcts_org_unit FROM (SELECT DISTINCT s.bcts_org_unit FROM the.harvest_sale s"
            + " WHERE s.forest_file_id = :ff ORDER BY 1) WHERE ROWNUM = 1",
        new MapSqlParameterSource("ff", forestFileId), Long.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /** {@code c_dist_tenr_deflt}: the first DISTINCT DIST_TENR_DEFLT.CLIENT_NUMBER of the BCTS org unit, or null. */
  public String distTenrClient(long bctsOrgUnit) {
    List<String> v = jdbc.queryForList(
        "SELECT client_number FROM (SELECT DISTINCT td.client_number FROM the.dist_tenr_deflt td"
            + " WHERE td.admin_forest_dist = :org ORDER BY 1) WHERE ROWNUM = 1",
        new MapSqlParameterSource("org", bctsOrgUnit), String.class);
    return v.isEmpty() ? null : v.get(0);
  }

  /** {@code cur_viewable(UPPER(category), opening)}: OPEN_VIEWABLE_CATEGORY match count. */
  public int viewableCount(String categoryUpper, long openingId) {
    Integer n = jdbc.queryForObject(
        "SELECT COUNT(*) FROM the.opening o, the.open_viewable_category ovc"
            + " WHERE o.open_category_code = ovc.open_category_code"
            + "   AND o.opening_id = :id AND o.open_category_code = :cat"
            + "   AND ((o.opening_status_code = ovc.opening_status_code AND ovc.viewable_ind = 'Y')"
            + "     OR (ovc.opening_status_code IS NULL AND ovc.viewable_ind = 'Y'))",
        new MapSqlParameterSource("id", openingId).addValue("cat", categoryUpper), Integer.class);
    return n == null ? 0 : n;
  }

  /** {@code c_client_type_r} / {@code c_client_type_o}: block clients of that type on the prime CBOA. */
  public List<String> primeBlockClients(long openingId, String typeCode) {
    return jdbc.queryForList(
        "SELECT cbc.client_number FROM the.cut_block_client cbc, the.cut_block_open_admin cboa"
            + " WHERE cbc.cb_skey = cboa.cb_skey AND cbc.cut_block_client_type_code = :type"
            + "   AND cboa.opening_id = :id AND cboa.opening_prime_licence_ind = 'Y'",
        new MapSqlParameterSource("id", openingId).addValue("type", typeCode), String.class);
  }

  /** {@code c_client_type_a}: 'A' file clients of the prime licence. */
  public List<String> primeFileClientsA(long openingId) {
    return jdbc.queryForList(
        "SELECT ffc.client_number FROM the.forest_file_client ffc, the.cut_block_open_admin cboa"
            + " WHERE ffc.forest_file_id = cboa.forest_file_id AND ffc.forest_file_client_type_code = 'A'"
            + "   AND cboa.opening_id = :id AND cboa.opening_prime_licence_ind = 'Y'",
        new MapSqlParameterSource("id", openingId), String.class);
  }

  /**
   * {@code c_client_final}: R (responsibility) block client, else O (obligation),
   * else A (licensee) file client, of the prime CBOA. Legacy ordered by type
   * only; location and number are added as tie-breakers so the pick is stable.
   */
  public DisplayClient displayClient(long openingId) {
    List<DisplayClient> rows = jdbc.query(
        "SELECT client_number, client_locn_code FROM ("
            + " SELECT cbc.client_locn_code, cbc.client_number, '1' AS client_type"
            + "   FROM the.cut_block_client cbc, the.cut_block_open_admin cboa"
            + "  WHERE cbc.cb_skey = cboa.cb_skey AND cbc.cut_block_client_type_code = 'R'"
            + "    AND cboa.opening_id = :id AND cboa.opening_prime_licence_ind = 'Y'"
            + " UNION"
            + " SELECT cbc.client_locn_code, cbc.client_number, '2' AS client_type"
            + "   FROM the.cut_block_client cbc, the.cut_block_open_admin cboa"
            + "  WHERE cbc.cb_skey = cboa.cb_skey AND cbc.cut_block_client_type_code = 'O'"
            + "    AND cboa.opening_id = :id AND cboa.opening_prime_licence_ind = 'Y'"
            + " UNION"
            + " SELECT ffc.client_locn_code, ffc.client_number, '3' AS client_type"
            + "   FROM the.forest_file_client ffc, the.cut_block_open_admin cboa"
            + "  WHERE ffc.forest_file_id = cboa.forest_file_id AND ffc.forest_file_client_type_code = 'A'"
            + "    AND cboa.opening_id = :id AND cboa.opening_prime_licence_ind = 'Y')"
            + " ORDER BY client_type, client_locn_code, client_number",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new DisplayClient(rs.getString("CLIENT_NUMBER"), rs.getString("CLIENT_LOCN_CODE")));
    return rows.isEmpty() ? null : rows.get(0);
  }

  // ---- shell extras ----

  /** OPENING.REVISION_COUNT and RESULTS_GET_OPEN_CATEGORY, or null when the opening is gone. */
  public OpeningFacts openingFacts(long openingId) {
    List<OpeningFacts> rows = jdbc.query(
        "SELECT revision_count, open_category_code FROM the.opening WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId),
        (rs, i) -> new OpeningFacts(toLong(rs.getBigDecimal(1)), rs.getString(2)));
    return rows.isEmpty() ? null : rows.get(0);
  }

  /**
   * RESULTS_GET_OPENING_GROSS_AREA: the prime CBOA's opening_gross_area as
   * Oracle's implicit TO_CHAR wrote it; {@code "0"} when there is no prime row
   * (NO_DATA_FOUND). More than one prime row raised TOO_MANY_ROWS in legacy.
   */
  public BigDecimal[] primeOpeningGrossArea(long openingId) {
    List<BigDecimal> v = jdbc.query(
        "SELECT opening_gross_area FROM the.cut_block_open_admin"
            + " WHERE opening_id = :id AND opening_prime_licence_ind = 'Y'",
        new MapSqlParameterSource("id", openingId), (rs, i) -> rs.getBigDecimal(1));
    return v.toArray(new BigDecimal[0]);
  }

  // ---- GET_NRF_REASON cursors (lines 82-158), verbatim ----

  @Override
  public boolean openingIdExists(long openingId) {
    return exists("SELECT 1 FROM the.opening WHERE opening_id = :v", new MapSqlParameterSource("v", openingId));
  }

  @Override
  public boolean openingNumberExists(TombstoneCriteria.Resolved r) {
    return exists("SELECT 1 FROM the.opening WHERE mapsheet_grid = :grid AND mapsheet_letter = :letter"
            + " AND mapsheet_square = :square AND mapsheet_quad = :quad AND mapsheet_sub_quad = :subQuad"
            + " AND opening_number = :num",
        new MapSqlParameterSource("grid", substr(r.openingNumber1(), 1, 3))
            .addValue("letter", substr(r.openingNumber1(), 4, 1))
            .addValue("square", r.openingNumber2())
            .addValue("quad", substr(r.openingNumber3(), 1, 1))
            .addValue("subQuad", substr(r.openingNumber3(), 3, 1))
            .addValue("num", r.openingNumber4()));
  }

  @Override
  public boolean licenseeOpeningIdExists(String v) {
    return exists("SELECT 1 FROM the.opening WHERE licensee_opening_id = :v", new MapSqlParameterSource("v", v));
  }

  @Override
  public boolean clientNumberExists(String v) {
    return exists("SELECT 1 FROM the.forest_file_client ffc, the.cut_block_open_admin cboa, the.opening o"
        + " WHERE ffc.client_number = :v AND cboa.opening_prime_licence_ind = 'Y'"
        + " AND cboa.forest_file_id = ffc.forest_file_id(+) AND cboa.opening_id = o.opening_id",
        new MapSqlParameterSource("v", v));
  }

  @Override
  public boolean clientLocnCodeExists(String v) {
    return exists("SELECT 1 FROM the.forest_file_client ffc, the.cut_block_open_admin cboa, the.opening o"
        + " WHERE ffc.client_locn_code = :v AND cboa.opening_prime_licence_ind = 'Y'"
        + " AND cboa.forest_file_id = ffc.forest_file_id(+) AND cboa.opening_id = o.opening_id",
        new MapSqlParameterSource("v", v));
  }

  @Override
  public boolean timberMarkExists(String v) {
    return exists("SELECT 1 FROM the.hauling_authority ha, the.cut_block_open_admin cboa, the.opening o"
        + " WHERE ha.timber_mark = :v AND ha.timber_mark = cboa.timber_mark"
        + " AND cboa.opening_prime_licence_ind = 'Y' AND cboa.opening_id = o.opening_id",
        new MapSqlParameterSource("v", v));
  }

  @Override
  public boolean cutBlockIdExists(String v) {
    return exists("SELECT 1 FROM the.cut_block cb, the.cut_block_open_admin cboa, the.opening o"
        + " WHERE cb.cut_block_id = :v AND cb.cb_skey = cboa.cb_skey"
        + " AND cboa.opening_prime_licence_ind = 'Y' AND cboa.opening_id = o.opening_id",
        new MapSqlParameterSource("v", v));
  }

  @Override
  public boolean forestFileIdExists(String v) {
    return exists("SELECT 1 FROM the.prov_forest_use pfu, the.cut_block_open_admin cboa, the.opening o"
        + " WHERE pfu.forest_file_id = :v AND pfu.forest_file_id = cboa.forest_file_id"
        + " AND cboa.opening_prime_licence_ind = 'Y' AND cboa.opening_id = o.opening_id",
        new MapSqlParameterSource("v", v));
  }

  @Override
  public boolean cuttingPermitIdExists(String v) {
    return exists("SELECT 1 FROM the.cut_block_open_admin cboa, the.opening o"
        + " WHERE cboa.cutting_permit_id = :v AND cboa.opening_prime_licence_ind = 'Y'"
        + " AND cboa.opening_id = o.opening_id",
        new MapSqlParameterSource("v", v));
  }

  private boolean exists(String select, MapSqlParameterSource p) {
    Integer n = jdbc.queryForObject("SELECT CASE WHEN EXISTS (" + select + ") THEN 1 ELSE 0 END FROM dual", p,
        Integer.class);
    return n != null && n == 1;
  }

  /** Oracle SUBSTR(s, pos, len) with 1-based pos; NULL when out of range. */
  static String substr(String s, int pos, int len) {
    if (s == null || pos > s.length()) return null;
    String out = s.substring(pos - 1, Math.min(s.length(), pos - 1 + len));
    return out.isEmpty() ? null : out;
  }

  /** Oracle TRIM (spaces, both ends); the empty result is NULL. */
  static String trim(String s) {
    if (s == null) return null;
    int b = 0;
    int e = s.length();
    while (b < e && s.charAt(b) == ' ') b++;
    while (e > b && s.charAt(e - 1) == ' ') e--;
    return b == e ? null : s.substring(b, e);
  }

  private static Long toLong(BigDecimal d) {
    return d == null ? null : d.longValue();
  }
}
