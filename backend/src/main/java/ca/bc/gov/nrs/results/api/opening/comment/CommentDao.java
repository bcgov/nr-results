package ca.bc.gov.nrs.results.api.opening.comment;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.opening.write.AuditColumns;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Table-level SQL of {@code RESULTS_130_COMMENT_SUMMARY}, {@code RESULTS_131_COMMENT_LIST},
 * {@code RESULTS_132_COMMENT_EDITOR} and {@code RESULTS_GET_CMT_TYPE_SRC_XREF}
 * (nr-mof-db PACKAGE_BODIES V9.00790-V9.00792, FUNCTIONS V10.01462;
 * docs/legacy/plsql-catalog.md §2.10). None of these tables is audited and
 * the packages switched auditing off, so no audit rows are written.
 */
@Repository
public class CommentDao {

  /** The opening header columns shared by the opening, SU and activity variants of the GETs. */
  private static final String OPENING_HEADER_SELECT =
      "SELECT ou.org_unit_code || ' - ' || ou.org_unit_name AS org_description, ffc.client_number,"
          + " ffc.client_locn_code AS client_locn, vcp.client_name,"
          + " o.mapsheet_grid || o.mapsheet_letter || ' ' || o.mapsheet_square || ' ' || o.mapsheet_quad"
          + " || DECODE(o.mapsheet_quad, NULL, NULL, '.') || o.mapsheet_sub_quad || ' ' || o.opening_number"
          + " AS opening_no,"
          + " cboa.forest_file_id, cboa.cutting_permit_id, cboa.cut_block_id, o.open_category_code AS open_category,"
          + " osc.description AS status, o.opening_locn_name, o.opening_id";

  private static final String OPENING_HEADER_FROM =
      " FROM the.opening o"
          + " JOIN the.org_unit ou ON o.admin_district_no = ou.org_unit_no"
          + " JOIN the.cut_block_open_admin cboa ON cboa.opening_id = o.opening_id"
          + "  AND cboa.opening_prime_licence_ind = 'Y'"
          + " LEFT JOIN the.forest_file_client ffc ON ffc.forest_file_id = cboa.forest_file_id"
          + "  AND ffc.forest_file_client_type_code = 'A'"
          + " LEFT JOIN the.opening_status_code osc ON osc.opening_status_code = o.opening_status_code"
          + " LEFT JOIN the.v_client_public vcp ON vcp.client_number = ffc.client_number";

  private static final String ROW_SELECT =
      "SELECT sc.silviculture_comment_id, sc.silv_comment_type_code AS silv_comment_type,"
          + " TO_CHAR(sc.comment_date, 'YYYY-MM-DD') AS comment_date, sc.comment_text"
          + " FROM the.silviculture_comment sc";

  /**
   * Legacy ordered by the {@code comment_date} text (day precision) for OPEN
   * and SU, by the date for RSLT and PROJ, with no tie-breaker. The date then
   * the id gives the same day order and a stable order within a day.
   */
  private static final String ROW_ORDER = " ORDER BY sc.comment_date, sc.silviculture_comment_id";

  private final NamedParameterJdbcTemplate jdbc;
  private final ClientDao clients;

  public CommentDao(NamedParameterJdbcTemplate jdbc, ClientDao clients) {
    this.jdbc = jdbc;
    this.clients = clients;
  }

  // ── headers ──────────────────────────────────────────────────────────

  /** GET header, opening variant ({@code WHERE o.opening_id = p_opening_id}). */
  public List<CommentHeader> openingHeader(long openingId) {
    return jdbc.query(OPENING_HEADER_SELECT + ", NULL AS standards_unit_id" + OPENING_HEADER_FROM
            + " WHERE o.opening_id = :id",
        new MapSqlParameterSource("id", openingId), (rs, i) -> header(rs));
  }

  /** GET header, SU variant (joined through STOCKING_STANDARD_UNIT; adds its standards unit id). */
  public List<CommentHeader> stockingUnitHeader(long stockingStandardUnitId) {
    return jdbc.query(OPENING_HEADER_SELECT + ", ssu.standards_unit_id" + OPENING_HEADER_FROM
            + " JOIN the.stocking_standard_unit ssu ON ssu.opening_id = o.opening_id"
            + " WHERE ssu.stocking_standard_unit_id = :id",
        new MapSqlParameterSource("id", stockingStandardUnitId), (rs, i) -> header(rs));
  }

  /** GET header, activity variant (joined through ACTIVITY_TREATMENT_UNIT). */
  public List<CommentHeader> activityHeader(long activityTreatmentUnitId) {
    return jdbc.query(OPENING_HEADER_SELECT + ", NULL AS standards_unit_id" + OPENING_HEADER_FROM
            + " JOIN the.activity_treatment_unit atu ON atu.opening_id = o.opening_id"
            + " WHERE atu.activity_treatment_unit_id = :id",
        new MapSqlParameterSource("id", activityTreatmentUnitId), (rs, i) -> header(rs));
  }

  /**
   * GET header, project variant: org unit, contractor, {@code sil_get_client_name},
   * {@code build_project_id} (base || fiscal year || org unit code || sequence,
   * NULL unless all four are set) and the project status description.
   */
  public List<CommentHeader> projectHeader(long silvicultureProjectId) {
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT o.org_unit_code || ' - ' || o.org_unit_name AS org_description, sp.client_number,"
            + " CASE WHEN sp.silv_base_code IS NOT NULL AND sp.fiscal_year IS NOT NULL"
            + "  AND o.org_unit_code IS NOT NULL AND sp.project_sequence IS NOT NULL"
            + "  THEN sp.silv_base_code || TO_CHAR(sp.fiscal_year) || o.org_unit_code || sp.project_sequence END"
            + " AS project_id, stat.description AS status"
            + " FROM the.silviculture_project sp"
            + " JOIN the.org_unit o ON o.org_unit_no = sp.org_unit_no"
            + " JOIN the.silv_project_status_code stat ON stat.silv_project_status_code = sp.silv_project_status_code"
            + " WHERE sp.silviculture_project_id = :id",
        new MapSqlParameterSource("id", silvicultureProjectId));
    return rows.stream().map(r -> {
      String client = (String) r.get("CLIENT_NUMBER");
      String name = client == null ? null : clients.clientName(client);
      return new CommentHeader(nz(r.get("ORG_DESCRIPTION")), nz(client), "", nz(name), "", "", "", "", "", "",
          nz(r.get("STATUS")), "", "", nz(r.get("PROJECT_ID")));
    }).toList();
  }

  private static CommentHeader header(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new CommentHeader(nz(rs.getString("org_description")), nz(rs.getString("client_number")),
        nz(rs.getString("client_locn")), nz(rs.getString("client_name")), nz(rs.getString("opening_id")),
        nz(rs.getString("opening_no")), nz(rs.getString("forest_file_id")), nz(rs.getString("cutting_permit_id")),
        nz(rs.getString("cut_block_id")), nz(rs.getString("open_category")), nz(rs.getString("status")),
        nz(rs.getString("opening_locn_name")), nz(rs.getString("standards_unit_id")), "");
  }

  // ── RESULTS130 ───────────────────────────────────────────────────────

  /**
   * RESULTS_130_COMMENT_SUMMARY.GET {@code P_RESULTS}: OPEN types having a
   * comment on the opening ('Yes'), UNION ALL the other OPEN types of
   * SILV_COMMENT_XREF ('No'). Legacy had no ORDER BY; each part is ordered by
   * type code here (register R21 style).
   */
  public List<CommentViews.TypeIndicator> summaryTypes(long openingId) {
    String withComments =
        "SELECT DISTINCT sctc.silv_comment_type_code AS silv_comment_type, sctc.description"
            + " FROM the.silv_comment_xref scx, the.opening_comment_link ocl, the.silviculture_comment sc,"
            + " the.silv_comment_type_code sctc"
            + " WHERE ocl.opening_id = :id AND scx.silv_comment_source_code = 'OPEN'"
            + " AND sc.silv_comment_source_code = 'OPEN' AND sc.silviculture_comment_id = ocl.silviculture_comment_id"
            + " AND scx.silv_comment_type_code = sc.silv_comment_type_code"
            + " AND sc.silv_comment_type_code = sctc.silv_comment_type_code";
    String without =
        "SELECT DISTINCT sctc.silv_comment_type_code AS silv_comment_type, sctc.description"
            + " FROM the.silv_comment_xref scx, the.silv_comment_type_code sctc"
            + " WHERE scx.silv_comment_source_code = 'OPEN'"
            + " AND scx.silv_comment_type_code = sctc.silv_comment_type_code"
            + " AND scx.silv_comment_type_code NOT IN (SELECT scx2.silv_comment_type_code"
            + "  FROM the.silv_comment_xref scx2, the.opening_comment_link ocl, the.silviculture_comment sc"
            + "  WHERE ocl.opening_id = :id AND scx2.silv_comment_source_code = 'OPEN'"
            + "  AND sc.silv_comment_source_code = 'OPEN' AND sc.silviculture_comment_id = ocl.silviculture_comment_id"
            + "  AND scx2.silv_comment_type_code = sc.silv_comment_type_code)";
    String sql = "SELECT silv_comment_type, description, comment_ind FROM ("
        + "SELECT silv_comment_type, description, 'Yes' AS comment_ind, 1 AS part FROM (" + withComments + ")"
        + " UNION ALL "
        + "SELECT silv_comment_type, description, 'No' AS comment_ind, 2 AS part FROM (" + without + ")"
        + ") ORDER BY part, silv_comment_type";
    return jdbc.query(sql, new MapSqlParameterSource("id", openingId),
        (rs, i) -> new CommentViews.TypeIndicator(rs.getString("silv_comment_type"), nz(rs.getString("description")),
            rs.getString("comment_ind")));
  }

  // ── RESULTS131 ───────────────────────────────────────────────────────

  /**
   * RESULTS_131_COMMENT_LIST.GET {@code P_RESULTS} by source; any other source
   * opened no cursor (no rows).
   */
  public List<CommentViews.Row> list(CommentOwner owner, String type) {
    MapSqlParameterSource p = new MapSqlParameterSource("type", type);
    String sql;
    String source = owner.source() == null ? "" : owner.source();
    switch (source) {
      case CommentOwner.OPEN -> {
        sql = ROW_SELECT + ", the.opening_comment_link ocl WHERE ocl.opening_id = :key"
            + " AND ocl.silviculture_comment_id = sc.silviculture_comment_id AND sc.silv_comment_source_code = 'OPEN'"
            + (type == null ? "" : " AND sc.silv_comment_type_code = :type");
        p.addValue("key", owner.openingId());
      }
      case CommentOwner.SU -> {
        if (CommentOwner.MILESTONE_TYPE.equals(type)) {
          sql = ROW_SELECT + ", the.stocking_milestone_cmt_link smcl WHERE sc.silv_comment_type_code = 'MILSTONE'"
              + " AND smcl.stocking_standard_unit_id = :key AND smcl.silviculture_comment_id = sc.silviculture_comment_id"
              + " AND smcl.silv_milestone_type_code = :milestone AND sc.silv_comment_source_code = 'SU'";
          p.addValue("milestone", owner.silvMilestoneType());
        } else {
          sql = ROW_SELECT + ", the.stocking_comment_link scl WHERE scl.stocking_standard_unit_id = :key"
              + " AND scl.silviculture_comment_id = sc.silviculture_comment_id AND sc.silv_comment_source_code = 'SU'"
              + (type == null ? "" : " AND sc.silv_comment_type_code = :type");
        }
        p.addValue("key", owner.stockingStandardUnitId());
      }
      case CommentOwner.RSLT -> {
        sql = ROW_SELECT + ", the.activity_tu_comment_link atcl WHERE atcl.activity_treatment_unit_id = :key"
            + " AND atcl.silviculture_comment_id = sc.silviculture_comment_id AND sc.silv_comment_source_code = 'RSLT'"
            + (type == null ? "" : " AND sc.silv_comment_type_code = :type");
        p.addValue("key", owner.activityTreatmentUnitId());
      }
      case CommentOwner.PROJ -> {
        sql = ROW_SELECT + ", the.silv_project_comment_link spcl WHERE spcl.silviculture_project_id = :key"
            + " AND spcl.silviculture_comment_id = sc.silviculture_comment_id AND sc.silv_comment_source_code = 'PROJ'"
            + (type == null ? "" : " AND sc.silv_comment_type_code = :type");
        p.addValue("key", owner.silvicultureProjectId());
      }
      default -> {
        return List.of();
      }
    }
    return jdbc.query(sql + ROW_ORDER, p, (rs, i) -> new CommentViews.Row(rs.getLong("silviculture_comment_id"),
        rs.getString("silv_comment_type"), nz(rs.getString("comment_date")), nz(rs.getString("comment_text"))));
  }

  /**
   * {@code RESULTS_GET_CMT_TYPE_SRC_XREF(source, type)}: the source code when
   * the combination is in SILV_COMMENT_XREF, else null.
   */
  public String commentTypeSourceXref(String source, String type) {
    List<String> r = jdbc.queryForList(
        "SELECT silv_comment_source_code FROM the.silv_comment_xref"
            + " WHERE silv_comment_source_code = :src AND silv_comment_type_code = :type",
        new MapSqlParameterSource("src", source).addValue("type", type), String.class);
    return r.isEmpty() ? null : r.get(0);
  }

  /**
   * The descriptions of opening statuses RET and AMG (legacy getSaveAllowed
   * compared the header status description with them).
   */
  public List<String> lockedStatusDescriptions() {
    return jdbc.queryForList("SELECT description FROM the.opening_status_code"
        + " WHERE opening_status_code IN ('RET', 'AMG')", new MapSqlParameterSource(), String.class);
  }

  // ── RESULTS132 ───────────────────────────────────────────────────────

  /** {@code SELECT description FROM silv_comment_type_code WHERE code = :type} (0 or 1 rows). */
  public List<String> typeDescription(String type) {
    return jdbc.queryForList("SELECT description FROM the.silv_comment_type_code WHERE silv_comment_type_code = :t",
        new MapSqlParameterSource("t", type), String.class);
  }

  /** A comment row: COMMENT_DATE ('YYYY-MM-DD'), UPDATE_USERID, COMMENT_TEXT, REVISION_COUNT. */
  public List<Map<String, Object>> comment(long commentId) {
    return jdbc.queryForList("SELECT TO_CHAR(comment_date, 'YYYY-MM-DD') AS comment_date, update_userid,"
            + " comment_text, revision_count FROM the.silviculture_comment WHERE silviculture_comment_id = :id",
        new MapSqlParameterSource("id", commentId));
  }

  /** True when the comment is linked to the owner (the link table of its source and type). */
  public boolean linked(CommentOwner owner, String type, long commentId) {
    LinkKey k = LinkKey.of(owner, type);
    if (k == null) return false;
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM " + k.table + " WHERE silviculture_comment_id = :id AND "
        + k.where, k.params.addValue("id", commentId), Integer.class);
    return n != null && n > 0;
  }

  /** {@code silvc_seq.NEXTVAL}. */
  public long nextCommentId() {
    Long id = jdbc.queryForObject("SELECT the.silvc_seq.NEXTVAL FROM dual", new MapSqlParameterSource(), Long.class);
    if (id == null) throw new IllegalStateException("silvc_seq returned no value");
    return id;
  }

  /**
   * ADD's comment insert: comment_date = SYSDATE, revision_count = 1, entry and
   * update userid = the user, both timestamps SYSDATE.
   */
  public void insertComment(long id, String source, String type, String text, UserContext user) {
    jdbc.update("INSERT INTO the.silviculture_comment (silviculture_comment_id, comment_date,"
            + " silv_comment_source_code, silv_comment_type_code, comment_text, " + AuditColumns.INSERT_COLUMNS + ")"
            + " VALUES (:id, SYSDATE, :src, :type, :text, " + AuditColumns.INSERT_VALUES + ")",
        AuditColumns.forInsert(user).addValue("id", id).addValue("src", source).addValue("type", type)
            .addValue("text", text));
  }

  /** ADD's link insert, after the comment (the link's FK needs it). */
  public void insertLink(CommentOwner owner, String type, long commentId) {
    LinkKey k = LinkKey.of(owner, type);
    if (k == null) throw new IllegalArgumentException("No link table for " + owner + " / " + type);
    jdbc.update("INSERT INTO " + k.table + " (" + String.join(", ", k.params.getParameterNames())
            + ", silviculture_comment_id) VALUES (:" + String.join(", :", k.params.getParameterNames()) + ", :id)",
        k.params.addValue("id", commentId));
  }

  /** REMOVE's link delete ({@code WHERE silviculture_comment_id AND owner key}); returns the row count. */
  public int deleteLink(CommentOwner owner, String type, long commentId) {
    LinkKey k = LinkKey.of(owner, type);
    if (k == null) return 0;
    return jdbc.update("DELETE FROM " + k.table + " WHERE silviculture_comment_id = :id AND " + k.where,
        k.params.addValue("id", commentId));
  }

  /** REMOVE's comment delete (no revision check, as legacy); returns the row count. */
  public int deleteComment(long commentId) {
    return jdbc.update("DELETE FROM the.silviculture_comment WHERE silviculture_comment_id = :id",
        new MapSqlParameterSource("id", commentId));
  }

  /** The link table and owner key of a source/type (ADD/REMOVE branch selection), or null. */
  static final class LinkKey {
    final String table;
    final String where;
    final MapSqlParameterSource params;

    private LinkKey(String table, MapSqlParameterSource params) {
      this.table = table;
      this.params = params;
      this.where = String.join(" AND ", java.util.Arrays.stream(params.getParameterNames())
          .map(n -> n + " = :" + n).toList());
    }

    static LinkKey of(CommentOwner o, String type) {
      String source = o.source() == null ? "" : o.source();
      return switch (source) {
        case CommentOwner.OPEN -> o.openingId() == null ? null
            : new LinkKey("the.opening_comment_link", new MapSqlParameterSource("opening_id", o.openingId()));
        case CommentOwner.SU -> {
          if (o.stockingStandardUnitId() == null) yield null;
          if (CommentOwner.MILESTONE_TYPE.equals(type)) {
            yield o.silvMilestoneType() == null ? null : new LinkKey("the.stocking_milestone_cmt_link",
                new MapSqlParameterSource("stocking_standard_unit_id", o.stockingStandardUnitId())
                    .addValue("silv_milestone_type_code", o.silvMilestoneType()));
          }
          yield new LinkKey("the.stocking_comment_link",
              new MapSqlParameterSource("stocking_standard_unit_id", o.stockingStandardUnitId()));
        }
        case CommentOwner.RSLT -> o.activityTreatmentUnitId() == null ? null
            : new LinkKey("the.activity_tu_comment_link",
                new MapSqlParameterSource("activity_treatment_unit_id", o.activityTreatmentUnitId()));
        case CommentOwner.PROJ -> o.silvicultureProjectId() == null ? null
            : new LinkKey("the.silv_project_comment_link",
                new MapSqlParameterSource("silviculture_project_id", o.silvicultureProjectId()));
        default -> null;
      };
    }
  }

  private static String nz(Object s) {
    return s == null ? "" : s.toString();
  }
}
