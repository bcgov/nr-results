package ca.bc.gov.nrs.results.api.opening.add;

import ca.bc.gov.nrs.results.api.opening.inquiry.OpeningMapsheet;
import ca.bc.gov.nrs.results.api.opening.tenure.TenureValues;
import ca.bc.gov.nrs.results.api.opening.write.AuditColumns;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The 302-only table SQL of {@code RESULTS_302_ADD_OPENING} (body V9.00798): the
 * EDIT_TENURE "already on an opening" count, the Exhibit A area cursor, the
 * planning-status count, {@code O_SEQ} and the OPENING insert. Tenure validation and
 * the CBOA link are the shared ports in {@code opening.tenure}.
 */
@Repository
public class AddOpeningDao {

  private final NamedParameterJdbcTemplate jdbc;

  public AddOpeningDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  private static MapSqlParameterSource p(TenureValues t) {
    return new MapSqlParameterSource("ff", t.forestFileId()).addValue("cp", t.cuttingPermitId())
        .addValue("cb", t.cutBlockId()).addValue("tm", t.timberMark());
  }

  /** {@code RESULTS_OPENING.GET_OPENING_ID_FROM_MAPSHEET}: the first opening with the six values, or null. */
  public Long openingIdFromMapsheet(OpeningMapsheet.Parsed m) {
    List<Long> ids = jdbc.queryForList("SELECT opening_id FROM the.opening WHERE mapsheet_grid = :grid"
            + " AND mapsheet_letter = :letter AND mapsheet_square = :square AND mapsheet_quad = :quad"
            + " AND mapsheet_sub_quad = :subQuad AND opening_number = :num",
        new MapSqlParameterSource("grid", m.grid()).addValue("letter", m.letter()).addValue("square", m.square())
            .addValue("quad", m.quad()).addValue("subQuad", m.subQuad()).addValue("num", m.number()),
        Long.class);
    return ids.isEmpty() ? null : ids.get(0);
  }

  /** SAVE {@code c_exhibit_a}: planned gross block area of the first exactly-matching CBOA row, or null. */
  public BigDecimal plannedGrossBlockArea(TenureValues t) {
    List<BigDecimal> r = jdbc.queryForList("SELECT planned_gross_block_area FROM the.cut_block_open_admin"
        + " WHERE forest_file_id = :ff AND cutting_permit_id = :cp AND cut_block_id = :cb AND timber_mark = :tm"
        + " AND ROWNUM = 1", p(t), BigDecimal.class);
    return r.isEmpty() ? null : r.get(0);
  }

  /**
   * SAVE planning-status rule on the raw inputs: the block's FTA status is pending
   * (PD, PL, PE, PP); with a CP it must match exactly, without one {@code NVL(cp,' ') = ' '}.
   */
  public boolean blockInPlanning(String forestFileId, String cuttingPermitId, String cutBlockId) {
    String cp = cuttingPermitId != null ? " AND cboa.cutting_permit_id = :cp"
        : " AND NVL(cboa.cutting_permit_id, ' ') = ' '";
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.cut_block_open_admin cboa, the.cut_block cb"
            + " WHERE cb.cb_skey = cboa.cb_skey AND cboa.cut_block_id = :cb AND cboa.forest_file_id = :ff" + cp
            + " AND cb.block_status_st IN ('PD', 'PL', 'PE', 'PP')",
        new MapSqlParameterSource("ff", forestFileId).addValue("cp", cuttingPermitId).addValue("cb", cutBlockId),
        Integer.class);
    return n != null && n != 0;
  }

  /** {@code SELECT o_seq.NEXTVAL INTO p_opening_id FROM dual}. */
  public long nextOpeningId() {
    Long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.o_seq.NEXTVAL FROM dual", Long.class);
    if (id == null) throw new IllegalStateException("O_SEQ returned no value");
    return id;
  }

  /** The OPENING values SAVE inserts. */
  public record NewOpening(long openingId, long adminDistrictNo, OpeningMapsheet.Parsed mapsheet,
      String openingLocnName, String openCategoryCode, BigDecimal maxAllowPermntAccessPct, String prevStandTypeCode,
      String prevTreeSpp1Code, String prevTreeSpp2Code, String ageClassCode, String prevHeightClassCode,
      String prevStockingClassCode, BigDecimal prevSiteIndex, String prevSiteIndexSourceCode, LocalDate approveDate) {}

  /**
   * SAVE's {@code INSERT INTO opening}: org unit = geo district = admin district, status APP,
   * {@code app_ent_by_userid} and the audit columns = the user, {@code amendment_ind = 'N'}, revision 1.
   */
  public void insertOpening(NewOpening o, UserContext user) {
    jdbc.update("INSERT INTO the.opening (opening_id, org_unit_no, geo_district_no, admin_district_no,"
            + " mapsheet_grid, mapsheet_letter, mapsheet_square, mapsheet_quad, mapsheet_sub_quad, opening_number,"
            + " opening_locn_name, open_category_code, opening_status_code, max_allow_permnt_access_pct,"
            + " prev_stocking_status_code, prev_tree_spp1_code, prev_tree_spp2_code, prev_age_class_code,"
            + " prev_height_class_code, prev_stocking_class_code, prev_site_index, prev_site_index_source_code,"
            + " app_ent_by_userid, approve_date, amendment_ind, " + AuditColumns.INSERT_COLUMNS + ")"
            + " VALUES (:id, :district, :district, :district, :grid, :letter, :square, :quad, :subQuad, :num,"
            + " :locn, :cat, 'APP', :maxPct, :stand, :spp1, :spp2, :age, :height, :stocking, :siteIndex,"
            + " :siteSource, :appUser, :approveDate, 'N', " + AuditColumns.INSERT_VALUES + ")",
        AuditColumns.forInsert(user).addValue("id", o.openingId()).addValue("district", o.adminDistrictNo())
            .addValue("grid", o.mapsheet().grid()).addValue("letter", o.mapsheet().letter())
            .addValue("square", o.mapsheet().square()).addValue("quad", o.mapsheet().quad())
            .addValue("subQuad", o.mapsheet().subQuad()).addValue("num", o.mapsheet().number())
            .addValue("locn", o.openingLocnName()).addValue("cat", o.openCategoryCode())
            .addValue("maxPct", o.maxAllowPermntAccessPct()).addValue("stand", o.prevStandTypeCode())
            .addValue("spp1", o.prevTreeSpp1Code()).addValue("spp2", o.prevTreeSpp2Code())
            .addValue("age", o.ageClassCode()).addValue("height", o.prevHeightClassCode())
            .addValue("stocking", o.prevStockingClassCode()).addValue("siteIndex", o.prevSiteIndex())
            .addValue("siteSource", o.prevSiteIndexSourceCode()).addValue("appUser", user.userId())
            .addValue("approveDate", o.approveDate()));
  }

  /** The OPENING row (audit "after" image). */
  public Map<String, Object> openingRow(long openingId) {
    List<Map<String, Object>> r = jdbc.queryForList("SELECT * FROM the.opening WHERE opening_id = :id",
        new MapSqlParameterSource("id", openingId));
    return r.isEmpty() ? null : r.get(0);
  }
}
