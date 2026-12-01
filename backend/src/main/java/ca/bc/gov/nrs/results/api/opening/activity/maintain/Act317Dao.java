package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The table SQL of RESULTS317 that the activities core does not cover: {@code RESULTS_317_MNT_ACT_RSLTS} GET's
 * plant stock cursor and comment indicator, SAVE's org unit lookup and plant stock delete, the OPENING update of
 * SAVE / REMOVE, and {@code RESULTS_PLANTING_RSLT} (nr-mof-db {@code PACKAGE_BODIES/V9.00812} and {@code V9.00874}).
 */
@Component
public class Act317Dao {

  /** {@code SIL_GET_SPAR_REQUEST_ID(request_skey, item_id)} (FUNCTIONS/V10.01686) inlined. */
  static final String SPAR_REQUEST_ID = "(SELECT DECODE(r2.request_type_code, 'SRQ',"
      + " TO_CHAR(r2.sowing_year) || o2.org_unit_code || LPAD(TO_CHAR(r2.request_sequence), 4, '0'),"
      + " r2.request_type_code || TO_CHAR(r2.request_year) || LPAD(TO_CHAR(r2.request_sequence), 4, '0')"
      + " || ri2.item_id) FROM the.spar_request r2, the.request_item ri2, the.org_unit o2"
      + " WHERE ri2.request_skey = pr.request_skey AND ri2.item_id = pr.item_id"
      + " AND r2.request_skey = ri2.request_skey AND r2.org_unit_no = o2.org_unit_no(+) AND ROWNUM = 1)";

  /**
   * GET plant stock (V9.00812 171-215): rows of the ATU's current results indicator, inner join on the species
   * code table, outer join on the SPAR request. Legacy had no ORDER BY; ordered by sequence here (stable display).
   */
  static final String STOCK = "SELECT pr.plant_rslt_seq_no, pr.silv_tree_species_code,"
      + " stsc.description silv_tree_species_desc, pr.number_planted, pr.planted_no_beyond_xfer_limit,"
      + " pr.climate_based_seed_xfer_ind, pr.bid_price_per_tree, pr.seedlot_number, pr.veg_lot_id,"
      + " " + SPAR_REQUEST_ID + " spar_request_id,"
      + " r.seedling_container_code, r.seedling_stock_age_code, r.seedling_stock_type_code"
      + " FROM the.planting_rslt pr, the.silv_tree_species_code stsc, the.spar_request r"
      + " WHERE pr.activity_treatment_unit_id = :id AND pr.results_ind = :ind"
      + " AND pr.silv_tree_species_code = stsc.silv_tree_species_code AND r.request_skey(+) = pr.request_skey"
      + " ORDER BY pr.plant_rslt_seq_no";

  /** GET c_cmt: any ACTIVITY_TU_COMMENT_LINK row. */
  static final String COMMENT_LINKS =
      "SELECT COUNT(1) FROM the.activity_tu_comment_link WHERE activity_treatment_unit_id = :id";

  static final String ORG_UNIT_CODE = "SELECT org_unit_code FROM the.org_unit WHERE org_unit_no = :no";

  /** SAVE c_pl: the actual plant stock total before any change. */
  static final String ACTUAL_PLANTED = "SELECT SUM(number_planted) FROM the.planting_rslt"
      + " WHERE activity_treatment_unit_id = :id AND results_ind = 'Y'";

  static final String STOCK_ROWS = "SELECT * FROM the.planting_rslt WHERE activity_treatment_unit_id = :id"
      + " AND results_ind = :ind ORDER BY plant_rslt_seq_no";
  static final String DELETE_STOCK =
      "DELETE FROM the.planting_rslt WHERE activity_treatment_unit_id = :id AND results_ind = :ind";
  static final String ALL_STOCK_ROWS = "SELECT * FROM the.planting_rslt WHERE activity_treatment_unit_id = :id"
      + " ORDER BY results_ind, plant_rslt_seq_no";
  static final String DELETE_ALL_STOCK = "DELETE FROM the.planting_rslt WHERE activity_treatment_unit_id = :id";

  /** SAVE / REMOVE: no revision check; 0 rows is {@code record.modified} (no arguments, legacy). */
  static final String TOUCH_OPENING = "UPDATE the.opening SET update_timestamp = SYSDATE, update_userid = :user,"
      + " revision_count = revision_count + 1 WHERE opening_id = :id";

  // RESULTS_PLANTING_RSLT
  static final String OPENING_OF_ATU =
      "SELECT opening_id FROM the.activity_treatment_unit WHERE activity_treatment_unit_id = :id";
  /** {@code RESULTS_STANDARDS.get_nar}. */
  static final String NAR = "SELECT SUM(net_area) FROM the.stocking_standard_unit WHERE opening_id = :id";
  /** c_lot (UNION: first row in UNION order). */
  static final String LOT = "SELECT lot_number, species FROM (SELECT seedlot_number lot_number,"
      + " vegetation_code species FROM the.seedlot WHERE seedlot_number = :seedlot UNION"
      + " SELECT veg_lot_id lot_number, vegetation_code species FROM the.veg_lot WHERE veg_lot_id = :veg)";
  /** c_rqst (first row, no ORDER BY). */
  static final String REQUEST = "SELECT NVL(s.vegetation_code, v.vegetation_code) species, i.request_skey,"
      + " i.item_id, s.seedlot_number, v.veg_lot_id"
      + " FROM the.spar_request r, the.org_unit o, the.request_item i, the.request_seedlot rs, the.seedlot s,"
      + " the.request_veglot rv, the.veg_lot v"
      + " WHERE r.sowing_year = :year AND o.org_unit_code = :org AND r.request_sequence = :seq"
      + " AND i.item_id = :item AND o.org_unit_no = r.org_unit_no AND i.request_skey = r.request_skey"
      + " AND rs.request_skey(+) = i.request_skey AND rs.item_id(+) = i.item_id"
      + " AND s.seedlot_number(+) = rs.seedlot_number AND rv.request_skey(+) = i.request_skey"
      + " AND rv.item_id(+) = i.item_id AND v.veg_lot_id(+) = rv.veg_lot_id";
  static final String NEXT_SEQ = "SELECT NVL(MAX(plant_rslt_seq_no), 0) + 1 FROM the.planting_rslt"
      + " WHERE activity_treatment_unit_id = :id AND results_ind = :ind";
  static final String INSERT_STOCK = "INSERT INTO the.planting_rslt (activity_treatment_unit_id, results_ind,"
      + " plant_rslt_seq_no, silv_tree_species_code, number_planted, planted_no_beyond_xfer_limit,"
      + " climate_based_seed_xfer_ind, bid_price_per_tree, seedlot_number, veg_lot_id, request_skey, item_id,"
      + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count) VALUES (:id, :ind, :seq,"
      + " :species, :planted, :beyond, :cbst, :bid, :seedlot, :veg, :skey, :item, :user, SYSDATE, :user, SYSDATE, 1)";
  static final String STOCK_ROW = "SELECT * FROM the.planting_rslt WHERE activity_treatment_unit_id = :id"
      + " AND results_ind = :ind AND plant_rslt_seq_no = :seq";

  /** A SPAR sowing request item ({@code c_rqst}). */
  public record Request(String species, Long requestSkey, String itemId, String seedlotNumber, String vegLotId) {}

  /** A seedlot or vegetative lot ({@code c_lot}). */
  public record Lot(String lotNumber, String species) {}

  /** The values {@code RESULTS_PLANTING_RSLT.add} inserts. */
  public record NewStock(long atuId, String resultsInd, String species, BigDecimal numberPlanted,
      BigDecimal beyondLimit, String cbst, BigDecimal bidPrice, String seedlot, String vegLot, Long requestSkey,
      String itemId) {}

  private final NamedParameterJdbcTemplate jdbc;

  public Act317Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Map<String, Object>> stock(long atuId, String resultsInd) {
    return jdbc.queryForList(STOCK, new MapSqlParameterSource("id", atuId).addValue("ind", resultsInd));
  }

  public boolean hasCommentLinks(long atuId) {
    List<Long> v = jdbc.queryForList(COMMENT_LINKS, new MapSqlParameterSource("id", atuId), Long.class);
    return !v.isEmpty() && v.get(0) != null && v.get(0) > 0;
  }

  public String orgUnitCode(long orgUnitNo) {
    return first(jdbc.queryForList(ORG_UNIT_CODE, new MapSqlParameterSource("no", orgUnitNo), String.class));
  }

  public BigDecimal actualPlanted(long atuId) {
    return first(jdbc.queryForList(ACTUAL_PLANTED, new MapSqlParameterSource("id", atuId), BigDecimal.class));
  }

  /** The deleted rows (for the audit), then the delete. */
  public List<Map<String, Object>> deleteStock(long atuId, String resultsInd) {
    MapSqlParameterSource p = new MapSqlParameterSource("id", atuId).addValue("ind", resultsInd);
    List<Map<String, Object>> rows = jdbc.queryForList(STOCK_ROWS, p);
    jdbc.update(DELETE_STOCK, p);
    return rows;
  }

  public List<Map<String, Object>> deleteAllStock(long atuId) {
    MapSqlParameterSource p = new MapSqlParameterSource("id", atuId);
    List<Map<String, Object>> rows = jdbc.queryForList(ALL_STOCK_ROWS, p);
    jdbc.update(DELETE_ALL_STOCK, p);
    return rows;
  }

  public int touchOpening(long openingId, String userId) {
    return jdbc.update(TOUCH_OPENING, new MapSqlParameterSource("id", openingId).addValue("user", userId));
  }

  public Long openingOfAtu(long atuId) {
    List<Long> v = jdbc.queryForList(OPENING_OF_ATU, new MapSqlParameterSource("id", atuId), Long.class);
    return first(v);
  }

  public BigDecimal nar(long openingId) {
    return first(jdbc.queryForList(NAR, new MapSqlParameterSource("id", openingId), BigDecimal.class));
  }

  public Lot lot(String seedlot, String vegLot) {
    List<Map<String, Object>> rows = jdbc.queryForList(LOT,
        new MapSqlParameterSource("seedlot", seedlot).addValue("veg", vegLot));
    if (rows.isEmpty()) return null;
    Map<String, Object> r = rows.get(0);
    return new Lot(str(r.get("LOT_NUMBER")), str(r.get("SPECIES")));
  }

  public Request request(BigDecimal year, String org, BigDecimal seq, String item) {
    List<Map<String, Object>> rows = jdbc.queryForList(REQUEST, new MapSqlParameterSource("year", year)
        .addValue("org", org).addValue("seq", seq).addValue("item", item));
    if (rows.isEmpty()) return null;
    Map<String, Object> r = rows.get(0);
    Object skey = r.get("REQUEST_SKEY");
    return new Request(str(r.get("SPECIES")), skey == null ? null : ((Number) skey).longValue(),
        str(r.get("ITEM_ID")), str(r.get("SEEDLOT_NUMBER")), str(r.get("VEG_LOT_ID")));
  }

  /** {@code RESULTS_PLANTING_RSLT.add}: seq = MAX+1 for the ATU and indicator; returns the inserted row. */
  public Map<String, Object> insertStock(NewStock s, String userId) {
    MapSqlParameterSource k = new MapSqlParameterSource("id", s.atuId()).addValue("ind", s.resultsInd());
    List<Long> next = jdbc.queryForList(NEXT_SEQ, k, Long.class);
    long seq = next.isEmpty() || next.get(0) == null ? 1L : next.get(0);
    jdbc.update(INSERT_STOCK, new MapSqlParameterSource("id", s.atuId()).addValue("ind", s.resultsInd())
        .addValue("seq", seq).addValue("species", s.species()).addValue("planted", s.numberPlanted())
        .addValue("beyond", s.beyondLimit()).addValue("cbst", s.cbst()).addValue("bid", s.bidPrice())
        .addValue("seedlot", s.seedlot()).addValue("veg", s.vegLot()).addValue("skey", s.requestSkey())
        .addValue("item", s.itemId()).addValue("user", userId));
    List<Map<String, Object>> row = jdbc.queryForList(STOCK_ROW, k.addValue("seq", seq));
    return row.isEmpty() ? null : row.get(0);
  }

  private static String str(Object o) {
    return o == null ? null : o.toString();
  }

  private static <T> T first(List<T> l) {
    return l == null || l.isEmpty() ? null : l.get(0);
  }
}
