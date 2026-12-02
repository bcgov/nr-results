package ca.bc.gov.nrs.results.api.xml.opening;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import ca.bc.gov.nrs.results.api.security.OpeningAccessDao;
import ca.bc.gov.nrs.results.api.security.OpeningAccessRules;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.AmalgTemp;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.OpeningTemp;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.TenureTemp;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlSubmissionContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * {@code RESULTS_OPENING_VALIDATION} up to the standards (PROD ROV; docs/legacy/esf-submissions.md §7 D.0-D.6):
 * {@code opening_spatial_only} (D.1 S1), {@code VALIDATE_OPENING} with {@code CHECK_LICENSEE} (D.2-D.4),
 * {@code VALIDATE_AMALG} (D.5) and {@code VALIDATE_TENURE} (D.6). Every rule writes a validation message
 * ({@code insert_xml_errors2(n, suffix)}); all of them run and every message is fatal. A {@code WHEN OTHERS} in a
 * procedure writes its literal and ends that procedure only; VALIDATE_AMALG has no handler, so its exception ends
 * OPENING_VALIDATION (tenure, standards and milestones are skipped).
 */
@Component
class XmlOpeningValidator {

  static final String ACTIVE_CODE = "SELECT COUNT(*) FROM the.%1$s WHERE %1$s = :code"
      + " AND effective_date <= SYSDATE AND expiry_date >= SYSDATE";
  /** {@code RESULTS_IS_CATEGORY_VIEWABLE}. */
  static final String CATEGORY_VIEWABLE = "SELECT COUNT(*) FROM the.open_viewable_category"
      + " WHERE open_category_code = :code AND opening_status_code IS NULL";
  /** {@code results_opening.is_site_plan}: at least one SU and one SU with a regime. */
  static final String SITE_PLAN = "SELECT COUNT(1) su_count, COUNT(standards_regime_id) regime_count"
      + " FROM the.stocking_standard_unit WHERE opening_id = :id";
  static final String OPENING_STATUS = "SELECT opening_status_code FROM the.opening WHERE opening_id = :id";
  /** {@code get_opening_id_from_mapsheet} (RESULTS_OPENING 652-681): exact equality, first row. */
  static final String OPENING_BY_MAPSHEET = "SELECT opening_id FROM the.opening WHERE mapsheet_grid = :grid"
      + " AND mapsheet_letter = :letter AND mapsheet_square = :square AND mapsheet_quad = :quad"
      + " AND mapsheet_sub_quad = :subQuad AND opening_number = :number";
  static final String SITE_PLAN_CATEGORY = "SELECT COUNT('X') FROM the.open_category_site_plan_code"
      + " WHERE open_category_site_plan_code = :code";
  /** The Exhibit A sum over the submitted tenure UNION the opening's tenure (ROV exhibit_a). */
  static final String EXHIBIT_A = "SELECT SUM(planned_gross_block_area) FROM the.cut_block_open_admin"
      + " WHERE (forest_file_id, cutting_permit_id, cut_block_id) IN (SELECT forest_file_id, cutting_permit_id,"
      + " cut_block_id FROM the.cut_block_open_admin WHERE opening_id = :id%s)";
  /** VALIDATE_OPENING {@code get_timber_cur} (last row wins). */
  static final String CUT_BLOCK_MARKS = "SELECT timber_mark FROM the.cut_block WHERE forest_file_id = :licence"
      + " AND cutting_permit_id = :cp";
  /** VALIDATE_OPENING {@code get_licence_cur} (last row wins). */
  static final String CUT_BLOCK_LICENCES = "SELECT forest_file_id, cutting_permit_id FROM the.cut_block"
      + " WHERE timber_mark = :mark AND cut_block_id = :block";

  // CHECK_LICENSEE (ROV 113-245).
  static final String PRIVATE_MARK = "SELECT COUNT(*) FROM the.prov_forest_use pfu, the.private_mark_type_code pmtc"
      + " WHERE pfu.forest_file_id = :licence AND pfu.file_type_code = pmtc.private_mark_type_code";
  static final String FILE_TYPE = "SELECT file_type_code FROM the.prov_forest_use WHERE forest_file_id = :licence";
  static final String LICENSEE_COUNT = "SELECT COUNT('X') FROM (SELECT DISTINCT cb.cut_block_id, cb.cutting_permit_id,"
      + " cb.cb_skey, ffc.forest_file_id, ffc.client_number FROM the.forest_file_client ffc, the.cut_block cb"
      + " WHERE ffc.forest_file_id = cb.forest_file_id AND ffc.forest_file_client_type_code = 'A'"
      + " UNION SELECT DISTINCT cb.cut_block_id, cb.cutting_permit_id, cb.cb_skey, cb.forest_file_id, cbc.client_number"
      + " FROM the.cut_block_client cbc, the.cut_block cb WHERE cbc.cb_skey = cb.cb_skey"
      + " AND (cbc.cut_block_client_type_code = 'O' OR cbc.cut_block_client_type_code = 'R'))"
      + " WHERE forest_file_id = :licence AND client_number = :client AND cut_block_id LIKE NVL(:block, '%')"
      + " AND (NVL(cutting_permit_id, :cp) IS NOT NULL OR UPPER(cutting_permit_id) LIKE NVL(UPPER(:cp), '%'))"
      + " AND cb_skey IS NOT NULL";
  /** {@code Sil_Get_Sb_Fund_Ind} (external SIL function, not in the repos): HARVEST_SALE.SB_FUND_IND of the file. */
  static final String SB_FUND = "SELECT sb_fund_ind FROM the.harvest_sale WHERE forest_file_id = :licence";

  // VALIDATE_AMALG (ROV 966-1092).
  static final String AMALG_OPENING = "SELECT opening_status_code, admin_district_no FROM the.opening"
      + " WHERE opening_id = :id";

  // VALIDATE_TENURE (ROV 1100-1430).
  static final String LICENCE_EXISTS = "SELECT forest_file_id FROM the.prov_forest_use WHERE forest_file_id = :licence";
  static final String CBOA_MARKS = "SELECT DISTINCT timber_mark FROM the.cut_block_open_admin"
      + " WHERE forest_file_id = :licence AND cutting_permit_id = :cp";
  static final String MARK_DISTRICTS = "SELECT ha.forest_district FROM the.harvesting_authority ha,"
      + " the.harvesting_hauling_xref hax WHERE ha.hva_skey = hax.hva_skey AND hax.timber_mark = :mark";
  static final String BLOCK_BY_ALL = "SELECT COUNT('X') FROM the.cut_block WHERE timber_mark = :mark"
      + " AND forest_file_id = :licence AND cutting_permit_id = NVL(:cp, ' ')"
      + " AND (NVL(cutting_permit_id, :cp) IS NOT NULL OR UPPER(cutting_permit_id) LIKE NVL(UPPER(:cp), '%'))"
      + " AND cut_block_id = :block";
  static final String BLOCK_BY_LICENCE = "SELECT COUNT('X') FROM the.cut_block WHERE forest_file_id = :licence"
      + " AND cutting_permit_id = NVL(:cp, ' ')"
      + " AND (NVL(cutting_permit_id, :cp) IS NOT NULL OR UPPER(cutting_permit_id) LIKE NVL(UPPER(:cp), '%'))"
      + " AND cut_block_id = :block";
  static final String BLOCK_BY_MARK = "SELECT COUNT('X') FROM the.cut_block WHERE timber_mark = :mark"
      + " AND cut_block_id = :block";
  static final String ADMIN_BY_ALL = "SELECT COUNT('X') FROM the.cut_block_open_admin WHERE forest_file_id = :licence"
      + " AND cutting_permit_id = NVL(:cp, ' ') AND cut_block_id = :block AND timber_mark = :mark";
  static final String ADMIN_BY_MARK = "SELECT COUNT('X') FROM the.cut_block_open_admin WHERE forest_file_id = :licence"
      + " AND cutting_permit_id = NVL(:cp, ' ') AND timber_mark = :mark";
  static final String ADMIN_BY_LICENCE = "SELECT COUNT('X') FROM the.cut_block_open_admin"
      + " WHERE forest_file_id = :licence";
  static final String TENURE_USED = "SELECT COUNT('X') FROM the.cut_block_open_admin WHERE forest_file_id = :licence"
      + " AND cutting_permit_id = NVL(:cp, ' ') AND cut_block_id = :block AND timber_mark = :mark"
      + " AND (opening_id IS NOT NULL AND opening_id <> :id)";
  /** The prime-count union, part 1: the CBOA prime of a submitted tenure (any opening; only needed when NULL). */
  static final String CBOA_PRIME_ANY = "SELECT opening_prime_licence_ind FROM the.cut_block_open_admin"
      + " WHERE forest_file_id = :licence AND cutting_permit_id = :cp AND cut_block_id = :block";
  /** The prime-count union, part 2: the opening's existing tenure. */
  static final String CBOA_OF_OPENING = "SELECT forest_file_id, cutting_permit_id, cut_block_id,"
      + " opening_prime_licence_ind FROM the.cut_block_open_admin WHERE opening_id = :id";

  private static final Set<String> GRIDS = Set.of("82", "83", "92", "93", "94", "082", "083", "092", "093", "102",
      "103", "104", "105", "114");
  private static final Set<String> LETTERS = Set.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M",
      "N", "O", "P", "W");
  private static final Set<String> QUADS = Set.of("0", "1", "2", "3", "4");
  private static final BigDecimal TOLERANCE_FACTOR = new BigDecimal("1.25");
  private static final BigDecimal TOLERANCE_LOWER_LIMIT = new BigDecimal("1000");

  private final NamedParameterJdbcTemplate jdbc;
  private final OpeningAccessDao access;

  XmlOpeningValidator(NamedParameterJdbcTemplate jdbc, OpeningAccessDao access) {
    this.jdbc = jdbc;
    this.access = access;
  }

  /**
   * {@code opening_spatial_only} (ROV 1519-1592): an update of an existing opening with geometry and no attribute,
   * no tenure, and either no SU or a spatial-only SU submission ({@link XmlOpeningWork#standardsSpatialOnly}).
   */
  static boolean openingSpatialOnly(XmlOpeningWork w, XmlOpeningState s) {
    OpeningTemp t = s.opening;
    if (t == null) return false;
    boolean row = "U".equals(t.actionCode) && t.maxAllowPermAccessPct == null && t.openCategoryCode == null
        && t.openingGrossArea == null && t.openingLocnName == null && t.prevAgeClassCode == null
        && t.prevHeightClassCode == null && t.prevSiteIndex == null && t.prevSiteIndexSourceCode == null
        && t.prevTreeSpp1Code == null && t.prevTreeSpp2Code == null && t.prevStockingStatusCode == null
        && t.prevStockingClassCode == null && "N".equals(t.spExemptInd == null ? "N" : t.spExemptInd)
        && t.licenseeOpeningId == null && "Y".equals(t.spatialPresentInd) && s.openingExists;
    int sus = s.input.definition() == null ? 0 : s.input.definition().standardsCount();
    return row && s.tenures.isEmpty() && (sus == 0 || w.standardsSpatialOnly);
  }

  /** VALIDATE_OPENING, VALIDATE_AMALG, VALIDATE_TENURE; false when OPENING_VALIDATION ended early (D.0). */
  boolean validate(XmlOpeningWork w, XmlOpeningState s) {
    validateOpening(w, s);
    try {
      validateAmalg(w, s);
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(XmlOpeningMessages.valText(XmlOpeningFailures.others(e, ",",
          "RESULTS_OPENING_VALIDATION.OPENING_VALIDATION package/procedure.")));
      return false;
    }
    validateTenure(w, s);
    return true;
  }

  // ---------------------------------------------------------------------------------------- VALIDATE_OPENING

  /** {@code v_error}: the last error number set, quoted by the WHEN OTHERS text. */
  private static final class LastError {
    Integer n;

    void add(XmlOpeningWork w, int number, String suffix) {
      n = number;
      w.add(XmlOpeningMessages.val(number, suffix));
    }

    String text() {
      return n == null ? "" : n.toString();
    }
  }

  void validateOpening(XmlOpeningWork w, XmlOpeningState s) {
    LastError err = new LastError();
    try {
      OpeningTemp t = s.opening;
      String vCategory = null;
      String vAction = null;
      boolean spatialOnly = openingSpatialOnly(w, s);
      if (t != null) {
        vCategory = t.openCategoryCode;
        vAction = t.actionCode;
        if (!spatialOnly) openingRules(w, s, t, err);
      }
      tenureLoop(w, s, vCategory, vAction, spatialOnly, err);
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(XmlOpeningMessages.valText(XmlOpeningFailures.others(e, ",",
          "RESULTS_OPENING_VALIDATION.VALIDATE_OPENING package/procedure at error number " + err.text())));
    }
  }

  /** D.3 O1-O21 for the opening row (skipped when spatial-only). */
  private void openingRules(XmlOpeningWork w, XmlOpeningState s, OpeningTemp t, LastError err) {
    String action = t.actionCode;
    boolean adding = "O".equals(action) || "I".equals(action);
    long id = t.openingId;

    // O1 / O2.
    String validCategory = null;
    if (t.openCategoryCode != null) {
      if (active("OPEN_CATEGORY_CODE", t.openCategoryCode)) validCategory = t.openCategoryCode;
      if (validCategory == null) err.add(w, 57, " Value: " + t.openCategoryCode);
    }
    String viewable = null;
    if (validCategory != null) viewable = count(CATEGORY_VIEWABLE, new MapSqlParameterSource("code", validCategory)) > 0
        ? "Y" : "N";

    // O3 / O4.
    if ("V".equals(action) && !isSitePlan(id)) err.add(w, 263, "");
    if ("M".equals(action) && isSitePlan(id)) err.add(w, 328, "");

    // O5: CHECK_LICENSEE.
    if ("F".equals(checkLicensee(w, s, id, action))) err.add(w, 41, " Value: " + id);

    // O6 / O7 (status NULL when the opening row is missing: neither fires).
    List<String> st = jdbc.queryForList(OPENING_STATUS, new MapSqlParameterSource("id", id), String.class);
    String status = st.isEmpty() ? null : st.get(0);
    if (("U".equals(action) || "V".equals(action) || "M".equals(action)) && status != null
        && !status.equals("APP") && !status.equals("FG")) {
      err.add(w, 43, " Value: " + status);
    } else if ("A".equals(action) && !isSitePlan(id) && status != null && !status.equals("APP")
        && !status.equals("AMD")) {
      err.add(w, 233, " Value: " + status);
    }

    // O8a / O8b: the opening keys.
    if (t.mapsheetGrid != null && t.mapsheetLetter != null && t.mapsheetSquare != null && t.mapsheetQuad != null
        && t.mapsheetSubQuad != null && t.openingNumber != null) {
      List<Long> found = jdbc.queryForList(OPENING_BY_MAPSHEET, new MapSqlParameterSource("grid", t.mapsheetGrid)
          .addValue("letter", t.mapsheetLetter).addValue("square", t.mapsheetSquare).addValue("quad", t.mapsheetQuad)
          .addValue("subQuad", t.mapsheetSubQuad).addValue("number", t.openingNumber), Long.class);
      String suffix = " Value: " + t.mapsheetGrid + t.mapsheetLetter + " " + t.mapsheetSquare + " " + t.mapsheetQuad
          + "." + t.mapsheetSubQuad + " " + t.openingNumber;
      if (found.isEmpty() && ("U".equals(action) || "V".equals(action) || "M".equals(action))) {
        err.add(w, 44, suffix);
      } else if (!found.isEmpty() && adding) {
        err.add(w, 142, suffix);
      }
    }
    // O8c-f: mapsheet formats.
    String grid = t.mapsheetGrid == null ? null : t.mapsheetGrid.strip();
    if (grid != null && !grid.isEmpty() && !GRIDS.contains(grid)) err.add(w, 45, " Value: " + t.mapsheetGrid);
    if (t.mapsheetLetter != null && !LETTERS.contains(t.mapsheetLetter)) err.add(w, 46, " Value: " + t.mapsheetLetter);
    if (t.mapsheetQuad != null && !QUADS.contains(t.mapsheetQuad)) err.add(w, 187, " Value: " + t.mapsheetQuad);
    if (t.mapsheetSubQuad != null && !QUADS.contains(t.mapsheetSubQuad)) {
      err.add(w, 188, " Value: " + t.mapsheetSubQuad);
    }

    // O9-O19: previous stand, only for a valid, non-viewable category ('N').
    if ("N".equals(viewable)) previousStand(w, t, adding, err);

    // O20: tenure mandatory on insert for a site-plan category.
    if (t.openCategoryCode != null
        && count(SITE_PLAN_CATEGORY, new MapSqlParameterSource("code", t.openCategoryCode)) == 1
        && s.tenures.isEmpty() && "I".equals(action)) {
      err.add(w, 181, " Value: " + t.openCategoryCode);
    }

    // O21: gross area tolerance against Exhibit A.
    BigDecimal gross = t.openingGrossArea;
    if ((gross == null ? BigDecimal.ZERO : gross).signum() >= 0) {
      BigDecimal exhibitA = exhibitA(id, s.tenures);
      if (!grossAreaInTolerance(gross, exhibitA)) {
        err.add(w, 251, " Value: Opening Gross Area " + nz(OracleText.number(gross)) + " Exhibit A Area: "
            + nz(OracleText.number(exhibitA)));
      }
    }
  }

  private void previousStand(XmlOpeningWork w, OpeningTemp t, boolean adding, LastError err) {
    if (t.prevStockingStatusCode != null) {
      if (!active("STOCKING_STATUS_CODE", t.prevStockingStatusCode)) {
        err.add(w, 48, " Value: " + t.prevStockingStatusCode);
      }
    } else if (adding) {
      err.add(w, 279, " Not submitted: Stand Type");
    }
    if (t.prevTreeSpp1Code != null && !active("TREE_SPECIES_CODE", t.prevTreeSpp1Code)) {
      err.add(w, 49, " Value: " + t.prevTreeSpp1Code);
    }
    if (t.prevTreeSpp2Code != null && !active("TREE_SPECIES_CODE", t.prevTreeSpp2Code)) {
      err.add(w, 50, " Value: " + t.prevTreeSpp2Code);
    }
    if (t.prevTreeSpp1Code == null && t.prevTreeSpp2Code == null && adding) {
      err.add(w, 279, " Not submitted: First Species");
    }
    classRule(w, "AGE_CLASS_CODE", t.prevAgeClassCode, adding, 51, err);
    classRule(w, "HEIGHT_CLASS_CODE", t.prevHeightClassCode, adding, 52, err);
    classRule(w, "STOCKING_CLASS_CODE", t.prevStockingClassCode, adding, 53, err);
    String source = t.prevSiteIndexSourceCode;
    BigDecimal index = t.prevSiteIndex;
    if (source != null && index != null) {
      if (!active("SITE_INDEX_SOURCE_CODE", source)) err.add(w, 54, " Value: " + source);
    } else if (source == null && index != null) {
      err.add(w, 55, " Value: " + OracleText.number(index));
    } else if (source != null) {
      err.add(w, 56, " Value: " + source);
    }
    if (index == null && adding) err.add(w, 279, " Not submitted: Site Index");
  }

  /** O14-O16: invalid when submitted, or missing when adding (suffix {@code ' Value: '} + the value, empty if NULL). */
  private void classRule(XmlOpeningWork w, String table, String code, boolean adding, int n, LastError err) {
    if (code != null) {
      if (!active(table, code)) err.add(w, n, " Value: " + code);
    } else if (adding) {
      err.add(w, n, " Value: ");
    }
  }

  /** D.4: the tenure loop of VALIDATE_OPENING (with the last opening row's category and action). */
  private void tenureLoop(XmlOpeningWork w, XmlOpeningState s, String category, String action, boolean spatialOnly,
      LastError err) {
    for (TenureTemp tr : sorted(s.tenures)) {
      if (spatialOnly) continue;
      String licence = tr.forestFileId();
      String cp = tr.cuttingPermitId() == null ? " " : tr.cuttingPermitId();
      String mark = tr.timberMark();
      String block = tr.cutBlockId();
      if (mark == null) {
        mark = XmlOpeningAccumulator.last(jdbc.queryForList(CUT_BLOCK_MARKS,
            new MapSqlParameterSource("licence", licence).addValue("cp", cp), String.class));
      }
      if (licence == null) {
        List<Map<String, Object>> l = jdbc.queryForList(CUT_BLOCK_LICENCES,
            new MapSqlParameterSource("mark", mark).addValue("block", block));
        if (!l.isEmpty()) {
          Map<String, Object> r = l.get(l.size() - 1);
          licence = (String) r.get("FOREST_FILE_ID");
          cp = r.get("CUTTING_PERMIT_ID") == null ? " " : (String) r.get("CUTTING_PERMIT_ID");
        }
      }
      if (category != null) {
        int catCount = count(SITE_PLAN_CATEGORY, new MapSqlParameterSource("code", category));
        if (catCount > 0 && block == null) {
          // T1; a NULL action makes '!=' NULL: no error.
          if (action != null && !"O".equals(action)) err.add(w, 58, " Value: " + category);
        } else if (catCount > 0 && licence == null && cp == null && mark == null) {
          err.add(w, 59, " Value: " + category); // T2: unreachable (cp is never NULL)
        } else if (catCount > 0 && licence != null && cp == null && mark == null) {
          err.add(w, 60, " Value: " + category); // T3: unreachable
        } else if (catCount > 0 && licence == null && cp != null && mark == null) {
          err.add(w, 61, " Value: " + category);
        }
        // T5 (error 175) is dead code: it fires only when v_error = 0, which never holds (ROV 925-949).
      }
    }
  }

  // ---------------------------------------------------------------------------------------- CHECK_LICENSEE

  /** CHECK_LICENSEE (ROV 113-245): 'T', 'F', or null after an exception (its literal is written instead). */
  String checkLicensee(XmlOpeningWork w, XmlOpeningState s, long openingId, String action) {
    try {
      // L1: only insert / amalgamation; a NULL action falls through ('NULL NOT IN' is not TRUE).
      if (action != null && !"I".equals(action) && !"O".equals(action)) return "T";
      // L2: the LAST tenure row in (licence, CP, mark, block) order.
      String licence = null;
      String block = null;
      String cp = null;
      String mark = null;
      for (TenureTemp t : sorted(s.tenures)) {
        if (t.openingId() != openingId) continue;
        licence = t.forestFileId();
        block = t.cutBlockId();
        cp = t.cuttingPermitId() == null ? " " : t.cuttingPermitId();
        mark = t.timberMark();
      }
      // L3: private mark.
      if (licence != null) {
        boolean pm = count(PRIVATE_MARK, new MapSqlParameterSource("licence", licence)) > 0;
        List<String> type = jdbc.queryForList(FILE_TYPE, new MapSqlParameterSource("licence", licence), String.class);
        if (type.size() > 1) throw new org.springframework.dao.IncorrectResultSizeDataAccessException(1, type.size());
        String fileType = type.isEmpty() ? null : type.get(0);
        if (pm || (fileType != null && fileType.startsWith("A06"))) {
          mark = licence;
          cp = null;
        }
      }
      // L4 / L5.
      if (licence == null) return "T";
      String userClient = w.submission().clientNumber();
      if (userClient == null || userClient.isBlank()) return "T";
      // L6.
      int n = count(LICENSEE_COUNT, new MapSqlParameterSource("licence", licence).addValue("client", userClient)
          .addValue("block", block).addValue("cp", cp));
      if (n != 0) return "T";
      // L7: small-business-fund file.
      List<String> sb = jdbc.queryForList(SB_FUND, new MapSqlParameterSource("licence", licence), String.class);
      return !sb.isEmpty() && "Y".equals(sb.get(0)) ? "T" : "F";
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      // L9: the package name is wrong in the source (kept).
      w.add(XmlOpeningMessages.valText(XmlOpeningFailures.others(e, ",",
          "RESULTS_ACTIVITY_VALIDATION.CHECK_LICENSEE function.")));
      return null;
    }
  }

  // ---------------------------------------------------------------------------------------- VALIDATE_AMALG

  /** D.5 (no handler: an exception propagates to {@link #validate}). */
  void validateAmalg(XmlOpeningWork w, XmlOpeningState s) {
    XmlSubmissionContext ctx = w.submission();
    String action = s.opening == null ? null : s.opening.actionCode;
    boolean actionErrorThrown = false;
    int openingCount = 0;
    int primaryCount = 0;
    Long prevDistrict = null;
    // results_xml_submission_temp: ministry when no client; the submission district as the user's org.
    boolean ministry = ctx.clientNumber() == null || ctx.clientNumber().isBlank();
    UserContext asSubmitted = new UserContext(ctx.submittedBy(), null, ministry, ctx.adminDistrictNo(), null,
        ctx.clientNumber(), ctx.clientLocnCode());
    for (AmalgTemp a : s.amalgs) {
      if (a.openingId() == null) continue; // inner join to OPENING
      List<Map<String, Object>> o = jdbc.queryForList(AMALG_OPENING, new MapSqlParameterSource("id", a.openingId()));
      if (o.isEmpty()) continue;
      String status = (String) o.get(0).get("OPENING_STATUS_CODE");
      Long district = XmlOpeningAccumulator.toLong(o.get(0).get("ADMIN_DISTRICT_NO"));
      if ("Y".equals(a.primaryOpeningInd())) primaryCount++;
      if (action != null && !"O".equals(action)) {
        if (!actionErrorThrown) {
          w.add(XmlOpeningMessages.val(229, " Value: Action " + action));
          actionErrorThrown = true;
        }
      } else {
        openingCount++;
        String suffix = " Value: Opening ID " + a.openingId() + " Licence/CP/Block "
            + nvl(a.forestFileId(), "Not submitted") + "/" + nvl(a.cuttingPermitId(), "Not submitted") + "/"
            + nvl(a.cutBlockId(), "Not submitted");
        if (!OpeningAccessRules.canUpdate(asSubmitted, access.updateFacts(a.openingId(), asSubmitted))) {
          w.add(XmlOpeningMessages.val(227, suffix));
        }
        if (!"APP".equals(status)) w.add(XmlOpeningMessages.val(228, suffix));
        if (prevDistrict != null && district != null && !prevDistrict.equals(district)) {
          w.add(XmlOpeningMessages.val(231, suffix));
        }
        prevDistrict = district;
      }
    }
    if ("O".equals(action)) {
      if (openingCount < 2) w.add(XmlOpeningMessages.val(230, " Value: Submitted Openings=" + openingCount));
      if (primaryCount > 1) w.add(XmlOpeningMessages.val(242, " Value: Submitted Primary Openings=" + primaryCount));
      Map<Long, Integer> perOpening = new LinkedHashMap<>();
      for (AmalgTemp a : s.amalgs) if (a.openingId() != null) perOpening.merge(a.openingId(), 1, Integer::sum);
      Set<List<String>> dups = new LinkedHashSet<>();
      for (AmalgTemp a : s.amalgs) {
        if (a.openingId() != null && perOpening.get(a.openingId()) > 1) {
          dups.add(Arrays.asList(a.forestFileId(), a.cuttingPermitId(), a.cutBlockId()));
        }
      }
      for (List<String> d : dups) {
        w.add(XmlOpeningMessages.val(243, " Value: Amalg Licence/CP/Block: " + nz(d.get(0)) + "/" + nz(d.get(1)) + "/"
            + nz(d.get(2))));
      }
    }
  }

  // ---------------------------------------------------------------------------------------- VALIDATE_TENURE

  /** D.6 (each opening row x each tenure row, in the cursor's (unordered) accumulation order). */
  void validateTenure(XmlOpeningWork w, XmlOpeningState s) {
    LastError err = new LastError();
    try {
      OpeningTemp o = s.opening;
      if (o == null) return;
      String action = o.actionCode;
      long openingId = o.openingId;
      String newForestFileId = null; // not reset between rows (N2)
      Long timberOrg = null; // not reset between rows (N4)
      for (TenureTemp t : s.tenures) {
        if ("O".equals(action)) {
          // N1: 244 once, and the procedure ends.
          w.add(XmlOpeningMessages.val(244, ""));
          return;
        }
        String licence = t.forestFileId();
        String block = t.cutBlockId();
        String cp = t.cuttingPermitId() == null ? " " : t.cuttingPermitId();
        String mark = t.timberMark();
        if (licence != null) {
          String f = XmlOpeningAccumulator.last(jdbc.queryForList(LICENCE_EXISTS,
              new MapSqlParameterSource("licence", licence), String.class));
          if (f != null) newForestFileId = f;
          if (newForestFileId == null) err.add(w, 64, " Value: " + licence);
        }
        if (licence != null && mark != null) {
          // N3: the loop leaves the last DISTINCT mark (which is NULL only if a CBOA row of the licence/CP has none).
          List<String> marks = jdbc.queryForList(CBOA_MARKS,
              new MapSqlParameterSource("licence", licence).addValue("cp", cp), String.class);
          if (!marks.isEmpty()) mark = marks.get(marks.size() - 1);
          if (mark == null) err.add(w, 65, " Value: Licence No. " + licence + " Cutting Permit" + cp);
        }
        if (mark != null) {
          Long submissionOrg = w.submission().adminDistrictNo();
          for (Long d : jdbc.queryForList(MARK_DISTRICTS, new MapSqlParameterSource("mark", mark), Long.class)) {
            timberOrg = d;
          }
          if (submissionOrg != null && timberOrg != null && !submissionOrg.equals(timberOrg)) {
            err.add(w, 66, " Value: " + mark);
          }
        }
        if (block != null) {
          MapSqlParameterSource p = new MapSqlParameterSource("mark", mark).addValue("licence", licence)
              .addValue("cp", cp).addValue("block", block);
          int blocks = count(BLOCK_BY_ALL, p);
          if (blocks == 0) blocks = count(BLOCK_BY_LICENCE, p);
          if (blocks == 0) blocks = count(BLOCK_BY_MARK, p);
          int admin = count(ADMIN_BY_ALL, p);
          if (admin == 0) {
            admin = count(ADMIN_BY_MARK, p);
            if (admin == 0) admin = count(ADMIN_BY_LICENCE, p);
          }
          String suffix = " Value: Licence No. " + nz(licence) + " Cutting Permit " + cp + " Cut Block " + block;
          if (blocks == 0) err.add(w, 67, suffix);
          if (admin == 0 && ("U".equals(action) || "V".equals(action) || "M".equals(action))) err.add(w, 68, suffix);
        }
        int used = count(TENURE_USED, new MapSqlParameterSource("licence", licence).addValue("cp", cp)
            .addValue("block", block).addValue("mark", mark).addValue("id", openingId));
        if (used >= 1) {
          err.add(w, 13, " Value: Licence No. " + nz(licence) + " Cutting Permit " + cp + " Cut Block " + nz(block));
        }
      }
      // N8: duplicated tenure in the submission.
      List<TenureTemp> mine = s.tenures.stream().filter(t -> t.openingId() == openingId).toList();
      Set<List<String>> distinct = new LinkedHashSet<>();
      for (TenureTemp t : mine) {
        distinct.add(Arrays.asList(t.forestFileId(), t.cuttingPermitId(), t.cutBlockId(), t.timberMark()));
      }
      if (mine.size() != distinct.size()) err.add(w, 309, "");
      // N9 / N10: prime licences of the resulting tenure set.
      int[] counts = primeCounts(openingId, s.tenures);
      if (counts[0] > 1) {
        err.add(w, 69, "");
      } else if (counts[0] == 0 && counts[1] > 0 && action != null && !"O".equals(action)) {
        err.add(w, 70, "");
      }
    } catch (RuntimeException e) {
      if (XmlOpeningFailures.recoverable(e)) throw e;
      w.add(XmlOpeningMessages.valText(XmlOpeningFailures.others(e, ",",
          "RESULTS_OPENING_VALIDATION.VALIDATE_TENURE package/procedure at error number " + err.text())));
    }
  }

  /**
   * {count_prime, count_tenure} of the UNION (ROV 1373-1408): submitted rows (prime = NVL(submitted, any matching
   * CBOA row's)) UNION the opening's CBOA rows (prime = NVL(matching submitted, CBOA)); a row is
   * (licence, CP, block, 'PRIME' or NULL) and UNION removes duplicates (NULLs compare equal).
   */
  int[] primeCounts(long openingId, List<TenureTemp> tenures) {
    Set<List<String>> rows = new LinkedHashSet<>();
    for (TenureTemp t : tenures) {
      if (t.primeLicenceInd() != null) {
        rows.add(primeRow(t.forestFileId(), t.cuttingPermitId(), t.cutBlockId(), t.primeLicenceInd()));
      } else {
        List<String> c = jdbc.queryForList(CBOA_PRIME_ANY, new MapSqlParameterSource("licence", t.forestFileId())
            .addValue("cp", t.cuttingPermitId()).addValue("block", t.cutBlockId()), String.class);
        if (c.isEmpty() || t.forestFileId() == null || t.cuttingPermitId() == null || t.cutBlockId() == null) {
          rows.add(primeRow(t.forestFileId(), t.cuttingPermitId(), t.cutBlockId(), null));
        }
        for (String p : c) rows.add(primeRow(t.forestFileId(), t.cuttingPermitId(), t.cutBlockId(), p));
      }
    }
    for (Map<String, Object> c : jdbc.queryForList(CBOA_OF_OPENING, new MapSqlParameterSource("id", openingId))) {
      String f = (String) c.get("FOREST_FILE_ID");
      String cp = (String) c.get("CUTTING_PERMIT_ID");
      String b = (String) c.get("CUT_BLOCK_ID");
      String cboaPrime = (String) c.get("OPENING_PRIME_LICENCE_IND");
      boolean matched = false;
      for (TenureTemp t : tenures) {
        if (f != null && cp != null && b != null && f.equals(t.forestFileId()) && cp.equals(t.cuttingPermitId())
            && b.equals(t.cutBlockId())) {
          matched = true;
          rows.add(primeRow(f, cp, b, t.primeLicenceInd() != null ? t.primeLicenceInd() : cboaPrime));
        }
      }
      if (!matched) rows.add(primeRow(f, cp, b, cboaPrime));
    }
    int primes = (int) rows.stream().filter(r -> r.get(3) != null).count();
    return new int[] {primes, rows.size()};
  }

  private static List<String> primeRow(String f, String cp, String b, String prime) {
    return Arrays.asList(f, cp, b, "Y".equals(prime) ? "PRIME" : null);
  }

  // ---------------------------------------------------------------------------------------- helpers

  /** {@code results_opening.is_gross_area_in_tolerance}: out only when gross &gt; 1000 and &gt;= Exhibit A x 1.25. */
  static boolean grossAreaInTolerance(BigDecimal gross, BigDecimal exhibitA) {
    if (gross == null || exhibitA == null) return true;
    return !(gross.compareTo(TOLERANCE_LOWER_LIMIT) > 0 && gross.compareTo(exhibitA.multiply(TOLERANCE_FACTOR)) >= 0);
  }

  BigDecimal exhibitA(long openingId, List<TenureTemp> tenures) {
    StringBuilder submitted = new StringBuilder();
    MapSqlParameterSource p = new MapSqlParameterSource("id", openingId);
    int i = 0;
    for (TenureTemp t : tenures) {
      submitted.append(" UNION SELECT :f").append(i).append(", :c").append(i).append(", :b").append(i)
          .append(" FROM dual");
      p.addValue("f" + i, t.forestFileId()).addValue("c" + i, t.cuttingPermitId()).addValue("b" + i, t.cutBlockId());
      i++;
    }
    return jdbc.queryForObject(String.format(EXHIBIT_A, submitted), p, BigDecimal.class);
  }

  boolean isSitePlan(long openingId) {
    List<Map<String, Object>> r = jdbc.queryForList(SITE_PLAN, new MapSqlParameterSource("id", openingId));
    if (r.isEmpty()) return false;
    Number su = (Number) r.get(0).get("SU_COUNT");
    Number regime = (Number) r.get(0).get("REGIME_COUNT");
    return su != null && regime != null && su.longValue() > 0 && regime.longValue() > 0;
  }

  private boolean active(String table, String code) {
    return count(String.format(ACTIVE_CODE, table), new MapSqlParameterSource("code", code)) > 0;
  }

  private int count(String sql, MapSqlParameterSource p) {
    Integer n = jdbc.queryForObject(sql, p, Integer.class);
    return n == null ? 0 : n;
  }

  /** ORDER BY forest_file_id, cutting_permit_id, timber_mark, cut_block_id (NULLS LAST). */
  static List<TenureTemp> sorted(List<TenureTemp> tenures) {
    Comparator<String> c = Comparator.nullsLast(Comparator.naturalOrder());
    List<TenureTemp> out = new ArrayList<>(tenures);
    out.sort(Comparator.comparing(TenureTemp::forestFileId, c).thenComparing(TenureTemp::cuttingPermitId, c)
        .thenComparing(TenureTemp::timberMark, c).thenComparing(TenureTemp::cutBlockId, c));
    return out;
  }

  private static String nvl(String s, String d) {
    return s == null ? d : s;
  }

  private static String nz(String s) {
    return Objects.toString(s, "");
  }
}
