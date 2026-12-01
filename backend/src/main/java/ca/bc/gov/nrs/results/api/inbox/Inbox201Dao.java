package ca.bc.gov.nrs.results.api.inbox;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * {@code RESULTS_201_INBOX_SRCH.GET} (nr-mof-db {@code PACKAGE_BODIES/V9.00793__RESULTS_201_INBOX_SRCH.sql}
 * lines 15-1600; docs/legacy/plsql-catalog.md "RESULTS_201_INBOX_SRCH.GET") as one query with bind variables
 * (the legacy dynamic SQL concatenated the criteria: SQL injection, not kept). The session temp table
 * {@code RESULTS201_INBOX_SEARCH_TEMP} was an implementation detail: the dynamic {@code UNION} and the relief
 * {@code INSERT} become {@code (<openings> UNION <standards>) UNION ALL <relief>}, every column as text as the
 * temp table held it, sorted as the result cursor was.
 *
 * <p>Kept on purpose:
 * <ul>
 *   <li>q3r / q3 / q5 are not run: they are q1r / q1 / q2 plus a viewable-category {@code EXISTS} that depends
 *       on the opening only, so under {@code UNION} they never added a row (the category rule has no effect).</li>
 *   <li>{@code RESULTS_COUNT_OPENING_SSU(op.opening_id)} is dropped from the {@code GROUP BY}: one value per
 *       opening, so it never split a group. {@code RESULTS_STANDARDS_LINKED_FSP} and
 *       {@code SIL_DATE_CONVERSION.CONVERT_TO_CHAR} are inlined (no PL/SQL calls).</li>
 *   <li>The analytic STANDARDS_ID / MULTI_SSU_IND run over the grouped rows of each query, so an opening with
 *       two cut-block clients and one SU shows "(+)" as legacy did.</li>
 *   <li>The amendment preview ({@code rip}) is joined by opening only (any amendment number), and the
 *       pre-approved filter ignores {@code rip3}, as legacy.</li>
 * </ul>
 * SQL unverified against Oracle (no database in this environment).
 */
@Repository
public class Inbox201Dao {

  /** Criteria after legacy formatting; null = not given. */
  public record Criteria(String userType, String userRole, Long adminDistrictNo, Long openingId, String grid,
      String letter, String square, String quad, String subQuad, String number4, String status,
      String clientNumber, String clientLocnCode, String licenceNo, String cuttingPermitId, String timberMark,
      String cutBlockId, String licenseeOpeningId, String xmlFileName, Long standardsId, boolean preapproved,
      String sortBy) {

    /** q4 (openings with no tenure): no tenure criteria, not a licensee, no client criterion. */
    boolean includeNoTenure() {
      return licenceNo == null && cuttingPermitId == null && timberMark == null && cutBlockId == null
          && !"L".equals(userType) && clientNumber == null;
    }

    /** The standards union: no opening-specific criteria. */
    boolean includeStandards() {
      return openingId == null && grid == null && letter == null && square == null && quad == null
          && subQuad == null && number4 == null && licenseeOpeningId == null && xmlFileName == null
          && licenceNo == null && cuttingPermitId == null && timberMark == null && cutBlockId == null;
    }
  }

  static final Set<String> STANDARDS_DFT_ROLES =
      Set.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE", "RESULTS_DECLARATION");
  static final Set<String> STANDARDS_ALL_ROLES =
      Set.of("RESULTS_PREVIEW", "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN");

  // ── opening queries (SelectQuery1r / 1 / 2 / 4) ─────────────────────

  static final String INBOX_TYPE = "DECODE(op.opening_status_code,'DFT','Opening','AMG','Amalgamate','Amendment')";
  static final String SUBMIT = "DECODE(op.opening_status_code,'SUB',TO_CHAR(oah.submitted_date,'YYYY-MM-DD'),"
      + "'AMD',TO_CHAR(op.update_timestamp,'YYYY-MM-DD'),NULL)";
  static final String OPENING_NUMBER = "LPAD(op.mapsheet_grid,3)||op.mapsheet_letter||' '||LPAD(op.mapsheet_square,3,'0')"
      + "||' '||DECODE(op.mapsheet_quad,NULL,NULL,op.mapsheet_quad||'.'||op.mapsheet_sub_quad)||' '||op.opening_number";

  /** %1$s client_desc expression, %2$s..%5$s licence / cp / tm / cb. */
  static final String OPENING_SELECT = "SELECT DISTINCT TO_CHAR(op.admin_district_no) admin_district_no,"
      + " " + INBOX_TYPE + " inbox_type, %1$s client_desc, TO_CHAR(op.opening_id) open_id,"
      + " DECODE(op.opening_status_code,'SUB',TO_CHAR(oah.opening_amendment_number),"
      + "'AMD',TO_CHAR(oah.opening_amendment_number),NULL) opening_amendment_number,"
      + " CAST(NULL AS VARCHAR2(40)) silv_relief_application_id,"
      + " TO_CHAR(NVL(oa.opening_amalgamation_id,ao.opening_amalgamation_id)) opening_amalgamation_id,"
      + " TO_CHAR(rip.results_inbox_preview_id)||TO_CHAR(rip2.results_inbox_preview_id)"
      + "||TO_CHAR(rip3.results_inbox_preview_id) rip_id,"
      + " DECODE(rip.previewer_comment||rip2.previewer_comment||rip3.previewer_comment,NULL,'No','Yes')"
      + " preview_comment_ind,"
      + " %2$s licence, %3$s cp, %4$s tm, %5$s cb, op.opening_status_code status, " + SUBMIT + " submit,"
      + " TO_CHAR(FIRST_VALUE(ssu.standards_regime_id) OVER (PARTITION BY op.opening_id"
      + " ORDER BY ssu.standards_unit_id)) standards_id,"
      + " DECODE(COUNT(ssu.standards_unit_id) OVER (PARTITION BY op.opening_id),0,'N',1,'N','Y') multi_ssu_ind,"
      + " " + OPENING_NUMBER + " opening_number,"
      + " DECODE(op.opening_status_code,'AMG',oa.submitted_by_userid,oah.submitted_by_userid) submitted_by_userid,"
      + " TO_CHAR(op.revision_count) op_revision_count";

  /** %s: the client table, or nothing for q4. */
  static final String OPENING_FROM = " FROM the.opening op, the.cut_block_open_admin cboa%s,"
      + " the.results_electronic_submission res, the.stocking_standard_unit ssu,"
      + " the.opening_amendment_history oah, the.opening_amalgamation oa, the.amalgamated_opening ao,"
      + " the.results_inbox_preview rip, the.results_inbox_preview rip2, the.results_inbox_preview rip3";

  static final String LATEST_AMENDMENT = " AND DECODE(op.opening_status_code,'AMD',oah.opening_amendment_number,"
      + "'SUB',oah.opening_amendment_number,0) = (SELECT DECODE(op.opening_status_code,"
      + "'AMD',NVL(MAX(a.opening_amendment_number),0),'SUB',NVL(MAX(a.opening_amendment_number),0),0)"
      + " FROM the.opening_amendment_history a WHERE a.opening_id = op.opening_id)";

  static final String OPENING_JOINS = " WHERE op.opening_id = ssu.opening_id(+)"
      + " AND op.results_submission_id = res.results_submission_id(+)"
      + " AND op.opening_id = cboa.opening_id AND cboa.opening_prime_licence_ind = 'Y'"
      + " AND op.opening_id = oah.opening_id(+) AND op.opening_id = oa.opening_id(+)"
      + " AND op.opening_id = ao.opening_id(+) AND oah.opening_id = rip.opening_id(+)"
      + " AND oa.opening_amalgamation_id = rip2.opening_amalgamation_id(+)"
      + " AND ao.opening_amalgamation_id = rip3.opening_amalgamation_id(+)" + LATEST_AMENDMENT;

  /** The opening criteria every variant shares. */
  static final String OPENING_CRITERIA = " AND (:district IS NULL OR op.admin_district_no = :district)"
      + " AND (:openingId IS NULL OR op.opening_id = :openingId)"
      + " AND (:grid IS NULL OR LPAD(op.mapsheet_grid,3) = :grid)"
      + " AND (:letter IS NULL OR op.mapsheet_letter = :letter)"
      + " AND (:square IS NULL OR LPAD(op.mapsheet_square,3,'0') = :square)"
      + " AND (:quad IS NULL OR op.mapsheet_quad = :quad)"
      + " AND (:subQuad IS NULL OR op.mapsheet_sub_quad = :subQuad)"
      + " AND (:number4 IS NULL OR LPAD(op.opening_number,4) = :number4)"
      + " AND (:status IS NULL OR op.opening_status_code = :status)"
      + " AND op.opening_status_code IN ('AMD','SUB','AMG','DFT')";

  static final String TENURE_CRITERIA = " AND (:cp IS NULL OR cboa.cutting_permit_id = :cp)"
      + " AND (:tm IS NULL OR cboa.timber_mark = :tm)"
      + " AND (:cb IS NULL OR cboa.cut_block_id = :cb)";

  /** %s: the client alias (cbc / ffc). */
  static final String CLIENT_CRITERIA = " AND (:client IS NULL OR %1$s.client_number = :client)"
      + " AND (:locn IS NULL OR %1$s.client_locn_code = :locn)";

  static final String XML_CRITERIA = " AND (:xml IS NULL OR res.user_filename = :xml)";
  static final String PREAPPROVED = " AND ((rip.results_inbox_preview_id > 0) OR (rip2.results_inbox_preview_id > 0))";
  static final String LICENCE = " AND cboa.forest_file_id LIKE (:licence || '%')";
  static final String LICENSEE_OPENING_ID = " AND op.licensee_opening_id LIKE (:licOpening || '%')";
  static final String STANDARDS_EXISTS = " AND EXISTS (SELECT 1 FROM the.stocking_standard_unit su"
      + " WHERE su.opening_id = op.opening_id AND su.standards_regime_id = :standardsId)";

  /** %1$s client expression, %2$s tenure columns (or nothing for q4). */
  static final String OPENING_GROUP_BY = " GROUP BY " + INBOX_TYPE + "%1$s, op.opening_status_code,"
      + " TO_CHAR(op.opening_id), op.opening_id%2$s, " + SUBMIT + ", ssu.standards_regime_id, ssu.standards_unit_id,"
      + " TO_CHAR(op.revision_count), op.admin_district_no, " + OPENING_NUMBER + ", oah.submitted_by_userid,"
      + " oa.submitted_by_userid, oah.opening_amendment_number, oa.opening_amalgamation_id,"
      + " ao.opening_amalgamation_id, rip.results_inbox_preview_id, rip2.results_inbox_preview_id,"
      + " rip3.results_inbox_preview_id, rip.previewer_comment, rip2.previewer_comment, rip3.previewer_comment";

  static final String CBC_DESC = "cbc.client_number||' '||cbc.client_locn_code";
  static final String FFC_DESC = "ffc.client_number||' '||ffc.client_locn_code";
  static final String TENURE_GROUP = ", cboa.forest_file_id, cboa.cutting_permit_id, cboa.timber_mark,"
      + " cboa.cut_block_id, TO_CHAR(cboa.revision_count)";

  /** q1r: cut block client type 'R'. */
  static final String Q1R_CLIENT = " AND cboa.cb_skey = cbc.cb_skey AND cbc.cut_block_client_type_code = 'R'";
  /** q1: type 'O' and no 'R' for the opening. */
  static final String Q1_CLIENT = " AND cboa.cb_skey = cbc.cb_skey AND cbc.cut_block_client_type_code = 'O'"
      + " AND NOT EXISTS (SELECT 1 FROM the.cut_block_client cbc2, the.cut_block_open_admin cboa2"
      + " WHERE cbc2.cb_skey = cboa2.cb_skey AND cboa2.opening_id = cboa.opening_id"
      + " AND cbc2.cut_block_client_type_code = 'R')";
  /** q2: forest file client 'A', no 'O' or 'R' cut block client for the opening. */
  static final String Q2_CLIENT = " AND cboa.forest_file_id = ffc.forest_file_id"
      + " AND ffc.forest_file_client_type_code = 'A'"
      + " AND NOT EXISTS (SELECT 1 FROM the.cut_block_client cbc2, the.cut_block_open_admin cboa2"
      + " WHERE cbc2.cb_skey = cboa2.cb_skey AND cboa2.opening_id = cboa.opening_id"
      + " AND (cbc2.cut_block_client_type_code = 'O' OR cbc2.cut_block_client_type_code = 'R'))";
  /** q4: no tenure. */
  static final String Q4_TENURE = " AND cboa.forest_file_id IS NULL AND cboa.cutting_permit_id IS NULL"
      + " AND cboa.cut_block_id IS NULL";

  // ── standards (v_union) ──────────────────────────────────────────────

  static final String STANDARDS_SELECT = "SELECT TO_CHAR(srou.org_unit_no) admin_district_no,"
      + " 'Standards' inbox_type, src.client_number client_desc, NULL open_id, NULL opening_amendment_number,"
      + " NULL silv_relief_application_id, NULL opening_amalgamation_id,"
      + " TO_CHAR(rip.results_inbox_preview_id) rip_id,"
      + " DECODE(rip.previewer_comment,NULL,'No','Yes') preview_comment_ind,"
      + " NULL licence, NULL cp, NULL tm, NULL cb, sr.standards_regime_status_code status,"
      + " DECODE(sr.standards_regime_status_code,'SUB',TO_CHAR(sr.update_timestamp,'YYYY-MM-DD'),NULL) submit,"
      + " TO_CHAR(sr.standards_regime_id) standards_id, NULL multi_ssu_ind, NULL opening_number,"
      + " sr.submitted_by_userid submitted_by_userid, NULL op_revision_count"
      + " FROM the.standards_regime sr, the.standards_regime_client src, the.standards_regime_org_unit srou,"
      + " the.results_inbox_preview rip"
      + " WHERE (:client IS NULL OR src.client_number = :client)"
      + " AND (:standardsId IS NULL OR sr.standards_regime_id = :standardsId)"
      + " AND (:district IS NULL OR srou.org_unit_no = :district)"
      + " AND sr.standards_regime_id = src.standards_regime_id(+)"
      + " AND sr.standards_regime_id = srou.standards_regime_id(+)"
      + " AND sr.standards_regime_id = rip.standards_regime_id(+)"
      + " AND NOT EXISTS (SELECT 1 FROM the.fsp_standards_regime_xref x"
      + " WHERE x.standards_regime_id = sr.standards_regime_id)";
  static final String STANDARDS_LICENSEE = " AND sr.standards_regime_status_code = 'DFT'";
  static final String STANDARDS_DFT_ONLY = " AND ((:status IS NULL OR sr.standards_regime_status_code = :status)"
      + " AND sr.standards_regime_status_code = 'DFT')";
  static final String STANDARDS_NOT_APP = " AND ((:status IS NULL OR sr.standards_regime_status_code = :status)"
      + " AND sr.standards_regime_status_code <> 'APP')";
  static final String STANDARDS_PREAPPROVED = " AND (rip.results_inbox_preview_id > 0)";

  // ── relief (static INSERT) ───────────────────────────────────────────

  static final String RELIEF = "SELECT DISTINCT TO_CHAR(op.admin_district_no) admin_district_no,"
      + " 'Relief' inbox_type, ffc.client_number||' '||ffc.client_locn_code client_desc,"
      + " TO_CHAR(op.opening_id) open_id, NULL opening_amendment_number,"
      + " TO_CHAR(sra.silv_relief_application_id) silv_relief_application_id, NULL opening_amalgamation_id,"
      + " TO_CHAR(rip.results_inbox_preview_id) rip_id,"
      + " DECODE(rip.previewer_comment,NULL,'No','Yes') preview_comment_ind,"
      + " cboa.forest_file_id licence, cboa.cutting_permit_id cp, cboa.timber_mark tm, cboa.cut_block_id cb,"
      + " sra.silv_relief_appl_status_code status, TO_CHAR(sra.submitted_date,'YYYY-MM-DD') submit,"
      + " TO_CHAR(FIRST_VALUE(ssu.standards_regime_id) OVER (PARTITION BY op.opening_id"
      + " ORDER BY ssu.standards_unit_id)) standards_id,"
      + " DECODE(COUNT(ssu.standards_unit_id) OVER (PARTITION BY op.opening_id),0,'N',1,'N','Y') multi_ssu_ind,"
      + " " + OPENING_NUMBER + " opening_number,"
      + " sra.submitted_by_userid submitted_by_userid, TO_CHAR(op.revision_count) op_revision_count"
      + " FROM the.opening op, the.cut_block_open_admin cboa, the.forest_file_client ffc,"
      + " the.results_electronic_submission res, the.stocking_standard_unit ssu,"
      + " the.opening_amendment_history oah, the.activity_treatment_unit atu, the.silv_relief_application sra,"
      + " the.results_inbox_preview rip"
      + " WHERE op.opening_id = ssu.opening_id(+)"
      + " AND op.results_submission_id = res.results_submission_id(+)"
      + " AND op.opening_id = cboa.opening_id(+) AND cboa.opening_prime_licence_ind(+) = 'Y'"
      + " AND atu.opening_id = op.opening_id AND sra.activity_treatment_unit_id = atu.activity_treatment_unit_id"
      + " AND sra.silv_relief_appl_status_code = 'SUB'"
      + " AND (:status IS NULL OR op.opening_status_code = :status OR :status = 'RELIEF')"
      + " AND op.opening_status_code IN ('AMD','SUB','APP')"
      + " AND op.opening_id = oah.opening_id(+)" + LATEST_AMENDMENT
      + " AND cboa.forest_file_id = ffc.forest_file_id(+) AND ffc.forest_file_client_type_code(+) = 'A'"
      + " AND (:district IS NULL OR op.admin_district_no = :district)"
      + " AND (:openingId IS NULL OR op.opening_id = :openingId)"
      + " AND (:grid IS NULL OR LPAD(op.mapsheet_grid,3) = :grid)"
      + " AND (:letter IS NULL OR op.mapsheet_letter = :letter)"
      + " AND (:square IS NULL OR LPAD(op.mapsheet_square,3,'0') = :square)"
      + " AND (:quad IS NULL OR op.mapsheet_quad = :quad)"
      + " AND (:subQuad IS NULL OR op.mapsheet_sub_quad = :subQuad)"
      + " AND (:number4 IS NULL OR LPAD(op.opening_number,4) = :number4)"
      + " AND (:licence IS NULL OR cboa.forest_file_id LIKE (:licence || '%'))"
      + TENURE_CRITERIA
      + " AND (:licOpening IS NULL OR op.licensee_opening_id LIKE (:licOpening || '%'))"
      + " AND ((:client IS NULL OR ffc.client_number = :client) AND (:locn IS NULL OR ffc.client_locn_code = :locn))"
      + XML_CRITERIA
      + " AND (:standardsId IS NULL OR ssu.standards_regime_id = :standardsId)"
      + " AND sra.silv_relief_application_id = rip.silv_relief_application_id(+)"
      + " AND (:preapproved <> 'Y' OR rip.results_inbox_preview_id = rip.results_inbox_preview_id)"
      + " GROUP BY ffc.client_number||' '||ffc.client_locn_code, sra.silv_relief_appl_status_code,"
      + " TO_CHAR(op.opening_id), op.opening_id, sra.silv_relief_application_id, cboa.forest_file_id,"
      + " cboa.cutting_permit_id, cboa.timber_mark, cboa.cut_block_id, TO_CHAR(sra.submitted_date,'YYYY-MM-DD'),"
      + " ssu.standards_regime_id, ssu.standards_unit_id, TO_CHAR(op.revision_count),"
      + " TO_CHAR(cboa.revision_count), op.admin_district_no, " + OPENING_NUMBER + ", sra.submitted_by_userid,"
      + " rip.results_inbox_preview_id, rip.previewer_comment";

  /** p_sort_by 'T': ORDER BY 2, 14, 16, 3. */
  static final String ORDER_TYPE = " ORDER BY inbox_type, status, standards_id, client_desc";
  /** Otherwise: ORDER BY 15, 3, 16, 2 (submit is YYYY-MM-DD text, so chronological). */
  static final String ORDER_SUBMIT = " ORDER BY submit, client_desc, standards_id, inbox_type";

  private final NamedParameterJdbcTemplate jdbc;

  public Inbox201Dao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Every row (legacy kept the whole result in the session form and paged it in the page). */
  public List<Inbox201Row> search(Criteria c) {
    return jdbc.query(sql(c), params(c), Inbox201Dao::row);
  }

  static String sql(Criteria c) {
    List<String> parts = new ArrayList<>();
    parts.add(openingQuery(c, "cut_block_client cbc", CBC_DESC, Q1R_CLIENT, "cbc"));
    parts.add(openingQuery(c, "cut_block_client cbc", CBC_DESC, Q1_CLIENT, "cbc"));
    parts.add(openingQuery(c, "forest_file_client ffc", FFC_DESC, Q2_CLIENT, "ffc"));
    if (c.includeNoTenure()) parts.add(noTenureQuery(c));
    String standards = standardsQuery(c);
    if (standards != null) parts.add(standards);
    return "SELECT * FROM ((" + String.join(" UNION ", parts) + ") UNION ALL (" + RELIEF + "))"
        + ("T".equals(c.sortBy()) ? ORDER_TYPE : ORDER_SUBMIT);
  }

  static String openingQuery(Criteria c, String clientTable, String clientDesc, String clientJoin, String alias) {
    StringBuilder b = new StringBuilder()
        .append(String.format(OPENING_SELECT, clientDesc, "cboa.forest_file_id", "cboa.cutting_permit_id",
            "cboa.timber_mark", "cboa.cut_block_id"))
        .append(String.format(OPENING_FROM, ", the." + clientTable))
        .append(OPENING_JOINS).append(clientJoin).append(OPENING_CRITERIA).append(TENURE_CRITERIA)
        .append(String.format(CLIENT_CRITERIA, alias)).append(XML_CRITERIA);
    optional(b, c, true);
    b.append(String.format(OPENING_GROUP_BY, ", " + clientDesc, TENURE_GROUP));
    return b.toString();
  }

  /** SelectQuery4: no client, licence, CP, TM or CB columns or filters. */
  static String noTenureQuery(Criteria c) {
    StringBuilder b = new StringBuilder()
        .append(String.format(OPENING_SELECT, "NULL", "NULL", "NULL", "NULL", "NULL"))
        .append(String.format(OPENING_FROM, ""))
        .append(OPENING_JOINS).append(Q4_TENURE).append(OPENING_CRITERIA).append(XML_CRITERIA);
    optional(b, c, false);
    b.append(String.format(OPENING_GROUP_BY, "", ", TO_CHAR(cboa.revision_count)"));
    return b.toString();
  }

  private static void optional(StringBuilder b, Criteria c, boolean withLicence) {
    if (c.preapproved()) b.append(PREAPPROVED);
    if (withLicence && c.licenceNo() != null) b.append(LICENCE);
    if (c.licenseeOpeningId() != null) b.append(LICENSEE_OPENING_ID);
    if (c.standardsId() != null) b.append(STANDARDS_EXISTS);
  }

  /** The standards union, or null when it does not apply (opening criteria given, or another type/role). */
  static String standardsQuery(Criteria c) {
    if (!c.includeStandards()) return null;
    String rule;
    if ("L".equals(c.userType())) {
      rule = STANDARDS_LICENSEE;
    } else if ("M".equals(c.userType()) && c.userRole() != null && STANDARDS_DFT_ROLES.contains(c.userRole())) {
      rule = STANDARDS_DFT_ONLY;
    } else if ("M".equals(c.userType()) && c.userRole() != null && STANDARDS_ALL_ROLES.contains(c.userRole())) {
      rule = STANDARDS_NOT_APP;
    } else {
      return null;
    }
    return STANDARDS_SELECT + rule + (c.preapproved() ? STANDARDS_PREAPPROVED : "");
  }

  static MapSqlParameterSource params(Criteria c) {
    return new MapSqlParameterSource("district", c.adminDistrictNo())
        .addValue("openingId", c.openingId())
        .addValue("grid", c.grid())
        .addValue("letter", c.letter())
        .addValue("square", c.square())
        .addValue("quad", c.quad())
        .addValue("subQuad", c.subQuad())
        .addValue("number4", c.number4())
        .addValue("status", c.status())
        .addValue("client", c.clientNumber())
        .addValue("locn", c.clientLocnCode())
        .addValue("licence", c.licenceNo())
        .addValue("cp", c.cuttingPermitId())
        .addValue("tm", c.timberMark())
        .addValue("cb", c.cutBlockId())
        .addValue("licOpening", c.licenseeOpeningId())
        .addValue("xml", c.xmlFileName())
        .addValue("standardsId", c.standardsId())
        .addValue("preapproved", c.preapproved() ? "Y" : "N");
  }

  static Inbox201Row row(ResultSet rs, int i) throws SQLException {
    return new Inbox201Row(rs.getString("admin_district_no"), rs.getString("inbox_type"),
        nz(rs.getString("client_desc")), toLong(rs.getString("open_id")),
        toLong(rs.getString("opening_amendment_number")), toLong(rs.getString("silv_relief_application_id")),
        toLong(rs.getString("opening_amalgamation_id")), nz(rs.getString("rip_id")),
        rs.getString("preview_comment_ind"), nz(rs.getString("licence")), nz(rs.getString("cp")),
        nz(rs.getString("tm")), nz(rs.getString("cb")), nz(rs.getString("status")), nz(rs.getString("submit")),
        nz(rs.getString("standards_id")), nz(rs.getString("multi_ssu_ind")), nz(rs.getString("opening_number")),
        nz(rs.getString("submitted_by_userid")), toLong(rs.getString("op_revision_count")), null);
  }

  static Long toLong(String s) {
    if (s == null || s.isBlank()) return null;
    return new BigDecimal(s.trim()).longValue();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
