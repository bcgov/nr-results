package ca.bc.gov.nrs.results.api.opening.tenure;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The reads of {@code RESULTS_TENURE_VALIDATION}
 * (nr-mof-db {@code PROCEDURES/V7.02430__RESULTS_TENURE_VALIDATION.sql}),
 * {@code RESULTS_GET_TIMBER_MARK} ({@code FUNCTIONS/V10.01482}) and the
 * opening reads of {@code RESULTS_305_MULTI_TENURE}, verbatim.
 */
@Repository
public class TenureValidationDao {

  private final NamedParameterJdbcTemplate jdbc;

  public TenureValidationDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** The opening's district and category (305 ADD {@code c_open}, body 223-228); null when gone. */
  public record OpeningInfo(Long adminDistrictNo, String openCategoryCode) {}

  public OpeningInfo opening(long openingId) {
    List<OpeningInfo> r = jdbc.query("SELECT admin_district_no, open_category_code FROM the.opening"
            + " WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId), (rs, i) -> {
          BigDecimal d = rs.getBigDecimal(1);
          return new OpeningInfo(d == null ? null : d.longValue(), rs.getString(2));
        });
    return r.isEmpty() ? null : r.get(0);
  }

  /** {@code SELECT OPEN_CATEGORY_CODE INTO ... FROM OPENING} (305 REMOVE body 612-615); null when gone. */
  public String openCategory(long openingId) {
    OpeningInfo o = opening(openingId);
    return o == null ? null : o.openCategoryCode();
  }

  /**
   * Tenure required for the category (validation lines 75-85): {@code SELECT 1 INTO}
   * an effective {@code OPEN_CATEGORY_SITE_PLAN_CODE} row. TOO_MANY_ROWS was not
   * handled, so more than one row fails.
   */
  public boolean tenureRequired(String openCategoryCode) {
    Integer n = jdbc.queryForObject("SELECT COUNT(1) FROM the.open_category_site_plan_code"
            + " WHERE open_category_site_plan_code = :cat AND SYSDATE BETWEEN effective_date AND expiry_date",
        new MapSqlParameterSource("cat", openCategoryCode), Integer.class);
    int c = n == null ? 0 : n;
    if (c > 1) throw new IncorrectResultSizeDataAccessException(1, c);
    return c == 1;
  }

  /** 305 REMOVE (body 619-622): category rows, no effective-date filter. */
  public int siteplanCategoryCount(String openCategoryCode) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.open_category_site_plan_code"
            + " WHERE open_category_site_plan_code = :cat",
        new MapSqlParameterSource("cat", openCategoryCode), Integer.class);
    return n == null ? 0 : n;
  }

  /** Validation {@code c_cp} (lines 53-64): {ff, cp, tm} of CBOA rows, in fetch order (first row used). */
  public List<String[]> cboaByPermit(TenureValues t) {
    return jdbc.query("SELECT forest_file_id, cutting_permit_id, timber_mark FROM the.cut_block_open_admin"
            + " WHERE ((forest_file_id = :ff AND cutting_permit_id = NVL(:cp, ' ')"
            + " AND (timber_mark = :tm OR :tm IS NULL))"
            + " OR (timber_mark = :tm AND (forest_file_id = :ff OR :ff IS NULL)"
            + " AND (cutting_permit_id = NVL(:cp, ' ') OR :cp IS NULL)))"
            + " ORDER BY cut_block_open_admin_id",
        CboaDao.tenureParams(t), (rs, i) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3)});
  }

  /** Validation lines 114-117: {@code COUNT(1) FROM prov_forest_use WHERE forest_file_id = :ff}. */
  public int licenceCount(String forestFileId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(1) FROM the.prov_forest_use WHERE forest_file_id = :ff",
        new MapSqlParameterSource("ff", forestFileId), Integer.class);
    return n == null ? 0 : n;
  }

  /**
   * {@code RESULTS_GET_TIMBER_MARK(ff, cp)}: {@code SELECT DISTINCT timber_mark INTO}
   * from CBOA; no row gives NULL; more than one distinct mark raised
   * TOO_MANY_ROWS (unhandled), which fails here too.
   */
  public String timberMarkOf(String forestFileId, String cuttingPermitId) {
    List<String> r = jdbc.query("SELECT DISTINCT timber_mark FROM the.cut_block_open_admin"
            + " WHERE forest_file_id = :ff AND cutting_permit_id = NVL(:cp, ' ')",
        new MapSqlParameterSource("ff", forestFileId).addValue("cp", cuttingPermitId), (rs, i) -> rs.getString(1));
    if (r.size() > 1) throw new IncorrectResultSizeDataAccessException(1, r.size());
    return r.isEmpty() ? null : r.get(0);
  }

  /**
   * Validation lines 141-149: {@code SELECT timber_mark INTO ... FROM hauling_authority};
   * NO_DATA_FOUND is the caller's {@code badMark}, TOO_MANY_ROWS was unhandled.
   */
  public List<String> haulingAuthorityMarks(String timberMark) {
    List<String> r = jdbc.query("SELECT timber_mark FROM the.hauling_authority WHERE timber_mark = :tm",
        new MapSqlParameterSource("tm", timberMark), (rs, i) -> rs.getString(1));
    if (r.size() > 1) throw new IncorrectResultSizeDataAccessException(1, r.size());
    return r;
  }

  /** Validation {@code c_mark_org} (lines 66-71): the first harvesting authority district of the mark, or null. */
  public Long markDistrict(String timberMark) {
    List<BigDecimal> r = jdbc.query("SELECT ha.forest_district FROM the.harvesting_authority ha,"
            + " the.harvesting_hauling_xref hax WHERE ha.hva_skey = hax.hva_skey AND hax.timber_mark = :tm"
            + " ORDER BY ha.hva_skey",
        new MapSqlParameterSource("tm", timberMark), (rs, i) -> rs.getBigDecimal(1));
    return r.isEmpty() || r.get(0) == null ? null : r.get(0).longValue();
  }

  /** 302 EDIT_TENURE: the tenure (plain equality, NULL never matches) linked to any opening. */
  public int tenureOnAnyOpeningCount(TenureValues t) {
    Integer n = jdbc.queryForObject("SELECT COUNT(1) FROM the.cut_block_open_admin"
            + " WHERE forest_file_id = :ff AND cutting_permit_id = :cp AND cut_block_id = :cb"
            + " AND timber_mark = :tm AND opening_id IS NOT NULL",
        CboaDao.tenureParams(t), Integer.class);
    return n == null ? 0 : n;
  }
}
