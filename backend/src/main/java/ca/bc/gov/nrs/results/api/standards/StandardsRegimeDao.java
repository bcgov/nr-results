package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.opening.stocking.common.FspIdList;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Bgc;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Client;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Header;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Layer;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Layers;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.OrgUnit;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Species;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Direct table access replacing the read side of RESULTS_505_STDS_PROPOSAL.GET, RESULTS_505_SUB_LAYERS /
 * RESULTS_505_SUB_SPECIES GET, the APPROVE / REJECT writes, and RESULTS_206_STANDARDS.GET
 * (docs/legacy/plsql-catalog.md §2.9). SQL unverified against Oracle (no database in this environment).
 */
@Repository
public class StandardsRegimeDao {

  /**
   * P_STANDARDS_CURSOR. The RESULTS_INBOX_PREVIEW outer join duplicated the row when several pre-approvals existed;
   * the first row is used (legacy took the first fetched).
   */
  static final String HEADER_SQL = "SELECT sr.standards_regime_id, sr.standards_regime_name, sr.standards_objective,"
      + " ssc.silv_statute_code regulation_code, ssc.description regulation_description, sr.geographic_description,"
      + " sr.standards_regime_status_code, srsc.description status_description,"
      + " TO_CHAR(sr.effective_date, 'YYYY-MM-DD') effective_date, TO_CHAR(sr.expiry_date, 'YYYY-MM-DD') expiry_date,"
      + " sr.regen_obligation_ind, TO_CHAR(sr.regen_delay_offset_yrs) regen_delay_offset_yrs,"
      + " TO_CHAR(sr.free_growing_early_offset_yrs) free_growing_early_offset_yrs,"
      + " TO_CHAR(sr.free_growing_late_offset_yrs) free_growing_late_offset_yrs,"
      + " TO_CHAR(sr.no_regen_early_offset_yrs) no_regen_early_offset_yrs,"
      + " TO_CHAR(sr.no_regen_late_offset_yrs) no_regen_late_offset_yrs, sr.additional_standards, sr.reject_note,"
      + " sr.submitted_by_userid, TO_CHAR(rip.results_inbox_preview_id) rip_id, sr.mof_default_standard_ind,"
      + " sr.update_userid, sr.revision_count"
      + " FROM the.standards_regime sr, the.standards_regime_status_code srsc, the.silv_statute_code ssc,"
      + " the.results_inbox_preview rip"
      + " WHERE sr.standards_regime_status_code = srsc.standards_regime_status_code"
      + " AND sr.standards_regime_id = :id"
      + " AND sr.silv_statute_code = ssc.silv_statute_code(+)"
      + " AND sr.standards_regime_id = rip.standards_regime_id(+)";

  /** {@code RESULTS_GET_FSP_ID_LIST}: the XREF rows in access order (see {@link FspIdList}). */
  static final String FSP_XREF_SQL = "SELECT x.fsp_id FROM the.fsp_standards_regime_xref x"
      + " WHERE x.standards_regime_id = :id ORDER BY x.ROWID";

  /** {@code RESULTS_FSP_AMD_NUM(fsp)}. */
  static final String FSP_AMD_NUM_SQL = "SELECT MAX(f.fsp_amendment_number) FROM the.forest_stewardship_plan f"
      + " WHERE f.fsp_id = :fspId AND f.fsp_status_code IN ('APP', 'INE')";

  static final String ORG_UNITS_SQL = "SELECT srou.org_unit_no, ou.org_unit_code, ou.org_unit_name"
      + " FROM the.standards_regime_org_unit srou, the.org_unit ou"
      + " WHERE srou.standards_regime_id = :id AND srou.org_unit_no = ou.org_unit_no ORDER BY ou.org_unit_code";

  /** No ORDER BY in legacy; the client number gives a stable order. */
  static final String CLIENTS_SQL = "SELECT fc.client_number, fc.client_name, ca.client_acronym"
      + " FROM the.standards_regime_client src, the.v_client_public fc, the.client_acronym ca"
      + " WHERE src.standards_regime_id = :id AND src.client_number = fc.client_number"
      + " AND src.client_number = ca.client_number(+) ORDER BY fc.client_number";

  static final String ATTACHMENTS_SQL = "SELECT sra.standards_regime_attach_id, sra.attachment_name,"
      + " sra.attachment_description, sra.mime_type_code, RAWTOHEX(sra.stds_regime_attachment_guid) guid,"
      + " sra.revision_count FROM the.standards_regime_attachment sra"
      + " WHERE sra.standards_regime_id = :id ORDER BY sra.standards_regime_attach_id";

  static final String BGC_SQL = "SELECT standard_regime_site_series_id, bgc_zone_code, bgc_subzone_code, bgc_variant,"
      + " bgc_phase, bec_site_series, bec_site_type, bec_seral, revision_count FROM the.standards_regime_site_series"
      + " WHERE standards_regime_id = :id ORDER BY standard_regime_site_series_id";

  /** The GET layer cursor: the first layer row per code. */
  static final String LAYER_IDS_SQL = "SELECT stocking_layer_code, MIN(standards_regime_layer_id) layer_id"
      + " FROM the.standards_regime_layer WHERE standards_regime_id = :id GROUP BY stocking_layer_code";

  static final String LAYER_SQL = "SELECT standards_regime_layer_id, stocking_layer_code,"
      + " TO_CHAR(target_stocking) target_stocking, TO_CHAR(min_horizontal_distance, 'fm90.0') min_horizontal_distance,"
      + " TO_CHAR(min_pref_stocking_standard) min_pref_stocking_standard,"
      + " TO_CHAR(min_stocking_standard) min_stocking_standard, TO_CHAR(residual_basal_area) residual_basal_area,"
      + " TO_CHAR(min_post_spacing) min_post_spacing, TO_CHAR(max_post_spacing) max_post_spacing,"
      + " TO_CHAR(max_conifer) max_conifer, TO_CHAR(hght_relative_to_comp) hght_relative_to_comp,"
      + " tree_size_unit_code, revision_count FROM the.standards_regime_layer"
      + " WHERE standards_regime_id = :id AND standards_regime_layer_id = :layerId AND stocking_layer_code = :code";

  static final String SPECIES_SQL = "SELECT srls.silv_tree_species_code,"
      + " srls.silv_tree_species_code || ' - ' || UPPER(stsc.description) species_description,"
      + " TO_CHAR(srls.min_height) min_height, srls.revision_count"
      + " FROM the.standards_regime_layer_species srls, the.silv_tree_species_code stsc"
      + " WHERE srls.standards_regime_layer_id = :layerId"
      + " AND srls.silv_tree_species_code = stsc.silv_tree_species_code AND srls.preferred_ind = :ind"
      + " ORDER BY srls.species_order";

  /** RESULTS_206_STANDARDS.GET. */
  static final String OPENING_SUS_SQL = "SELECT standards_unit_id, standards_regime_id FROM the.stocking_standard_unit"
      + " WHERE opening_id = :openingId ORDER BY standards_unit_id";

  private final NamedParameterJdbcTemplate jdbc;

  public StandardsRegimeDao(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  private static MapSqlParameterSource id(long regimeId) {
    return new MapSqlParameterSource("id", regimeId);
  }

  public Optional<Header> header(long regimeId) {
    List<Header> rows = jdbc.query(HEADER_SQL, id(regimeId), (rs, n) -> header(rs, ""));
    if (rows.isEmpty()) return Optional.empty();
    String fspIdList = String.join(",", fspIds(regimeId).stream().map(String::valueOf).toList());
    return Optional.of(rows.get(0).withFspIdList(fspIdList));
  }

  private static Header header(ResultSet rs, String fspIdList) throws SQLException {
    return new Header(rs.getLong("standards_regime_id"), fspIdList, s(rs, "standards_regime_name"),
        s(rs, "standards_objective"), s(rs, "regulation_code"), s(rs, "regulation_description"),
        s(rs, "geographic_description"), s(rs, "standards_regime_status_code"), s(rs, "status_description"),
        s(rs, "effective_date"), s(rs, "expiry_date"), s(rs, "regen_obligation_ind"),
        s(rs, "regen_delay_offset_yrs"), s(rs, "free_growing_early_offset_yrs"),
        s(rs, "free_growing_late_offset_yrs"), s(rs, "no_regen_early_offset_yrs"),
        s(rs, "no_regen_late_offset_yrs"), s(rs, "additional_standards"), s(rs, "reject_note"),
        s(rs, "submitted_by_userid"), s(rs, "rip_id"), s(rs, "mof_default_standard_ind"), s(rs, "update_userid"),
        rs.getLong("revision_count"));
  }

  /** RESULTS_GET_FSP_ID_LIST: the first four XREF rows, sorted by FSP id. */
  public List<Long> fspIds(long regimeId) {
    List<Long> all = jdbc.queryForList(FSP_XREF_SQL, id(regimeId), Long.class);
    return FspIdList.firstFourSorted(all, Long::longValue);
  }

  /** RESULTS_FSP_AMD_NUM, or null. */
  public Long fspAmendmentNumber(long fspId) {
    return jdbc.queryForObject(FSP_AMD_NUM_SQL, new MapSqlParameterSource("fspId", fspId), Long.class);
  }

  public List<OrgUnit> orgUnits(long regimeId) {
    return jdbc.query(ORG_UNITS_SQL, id(regimeId),
        (rs, n) -> new OrgUnit(rs.getLong("org_unit_no"), s(rs, "org_unit_code"), s(rs, "org_unit_name")));
  }

  public List<Client> clients(long regimeId) {
    return jdbc.query(CLIENTS_SQL, id(regimeId),
        (rs, n) -> new Client(s(rs, "client_number"), s(rs, "client_name"), s(rs, "client_acronym")));
  }

  /** One attachment row, with the object key (RAWTOHEX of the GUID). */
  public record AttachmentRow(long attachId, String name, String description, String mimeTypeCode, String guid,
      long revisionCount) {
  }

  public List<AttachmentRow> attachments(long regimeId) {
    return jdbc.query(ATTACHMENTS_SQL, id(regimeId), (rs, n) -> new AttachmentRow(
        rs.getLong("standards_regime_attach_id"), s(rs, "attachment_name"), s(rs, "attachment_description"),
        s(rs, "mime_type_code"), rs.getString("guid"), rs.getLong("revision_count")));
  }

  public List<Bgc> bgcZones(long regimeId) {
    return jdbc.query(BGC_SQL, id(regimeId), (rs, n) -> new Bgc(rs.getLong("standard_regime_site_series_id"),
        s(rs, "bgc_zone_code"), s(rs, "bgc_subzone_code"), s(rs, "bgc_variant"), s(rs, "bgc_phase"),
        s(rs, "bec_site_series"), s(rs, "bec_site_type"), s(rs, "bec_seral"), rs.getLong("revision_count")));
  }

  /** The GET layer flags: single only when none of 1-4 exists. */
  public Layers layers(long regimeId) {
    Map<String, Long> ids = new java.util.HashMap<>();
    jdbc.query(LAYER_IDS_SQL, id(regimeId), rs -> {
      ids.put(rs.getString("stocking_layer_code"), rs.getLong("layer_id"));
    });
    boolean multi = ids.containsKey("1") || ids.containsKey("2") || ids.containsKey("3") || ids.containsKey("4");
    return new Layers(multi ? null : ids.get("I"), ids.get("1"), ids.get("2"), ids.get("3"), ids.get("4"));
  }

  /** RESULTS_505_SUB_LAYERS GET; NO_DATA_FOUND (legacy error ignored by handleGet) gives an empty layer. */
  public Layer layer(long regimeId, Long layerId, String code) {
    if (layerId == null) return Layer.empty(code);
    return jdbc.query(LAYER_SQL, id(regimeId).addValue("layerId", layerId).addValue("code", code),
        (rs, n) -> new Layer(rs.getLong("standards_regime_layer_id"), s(rs, "stocking_layer_code"),
            s(rs, "target_stocking"), s(rs, "min_horizontal_distance"), s(rs, "min_pref_stocking_standard"),
            s(rs, "min_stocking_standard"), s(rs, "residual_basal_area"), s(rs, "min_post_spacing"),
            s(rs, "max_post_spacing"), s(rs, "max_conifer"), s(rs, "hght_relative_to_comp"),
            s(rs, "tree_size_unit_code"), rs.getLong("revision_count")))
        .stream().findFirst().orElse(Layer.empty(code));
  }

  /** RESULTS_505_SUB_SPECIES GET for one list (Y preferred, N acceptable). */
  public List<Species> species(Long layerId, String preferredInd) {
    if (layerId == null) return List.of();
    return jdbc.query(SPECIES_SQL, new MapSqlParameterSource("layerId", layerId).addValue("ind", preferredInd),
        (rs, n) -> new Species(s(rs, "silv_tree_species_code"), s(rs, "species_description"), s(rs, "min_height"),
            rs.getLong("revision_count")));
  }

  // ── writes (APPROVE / REJECT) ───────────────────────────────────────

  /**
   * APPROVE step 3: status APP, reject note cleared, the dates, approved date/user, revision + 1, with the revision
   * check. Returns the row count.
   */
  public int approve(long regimeId, String effectiveDate, String expiryDate, long revisionCount, String userId) {
    return jdbc.update("UPDATE the.standards_regime SET standards_regime_status_code = 'APP', reject_note = NULL,"
            + " effective_date = TO_DATE(:eff, 'YYYY-MM-DD'), expiry_date = TO_DATE(:exp, 'YYYY-MM-DD'),"
            + " approved_date = SYSDATE, approved_by_userid = :userId, update_timestamp = SYSDATE,"
            + " update_userid = :userId, revision_count = revision_count + 1"
            + " WHERE standards_regime_id = :id AND revision_count = :rc",
        id(regimeId).addValue("eff", blankToNull(effectiveDate)).addValue("exp", blankToNull(expiryDate))
            .addValue("userId", userId).addValue("rc", revisionCount));
  }

  /** REJECT step 3: status DFT, the reject note and dates; SUBMITTED_* / APPROVED_* are kept (legacy). */
  public int reject(long regimeId, String effectiveDate, String expiryDate, String rejectNote, long revisionCount,
      String userId) {
    return jdbc.update("UPDATE the.standards_regime SET standards_regime_status_code = 'DFT', reject_note = :note,"
            + " effective_date = TO_DATE(:eff, 'YYYY-MM-DD'), expiry_date = TO_DATE(:exp, 'YYYY-MM-DD'),"
            + " update_timestamp = SYSDATE, update_userid = :userId, revision_count = revision_count + 1"
            + " WHERE standards_regime_id = :id AND revision_count = :rc",
        id(regimeId).addValue("note", blankToNull(rejectNote)).addValue("eff", blankToNull(effectiveDate))
            .addValue("exp", blankToNull(expiryDate)).addValue("userId", userId).addValue("rc", revisionCount));
  }

  /** SUBMIT: status SUB, submitted by / date, with the revision check. Returns the row count. */
  public int submit(long regimeId, long revisionCount, String userId) {
    return jdbc.update("UPDATE the.standards_regime SET standards_regime_status_code = 'SUB',"
            + " submitted_by_userid = :userId, submitted_date = SYSDATE, update_userid = :userId,"
            + " update_timestamp = SYSDATE, revision_count = revision_count + 1"
            + " WHERE standards_regime_id = :id AND revision_count = :rc",
        id(regimeId).addValue("rc", revisionCount).addValue("userId", userId));
  }

  /** APPROVE / REJECT step 4: {@code DELETE RESULTS_INBOX_PREVIEW WHERE STANDARDS_REGIME_ID = id}. */
  public int deletePreApprovals(long regimeId) {
    return jdbc.update("DELETE FROM the.results_inbox_preview WHERE standards_regime_id = :id", id(regimeId));
  }

  /** The full STANDARDS_REGIME row locked for the transaction (audit "before"), or null when it is gone. */
  public Map<String, Object> lockRow(long regimeId) {
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT * FROM the.standards_regime WHERE standards_regime_id = :id FOR UPDATE", id(regimeId));
    return rows.isEmpty() ? null : rows.get(0);
  }

  /** The full STANDARDS_REGIME row (audit "after"). */
  public Map<String, Object> readRow(long regimeId) {
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT * FROM the.standards_regime WHERE standards_regime_id = :id", id(regimeId));
    return rows.isEmpty() ? null : rows.get(0);
  }

  // ── RESULTS206 ──────────────────────────────────────────────────────

  /** One RESULTS206 row: the SU and its regime ({@code STOCKING_STANDARD_UNIT_ID} in legacy, a regime id). */
  public record OpeningSu(long standardsUnitId, Long standardsRegimeId) {
  }

  public List<OpeningSu> openingSus(long openingId) {
    return jdbc.query(OPENING_SUS_SQL, new MapSqlParameterSource("openingId", openingId), (rs, n) -> {
      long regime = rs.getLong("standards_regime_id");
      return new OpeningSu(rs.getLong("standards_unit_id"), rs.wasNull() ? null : regime);
    });
  }

  private static String s(ResultSet rs, String col) throws SQLException {
    String v = rs.getString(col);
    return v == null ? "" : v;
  }

  private static String blankToNull(String v) {
    return v == null || v.isBlank() ? null : v.trim();
  }
}
