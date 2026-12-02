package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The RESULTS505 writes in Java (docs/legacy/plsql-catalog.md "RESULTS_505_STDS_PROPOSAL" SAVE / COPY / SUBMIT /
 * REMOVE / SAVE_BGC_ITEM / REMOVE_BGC_ITEM / SAVE_ATTACHMENT / REMOVE_ATTACHMENT / UPDATE_AUDIT_INFO,
 * "RESULTS_505_SUB_LAYERS", "RESULTS_505_SUB_SPECIES", "RESULTS_COPY_STND_LAYER" copy_layers_505) and the helper
 * functions {@code RESULTS_SREG_USED_BY_SSU} and {@code RESULTS_STANDARDS_LINKED_FSP}. Row changes on the audited
 * tables are passed to {@link AuditService#record} (a no-op unless the service started an event, as the
 * {@code RESULTS_SR*_AR_IUD_TRG} triggers were silent with auditing off). SQL unverified against Oracle.
 */
@Repository
public class Std505Dao {

  static final String REGIME = "STANDARDS_REGIME";
  static final String ORG_UNIT = "STANDARDS_REGIME_ORG_UNIT";
  static final String CLIENT = "STANDARDS_REGIME_CLIENT";
  static final String SITE_SERIES = "STANDARDS_REGIME_SITE_SERIES";
  static final String LAYER = "STANDARDS_REGIME_LAYER";
  static final String SPECIES = "STANDARDS_REGIME_LAYER_SPECIES";

  /** The nine numeric layer columns plus the unit, in the order of {@link LayerValues}. */
  static final List<String> LAYER_DATA = List.of("target_stocking", "min_horizontal_distance",
      "min_pref_stocking_standard", "min_stocking_standard", "residual_basal_area", "min_post_spacing",
      "max_post_spacing", "max_conifer", "hght_relative_to_comp", "tree_size_unit_code");

  private final NamedParameterJdbcTemplate jdbc;
  private final AuditService audit;

  public Std505Dao(NamedParameterJdbcTemplate jdbc, AuditService audit) {
    this.jdbc = jdbc;
    this.audit = audit;
  }

  private static MapSqlParameterSource p(String k, Object v) {
    return new MapSqlParameterSource(k, v);
  }

  // ── helper functions ─────────────────────────────────────────────────

  /** {@code RESULTS_SREG_USED_BY_SSU}: the number of SUs using the regime. */
  public long usedBySsu(long regimeId) {
    Long n = jdbc.queryForObject("SELECT COUNT(opening_id) FROM the.stocking_standard_unit"
        + " WHERE standards_regime_id = :id", p("id", regimeId), Long.class);
    return n == null ? 0 : n;
  }

  /** {@code RESULTS_STANDARDS_LINKED_FSP}: any FSP_STANDARDS_REGIME_XREF row. */
  public boolean linkedToFsp(long regimeId) {
    Long n = jdbc.queryForObject("SELECT COUNT(*) FROM the.fsp_standards_regime_xref WHERE standards_regime_id = :id",
        p("id", regimeId), Long.class);
    return n != null && n > 0;
  }

  /** The org unit numbers of a list that exist in ORG_UNIT (legacy dropped unknown ones). */
  public List<Long> existingOrgUnits(List<Long> nos) {
    if (nos.isEmpty()) return List.of();
    return jdbc.queryForList("SELECT org_unit_no FROM the.org_unit WHERE org_unit_no IN (:nos)", p("nos", nos),
        Long.class);
  }

  /** The client numbers of a list that exist in FOREST_CLIENT. */
  public List<String> existingClients(List<String> numbers) {
    if (numbers.isEmpty()) return List.of();
    return jdbc.queryForList("SELECT client_number FROM the.v_client_public WHERE client_number IN (:nos)",
        p("nos", numbers), String.class);
  }

  /** {@code SIL_GET_CLIENT_NAME}: the client's name, or null. */
  public String clientName(String clientNumber) {
    List<String> r = jdbc.queryForList("SELECT client_name FROM the.v_client_public WHERE client_number = :c",
        p("c", clientNumber), String.class);
    return r.isEmpty() ? null : r.get(0);
  }

  // ── STANDARDS_REGIME ─────────────────────────────────────────────────

  /** The header columns as written by ADD / CHANGE. */
  public record HeaderValues(String name, String objective, String regulationCode, String geographic,
      String effectiveDate, String expiryDate, String regenObligationInd, BigDecimal regenDelay,
      BigDecimal freeGrowEarly, BigDecimal freeGrowLate, BigDecimal noRegenEarly, BigDecimal noRegenLate,
      String additionalStandards, String mofDefaultStandardInd) {
  }

  private static MapSqlParameterSource header(HeaderValues h) {
    return new MapSqlParameterSource("name", h.name()).addValue("obj", h.objective())
        .addValue("reg", h.regulationCode()).addValue("geo", h.geographic()).addValue("eff", h.effectiveDate())
        .addValue("exp", h.expiryDate()).addValue("ind", h.regenObligationInd()).addValue("rd", h.regenDelay())
        .addValue("fge", h.freeGrowEarly()).addValue("fgl", h.freeGrowLate()).addValue("nre", h.noRegenEarly())
        .addValue("nrl", h.noRegenLate()).addValue("add", h.additionalStandards())
        .addValue("def", h.mofDefaultStandardInd());
  }

  /** SAVE / ADD: SR_SEQ, status DFT, revision 1. Returns the new id. */
  public long insertRegime(HeaderValues h, String userId) {
    Long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.sr_seq.NEXTVAL FROM dual", Long.class);
    if (id == null) throw new IllegalStateException("sr_seq returned no value");
    jdbc.update("INSERT INTO the.standards_regime (standards_regime_id, standards_regime_name,"
            + " standards_regime_status_code, standards_objective, silv_statute_code, geographic_description,"
            + " effective_date, expiry_date, regen_obligation_ind, regen_delay_offset_yrs,"
            + " free_growing_early_offset_yrs, free_growing_late_offset_yrs, no_regen_early_offset_yrs,"
            + " no_regen_late_offset_yrs, additional_standards, mof_default_standard_ind, entry_timestamp, entry_userid,"
            + " revision_count, update_timestamp, update_userid)"
            + " VALUES (:id, :name, 'DFT', :obj, :reg, :geo, TO_DATE(:eff, 'YYYY-MM-DD'), TO_DATE(:exp, 'YYYY-MM-DD'),"
            + " :ind, :rd, :fge, :fgl, :nre, :nrl, :add, :def, SYSDATE, :user, 1, SYSDATE, :user)",
        header(h).addValue("id", id).addValue("user", userId));
    audit.record(REGIME, "I", null, regimeRow(id));
    return id;
  }

  /** SAVE / CHANGE: the header columns with the revision check. Returns the row count. */
  public int updateRegime(long regimeId, HeaderValues h, long revisionCount, String userId) {
    Map<String, Object> before = regimeRow(regimeId);
    int n = jdbc.update("UPDATE the.standards_regime SET standards_regime_name = :name, standards_objective = :obj,"
            + " silv_statute_code = :reg, geographic_description = :geo, effective_date = TO_DATE(:eff, 'YYYY-MM-DD'),"
            + " expiry_date = TO_DATE(:exp, 'YYYY-MM-DD'), regen_obligation_ind = :ind, regen_delay_offset_yrs = :rd,"
            + " free_growing_early_offset_yrs = :fge, free_growing_late_offset_yrs = :fgl,"
            + " no_regen_early_offset_yrs = :nre, no_regen_late_offset_yrs = :nrl, additional_standards = :add,"
            + " mof_default_standard_ind = :def, revision_count = revision_count + 1, update_userid = :user,"
            + " update_timestamp = SYSDATE WHERE standards_regime_id = :id AND revision_count = :rc",
        header(h).addValue("id", regimeId).addValue("rc", revisionCount).addValue("user", userId));
    if (n == 1) audit.record(REGIME, "U", before, regimeRow(regimeId));
    return n;
  }

  /** {@code UPDATE_AUDIT_INFO}: the parent-level lock of every child edit (row count 0 = modified). */
  public int updateAuditInfo(long regimeId, long revisionCount, String userId) {
    Map<String, Object> before = regimeRow(regimeId);
    int n = jdbc.update("UPDATE the.standards_regime SET update_userid = :user, update_timestamp = SYSDATE,"
            + " revision_count = revision_count + 1 WHERE standards_regime_id = :id AND revision_count = :rc",
        p("id", regimeId).addValue("rc", revisionCount).addValue("user", userId));
    if (n == 1) audit.record(REGIME, "U", before, regimeRow(regimeId));
    return n;
  }

  /** The 205 Save: only the two dates change (the rest of the header is written back unchanged by legacy SAVE). */
  public int updateDates(long regimeId, String effectiveDate, String expiryDate, long revisionCount, String userId) {
    Map<String, Object> before = regimeRow(regimeId);
    int n = jdbc.update("UPDATE the.standards_regime SET effective_date = TO_DATE(:eff, 'YYYY-MM-DD'),"
            + " expiry_date = TO_DATE(:exp, 'YYYY-MM-DD'), revision_count = revision_count + 1,"
            + " update_userid = :user, update_timestamp = SYSDATE"
            + " WHERE standards_regime_id = :id AND revision_count = :rc",
        p("id", regimeId).addValue("eff", effectiveDate).addValue("exp", expiryDate).addValue("rc", revisionCount)
            .addValue("user", userId));
    if (n == 1) audit.record(REGIME, "U", before, regimeRow(regimeId));
    return n;
  }

  public Map<String, Object> regimeRow(long regimeId) {
    return first(jdbc.queryForList("SELECT * FROM the.standards_regime WHERE standards_regime_id = :id",
        p("id", regimeId)));
  }

  // ── org units and clients ────────────────────────────────────────────

  public List<Long> orgUnitNos(long regimeId) {
    return jdbc.queryForList("SELECT org_unit_no FROM the.standards_regime_org_unit WHERE standards_regime_id = :id",
        p("id", regimeId), Long.class);
  }

  public List<String> clientNumbers(long regimeId) {
    return jdbc.queryForList("SELECT client_number FROM the.standards_regime_client WHERE standards_regime_id = :id",
        p("id", regimeId), String.class);
  }

  public void insertOrgUnit(long regimeId, long orgUnitNo, String userId) {
    jdbc.update("INSERT INTO the.standards_regime_org_unit (standards_regime_id, org_unit_no, entry_timestamp,"
            + " entry_userid, revision_count, update_timestamp, update_userid)"
            + " VALUES (:id, :org, SYSDATE, :user, 1, SYSDATE, :user)",
        p("id", regimeId).addValue("org", orgUnitNo).addValue("user", userId));
    audit.record(ORG_UNIT, "I", null, orgUnitRow(regimeId, orgUnitNo));
  }

  public void deleteOrgUnit(long regimeId, long orgUnitNo) {
    Map<String, Object> before = orgUnitRow(regimeId, orgUnitNo);
    jdbc.update("DELETE FROM the.standards_regime_org_unit WHERE standards_regime_id = :id AND org_unit_no = :org",
        p("id", regimeId).addValue("org", orgUnitNo));
    if (before != null) audit.record(ORG_UNIT, "D", before, null);
  }

  private Map<String, Object> orgUnitRow(long regimeId, long orgUnitNo) {
    return first(jdbc.queryForList("SELECT * FROM the.standards_regime_org_unit WHERE standards_regime_id = :id"
        + " AND org_unit_no = :org", p("id", regimeId).addValue("org", orgUnitNo)));
  }

  public void insertClient(long regimeId, String clientNumber, String userId) {
    jdbc.update("INSERT INTO the.standards_regime_client (standards_regime_id, client_number, entry_timestamp,"
            + " entry_userid, revision_count, update_timestamp, update_userid)"
            + " VALUES (:id, :c, SYSDATE, :user, 1, SYSDATE, :user)",
        p("id", regimeId).addValue("c", clientNumber).addValue("user", userId));
    audit.record(CLIENT, "I", null, clientRow(regimeId, clientNumber));
  }

  public void deleteClient(long regimeId, String clientNumber) {
    Map<String, Object> before = clientRow(regimeId, clientNumber);
    jdbc.update("DELETE FROM the.standards_regime_client WHERE standards_regime_id = :id AND client_number = :c",
        p("id", regimeId).addValue("c", clientNumber));
    if (before != null) audit.record(CLIENT, "D", before, null);
  }

  private Map<String, Object> clientRow(long regimeId, String clientNumber) {
    return first(jdbc.queryForList("SELECT * FROM the.standards_regime_client WHERE standards_regime_id = :id"
        + " AND client_number = :c", p("id", regimeId).addValue("c", clientNumber)));
  }

  // ── REMOVE ───────────────────────────────────────────────────────────

  /**
   * REMOVE steps 1-7: species, layers, org units, clients, attachment rows, site series, then the regime with the
   * revision check. Returns the regime row count (the service rolls back on 0). Not audited: legacy wrote these
   * before its (DFT-only) event.
   */
  public int removeRegime(long regimeId, long revisionCount) {
    MapSqlParameterSource id = p("id", regimeId);
    jdbc.update("DELETE FROM the.standards_regime_layer_species WHERE standards_regime_layer_id IN"
        + " (SELECT standards_regime_layer_id FROM the.standards_regime_layer WHERE standards_regime_id = :id)", id);
    jdbc.update("DELETE FROM the.standards_regime_layer WHERE standards_regime_id = :id", id);
    jdbc.update("DELETE FROM the.standards_regime_org_unit WHERE standards_regime_id = :id", id);
    jdbc.update("DELETE FROM the.standards_regime_client WHERE standards_regime_id = :id", id);
    jdbc.update("DELETE FROM the.standards_regime_attachment WHERE standards_regime_id = :id", id);
    jdbc.update("DELETE FROM the.standards_regime_site_series WHERE standards_regime_id = :id", id);
    return jdbc.update("DELETE FROM the.standards_regime WHERE standards_regime_id = :id AND revision_count = :rc",
        p("id", regimeId).addValue("rc", revisionCount));
  }

  /** Rows that block the delete (no cascade in legacy: ORA-02292). */
  public long preApprovalOrFspRows(long regimeId) {
    Long n = jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM the.results_inbox_preview WHERE standards_regime_id = :id)"
        + " + (SELECT COUNT(*) FROM the.fsp_standards_regime_xref WHERE standards_regime_id = :id) FROM dual",
        p("id", regimeId), Long.class);
    return n == null ? 0 : n;
  }

  // ── COPY ─────────────────────────────────────────────────────────────

  /**
   * COPY: the new regime (DFT, dates / approval / submission / reject note cleared, MoF default left to the column
   * default), the user's org unit if it exists (else every source org unit), the user's client (never the source's),
   * the site series, and each layer with its species. Attachments are not copied. Not audited (legacy: no event).
   */
  public long copy(long sourceId, Long orgUnitNo, String clientNumber, String userId) {
    Long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.sr_seq.NEXTVAL FROM dual", Long.class);
    if (id == null) throw new IllegalStateException("sr_seq returned no value");
    MapSqlParameterSource prm = p("id", id).addValue("src", sourceId).addValue("user", userId);
    jdbc.update("INSERT INTO the.standards_regime (standards_regime_id, additional_standards, approved_by_userid,"
        + " effective_date, entry_timestamp, entry_userid, expiry_date, free_growing_early_offset_yrs,"
        + " free_growing_late_offset_yrs, geographic_description, no_regen_early_offset_yrs, no_regen_late_offset_yrs,"
        + " regen_delay_offset_yrs, regen_obligation_ind, reject_note, revision_count, standards_objective,"
        + " standards_regime_name, standards_regime_status_code, silv_statute_code, submitted_by_userid,"
        + " update_timestamp, update_userid)"
        + " SELECT :id, additional_standards, NULL, NULL, SYSDATE, :user, NULL, free_growing_early_offset_yrs,"
        + " free_growing_late_offset_yrs, geographic_description, no_regen_early_offset_yrs, no_regen_late_offset_yrs,"
        + " regen_delay_offset_yrs, regen_obligation_ind, NULL, 1, standards_objective, standards_regime_name, 'DFT',"
        + " silv_statute_code, NULL, SYSDATE, :user FROM the.standards_regime WHERE standards_regime_id = :src", prm);
    boolean ownOrg = orgUnitNo != null && !jdbc.queryForList("SELECT org_unit_code FROM the.org_unit"
        + " WHERE org_unit_no = :org AND org_unit_code IS NOT NULL", p("org", orgUnitNo), String.class).isEmpty();
    if (ownOrg) {
      jdbc.update("INSERT INTO the.standards_regime_org_unit (standards_regime_id, org_unit_no, entry_timestamp,"
          + " entry_userid, revision_count, update_timestamp, update_userid)"
          + " VALUES (:id, :org, SYSDATE, :user, 1, SYSDATE, :user)", prm.addValue("org", orgUnitNo));
    } else if (orgUnitNo == null) {
      jdbc.update("INSERT INTO the.standards_regime_org_unit (standards_regime_id, org_unit_no, entry_timestamp,"
          + " entry_userid, revision_count, update_timestamp, update_userid)"
          + " SELECT :id, org_unit_no, SYSDATE, :user, 1, SYSDATE, :user FROM the.standards_regime_org_unit"
          + " WHERE standards_regime_id = :src", prm);
    }
    if (clientNumber != null && !clientNumber.isEmpty()) {
      jdbc.update("INSERT INTO the.standards_regime_client (standards_regime_id, client_number, entry_timestamp,"
          + " entry_userid, revision_count, update_timestamp, update_userid)"
          + " VALUES (:id, :c, SYSDATE, :user, 1, SYSDATE, :user)", prm.addValue("c", clientNumber));
    }
    jdbc.update("INSERT INTO the.standards_regime_site_series (bec_region_code, bec_site_series, bec_site_type,"
        + " bec_seral, bgc_phase, bgc_subzone_code, bgc_variant, bgc_zone_code, entry_timestamp, entry_userid,"
        + " revision_count, standard_regime_site_series_id, standards_regime_id, update_timestamp, update_userid)"
        // NEXTVAL is not allowed in a SELECT with ORDER BY (ORA-02287): order in an inline view, so the new
        // ids still follow the source rows' order.
        + " SELECT s.bec_region_code, s.bec_site_series, s.bec_site_type, s.bec_seral, s.bgc_phase,"
        + " s.bgc_subzone_code, s.bgc_variant, s.bgc_zone_code, SYSDATE, :user, 1, the.srss_seq.NEXTVAL, :id,"
        + " SYSDATE, :user FROM (SELECT * FROM the.standards_regime_site_series WHERE standards_regime_id = :src"
        + " ORDER BY standard_regime_site_series_id) s", prm);
    List<Long> layers = jdbc.queryForList("SELECT standards_regime_layer_id FROM the.standards_regime_layer"
        + " WHERE standards_regime_id = :src ORDER BY standards_regime_layer_id", prm, Long.class);
    for (Long src : layers) {
      long layerId = nextLayerId();
      insertLayerCopy(layerId, id, src, null, userId);
      copySpecies(src, layerId, userId);
    }
    return id;
  }

  // ── site series (BGC) ────────────────────────────────────────────────

  /** ADD_BGC_ITEM uniqueness: the same seven values (NVL(col,'!')) on the regime. */
  public boolean bgcExists(long regimeId, BecFields b) {
    Long n = jdbc.queryForObject("SELECT COUNT(*) FROM the.standards_regime_site_series WHERE standards_regime_id = :id"
        + " AND NVL(bgc_zone_code, '!') = NVL(:z, '!') AND NVL(bgc_subzone_code, '!') = NVL(:sz, '!')"
        + " AND NVL(bgc_variant, '!') = NVL(:v, '!') AND NVL(bgc_phase, '!') = NVL(:ph, '!')"
        + " AND NVL(bec_site_series, '!') = NVL(:ss, '!') AND NVL(bec_site_type, '!') = NVL(:st, '!')"
        + " AND NVL(bec_seral, '!') = NVL(:se, '!')", bec(b).addValue("id", regimeId), Long.class);
    return n != null && n > 0;
  }

  private static MapSqlParameterSource bec(BecFields b) {
    return new MapSqlParameterSource("z", nul(b.bgcZoneCode())).addValue("sz", nul(b.bgcSubzoneCode()))
        .addValue("v", nul(b.bgcVariant())).addValue("ph", nul(b.bgcPhase())).addValue("ss", nul(b.becSiteSeriesCd()))
        .addValue("st", nul(b.becSiteSeriesPhaseCd())).addValue("se", nul(b.becSeral()));
  }

  public void insertBgc(long regimeId, BecFields b, String userId) {
    Long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.srss_seq.NEXTVAL FROM dual", Long.class);
    jdbc.update("INSERT INTO the.standards_regime_site_series (standard_regime_site_series_id, standards_regime_id,"
            + " bgc_zone_code, bgc_subzone_code, bgc_variant, bgc_phase, bec_site_series, bec_site_type, bec_seral,"
            + " entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
            + " VALUES (:ss_id, :id, :z, :sz, :v, :ph, :ss, :st, :se, :user, SYSDATE, :user, SYSDATE, 1)",
        bec(b).addValue("ss_id", id).addValue("id", regimeId).addValue("user", userId));
    audit.record(SITE_SERIES, "I", null, bgcRow(id));
  }

  /** CHANGE_BGC_ITEM (no uniqueness check, as legacy); row count {@code < 1} = modified. */
  public int updateBgc(long siteSeriesId, long regimeId, BecFields b, long revisionCount, String userId) {
    Map<String, Object> before = bgcRow(siteSeriesId);
    int n = jdbc.update("UPDATE the.standards_regime_site_series SET standards_regime_id = :id, bgc_zone_code = :z,"
            + " bgc_subzone_code = :sz, bgc_variant = :v, bgc_phase = :ph, bec_site_series = :ss, bec_site_type = :st,"
            + " bec_seral = :se, update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
            + " WHERE standard_regime_site_series_id = :ss_id AND standards_regime_id = :id AND revision_count = :rc",
        bec(b).addValue("ss_id", siteSeriesId).addValue("id", regimeId).addValue("rc", revisionCount)
            .addValue("user", userId));
    if (n == 1) audit.record(SITE_SERIES, "U", before, bgcRow(siteSeriesId));
    return n;
  }

  /** REMOVE_BGC_ITEM; restricted to the regime here (legacy was not). */
  public int deleteBgc(long siteSeriesId, long regimeId, long revisionCount) {
    Map<String, Object> before = bgcRow(siteSeriesId);
    int n = jdbc.update("DELETE FROM the.standards_regime_site_series WHERE standard_regime_site_series_id = :ss_id"
            + " AND standards_regime_id = :id AND revision_count = :rc",
        p("ss_id", siteSeriesId).addValue("id", regimeId).addValue("rc", revisionCount));
    if (n == 1) audit.record(SITE_SERIES, "D", before, null);
    return n;
  }

  private Map<String, Object> bgcRow(Long siteSeriesId) {
    return first(jdbc.queryForList("SELECT * FROM the.standards_regime_site_series"
        + " WHERE standard_regime_site_series_id = :id", p("id", siteSeriesId)));
  }

  // ── attachments (no audit trigger on STANDARDS_REGIME_ATTACHMENT) ────

  /** MIME_TYPE_CODE by code, case-insensitive (the file extension); null when unknown. */
  public String mimeTypeCode(String code) {
    if (code == null || code.isEmpty()) return null;
    return first(jdbc.queryForList("SELECT mime_type_code FROM the.mime_type_code"
        + " WHERE UPPER(mime_type_code) = UPPER(:c)", p("c", code), String.class));
  }

  /** GET_ATTACHMENT_BLOB_FOR_UPDATE insert: SRATTACH_SEQ, the Java GUID, REVISION_COUNT 0 (V202610091457.30). */
  public long insertAttachment(long regimeId, String name, String description, String mimeTypeCode, String guid,
      String userId) {
    Long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.srattach_seq.NEXTVAL FROM dual", Long.class);
    if (id == null) throw new IllegalStateException("srattach_seq returned no value");
    jdbc.update("INSERT INTO the.standards_regime_attachment (standards_regime_attach_id, standards_regime_id,"
            + " attachment_name, attachment_description, mime_type_code, stds_regime_attachment_guid, revision_count,"
            + " entry_userid, entry_timestamp, update_userid, update_timestamp)"
            + " VALUES (:aid, :id, :name, :descr, :mime, HEXTORAW(:guid), 0, :user, SYSDATE, :user, SYSDATE)",
        p("aid", id).addValue("id", regimeId).addValue("name", name).addValue("descr", description)
            .addValue("mime", mimeTypeCode).addValue("guid", guid).addValue("user", userId));
    return id;
  }

  /**
   * CHANGE_ATTACHMENT: the description (and, with a new file, the name, MIME code and GUID), revision-checked.
   * {@code name} null keeps the name and MIME code (the description-only branch).
   */
  public int updateAttachment(long attachId, long regimeId, String name, String description, String mimeTypeCode,
      String guid, long revisionCount, String userId) {
    String set = name == null ? "" : " attachment_name = :name, mime_type_code = :mime,";
    return jdbc.update("UPDATE the.standards_regime_attachment SET" + set + " attachment_description = :descr,"
            + " stds_regime_attachment_guid = HEXTORAW(:guid), update_userid = :user, update_timestamp = SYSDATE,"
            + " revision_count = revision_count + 1 WHERE standards_regime_attach_id = :aid"
            + " AND standards_regime_id = :id AND revision_count = :rc",
        p("aid", attachId).addValue("id", regimeId).addValue("name", name).addValue("descr", description)
            .addValue("mime", mimeTypeCode).addValue("guid", guid).addValue("rc", revisionCount)
            .addValue("user", userId));
  }

  /** REMOVE_ATTACHMENT, revision-checked. */
  public int deleteAttachment(long attachId, long regimeId, long revisionCount) {
    return jdbc.update("DELETE FROM the.standards_regime_attachment WHERE standards_regime_attach_id = :aid"
        + " AND standards_regime_id = :id AND revision_count = :rc",
        p("aid", attachId).addValue("id", regimeId).addValue("rc", revisionCount));
  }

  // ── layers ───────────────────────────────────────────────────────────

  /** The ten layer values as written (numbers parsed; unit as typed). */
  public record LayerValues(BigDecimal targetStocking, BigDecimal minHorizontalDistance,
      BigDecimal minPrefStockingStandard, BigDecimal minStockingStandard, BigDecimal residualBasalArea,
      BigDecimal minPostSpacing, BigDecimal maxPostSpacing, BigDecimal maxConifer, BigDecimal hghtRelativeToComp,
      String treeSizeUnitCode) {

    List<Object> asList() {
      List<Object> l = new ArrayList<>();
      l.add(targetStocking);
      l.add(minHorizontalDistance);
      l.add(minPrefStockingStandard);
      l.add(minStockingStandard);
      l.add(residualBasalArea);
      l.add(minPostSpacing);
      l.add(maxPostSpacing);
      l.add(maxConifer);
      l.add(hghtRelativeToComp);
      l.add(treeSizeUnitCode);
      return l;
    }
  }

  private static MapSqlParameterSource layerValues(LayerValues v) {
    MapSqlParameterSource s = new MapSqlParameterSource();
    List<Object> vals = v.asList();
    for (int i = 0; i < LAYER_DATA.size(); i++) s.addValue("v" + i, vals.get(i));
    return s;
  }

  private static String cols() {
    return String.join(", ", LAYER_DATA);
  }

  private static String binds() {
    StringBuilder b = new StringBuilder();
    for (int i = 0; i < LAYER_DATA.size(); i++) b.append(i == 0 ? "" : ", ").append(":v").append(i);
    return b.toString();
  }

  private long nextLayerId() {
    Long id = jdbc.getJdbcTemplate().queryForObject("SELECT the.srl_seq.NEXTVAL FROM dual", Long.class);
    if (id == null) throw new IllegalStateException("srl_seq returned no value");
    return id;
  }

  /** The regime's layers: id and code, by id. */
  public record LayerRef(long layerId, String code) {
  }

  public List<LayerRef> layerRefs(long regimeId) {
    return jdbc.query("SELECT standards_regime_layer_id, stocking_layer_code FROM the.standards_regime_layer"
            + " WHERE standards_regime_id = :id ORDER BY standards_regime_layer_id", p("id", regimeId),
        (rs, i) -> new LayerRef(rs.getLong(1), rs.getString(2)));
  }

  /** SUB_LAYERS SAVE / ADD: SRL_SEQ, revision 1. Returns the new id. */
  public long insertLayer(long regimeId, String code, LayerValues v, String userId) {
    long id = nextLayerId();
    jdbc.update("INSERT INTO the.standards_regime_layer (standards_regime_layer_id, standards_regime_id,"
            + " stocking_layer_code, " + cols() + ", entry_userid, entry_timestamp, update_userid, update_timestamp,"
            + " revision_count) VALUES (:lid, :id, :code, " + binds() + ", :user, SYSDATE, :user, SYSDATE, 1)",
        layerValues(v).addValue("lid", id).addValue("id", regimeId).addValue("code", code).addValue("user", userId));
    audit.record(LAYER, "I", null, layerRow(id));
    return id;
  }

  /** SUB_LAYERS SAVE / CHANGE: revision-checked; {@code < 1} = modified. */
  public int updateLayer(long layerId, long regimeId, String code, LayerValues v, long revisionCount,
      String userId) {
    Map<String, Object> before = layerRow(layerId);
    StringBuilder set = new StringBuilder();
    for (int i = 0; i < LAYER_DATA.size(); i++) set.append(LAYER_DATA.get(i)).append(" = :v").append(i).append(", ");
    int n = jdbc.update("UPDATE the.standards_regime_layer SET stocking_layer_code = :code, " + set
            + "update_userid = :user, update_timestamp = SYSDATE, revision_count = revision_count + 1"
            + " WHERE standards_regime_layer_id = :lid AND standards_regime_id = :id AND revision_count = :rc",
        layerValues(v).addValue("lid", layerId).addValue("id", regimeId).addValue("code", code)
            .addValue("rc", revisionCount).addValue("user", userId));
    if (n == 1) audit.record(LAYER, "U", before, layerRow(layerId));
    return n;
  }

  /** SUB_LAYERS REMOVE: revision-checked (species are refused by the validators first). */
  public int deleteLayer(long layerId, long regimeId, long revisionCount) {
    Map<String, Object> before = layerRow(layerId);
    int n = jdbc.update("DELETE FROM the.standards_regime_layer WHERE standards_regime_layer_id = :lid"
            + " AND standards_regime_id = :id AND revision_count = :rc",
        p("lid", layerId).addValue("id", regimeId).addValue("rc", revisionCount));
    if (n == 1) audit.record(LAYER, "D", before, null);
    return n;
  }

  /** CONVERT_LAYERS: re-code a layer (I to 4, or the highest uneven layer to I). Not audited (no event). */
  public void recodeLayer(long layerId, String code, String userId) {
    jdbc.update("UPDATE the.standards_regime_layer SET stocking_layer_code = :code, update_userid = :user,"
            + " update_timestamp = SYSDATE, revision_count = revision_count + 1 WHERE standards_regime_layer_id = :lid",
        p("lid", layerId).addValue("code", code).addValue("user", userId));
  }

  /** CONVERT_LAYERS: an empty layer (every value NULL). */
  public void insertEmptyLayer(long regimeId, String code, String userId) {
    jdbc.update("INSERT INTO the.standards_regime_layer (standards_regime_layer_id, standards_regime_id,"
            + " stocking_layer_code, entry_userid, entry_timestamp, update_userid, update_timestamp, revision_count)"
            + " VALUES (the.srl_seq.NEXTVAL, :id, :code, :user, SYSDATE, :user, SYSDATE, 1)",
        p("id", regimeId).addValue("code", code).addValue("user", userId));
  }

  /** CONVERT_LAYERS to single: a dropped layer and its species. */
  public void deleteLayerAndSpecies(long layerId) {
    jdbc.update("DELETE FROM the.standards_regime_layer_species WHERE standards_regime_layer_id = :lid",
        p("lid", layerId));
    jdbc.update("DELETE FROM the.standards_regime_layer WHERE standards_regime_layer_id = :lid", p("lid", layerId));
  }

  /** The layer's preferred / acceptable species counts (Delete Layer validators). */
  public int speciesCount(long layerId, String preferredInd) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.standards_regime_layer_species"
            + " WHERE standards_regime_layer_id = :lid AND preferred_ind = :ind",
        p("lid", layerId).addValue("ind", preferredInd), Integer.class);
    return n == null ? 0 : n;
  }

  /** Whether any species of the layer has no Min Height (Copy Layers T40). */
  public boolean speciesWithoutHeight(long layerId) {
    Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM the.standards_regime_layer_species"
        + " WHERE standards_regime_layer_id = :lid AND min_height IS NULL", p("lid", layerId), Integer.class);
    return n != null && n > 0;
  }

  /**
   * {@code copy_layers_505} for one target code: insert a copy when the regime has no such layer; fill it when it
   * exists and is empty (no values, no species); false when it holds data ({@code layerRecordExists}).
   */
  public boolean copyLayerTo(long regimeId, long focusLayerId, String code, String userId) {
    List<Long> existing = jdbc.queryForList("SELECT standards_regime_layer_id FROM the.standards_regime_layer"
        + " WHERE standards_regime_id = :id AND stocking_layer_code = :code", p("id", regimeId).addValue("code", code),
        Long.class);
    if (existing.isEmpty()) {
      long id = nextLayerId();
      insertLayerCopy(id, regimeId, focusLayerId, code, userId);
      copySpecies(focusLayerId, id, userId);
      audit.record(LAYER, "I", null, layerRow(id));
      for (Map<String, Object> s : speciesRows(id)) audit.record(SPECIES, "I", null, s);
      return true;
    }
    StringBuilder nulls = new StringBuilder();
    for (String c : LAYER_DATA) nulls.append(" AND srl.").append(c).append(" IS NULL");
    List<Long> empty = jdbc.queryForList("SELECT srl.standards_regime_layer_id FROM the.standards_regime_layer srl"
            + " WHERE srl.standards_regime_id = :id AND srl.stocking_layer_code = :code" + nulls
            + " AND NOT EXISTS (SELECT 1 FROM the.standards_regime_layer_species srls"
            + " WHERE srls.standards_regime_layer_id = srl.standards_regime_layer_id)",
        p("id", regimeId).addValue("code", code), Long.class);
    if (existing.size() != 1 || empty.size() != 1) return false;
    long target = empty.get(0);
    Map<String, Object> before = layerRow(target);
    StringBuilder set = new StringBuilder();
    for (String c : LAYER_DATA) set.append(set.isEmpty() ? "" : ", ").append(c);
    jdbc.update("UPDATE the.standards_regime_layer SET (" + set + ", update_userid, update_timestamp) = (SELECT "
            + set + ", :user, SYSDATE FROM the.standards_regime_layer WHERE standards_regime_layer_id = :focus),"
            + " revision_count = revision_count + 1 WHERE standards_regime_layer_id = :lid",
        p("lid", target).addValue("focus", focusLayerId).addValue("user", userId));
    audit.record(LAYER, "U", before, layerRow(target));
    copySpecies(focusLayerId, target, userId);
    for (Map<String, Object> s : speciesRows(target)) audit.record(SPECIES, "I", null, s);
    return true;
  }

  /** INSERT ... SELECT of a layer's values under a new id ({@code code} null keeps the source code). */
  private void insertLayerCopy(long newLayerId, long regimeId, long sourceLayerId, String code, String userId) {
    jdbc.update("INSERT INTO the.standards_regime_layer (standards_regime_layer_id, standards_regime_id,"
            + " stocking_layer_code, " + cols() + ", entry_userid, entry_timestamp, update_userid, update_timestamp,"
            + " revision_count) SELECT :lid, :id, NVL(:code, stocking_layer_code), " + cols()
            + ", :user, SYSDATE, :user, SYSDATE, 1 FROM the.standards_regime_layer WHERE standards_regime_layer_id = :src",
        p("lid", newLayerId).addValue("id", regimeId).addValue("code", code).addValue("src", sourceLayerId)
            .addValue("user", userId));
  }

  /** INSERT ... SELECT of a layer's species (order, code, preferred, min height) onto another layer. */
  private void copySpecies(long sourceLayerId, long targetLayerId, String userId) {
    jdbc.update("INSERT INTO the.standards_regime_layer_species (standards_regime_layer_id, species_order,"
            + " silv_tree_species_code, preferred_ind, min_height, entry_userid, entry_timestamp, update_userid,"
            + " update_timestamp, revision_count) SELECT :lid, species_order, silv_tree_species_code, preferred_ind,"
            + " min_height, :user, SYSDATE, :user, SYSDATE, 1 FROM the.standards_regime_layer_species"
            + " WHERE standards_regime_layer_id = :src",
        p("lid", targetLayerId).addValue("src", sourceLayerId).addValue("user", userId));
  }

  public Map<String, Object> layerRow(long layerId) {
    return first(jdbc.queryForList("SELECT * FROM the.standards_regime_layer WHERE standards_regime_layer_id = :lid",
        p("lid", layerId)));
  }

  // ── species ──────────────────────────────────────────────────────────

  private List<Map<String, Object>> speciesRows(long layerId) {
    return jdbc.queryForList("SELECT * FROM the.standards_regime_layer_species WHERE standards_regime_layer_id = :lid",
        p("lid", layerId));
  }

  /** The species row (any list), or null. */
  public Map<String, Object> speciesRow(long layerId, String code) {
    return first(jdbc.queryForList("SELECT * FROM the.standards_regime_layer_species"
        + " WHERE standards_regime_layer_id = :lid AND silv_tree_species_code = :code",
        p("lid", layerId).addValue("code", code)));
  }

  /** {@code NVL(MAX(species_order), 0) + 1} over the layer's list. */
  public int nextSpeciesOrder(long layerId, String preferredInd) {
    Integer n = jdbc.queryForObject("SELECT NVL(MAX(species_order), 0) + 1 FROM the.standards_regime_layer_species"
        + " WHERE standards_regime_layer_id = :lid AND preferred_ind = :ind",
        p("lid", layerId).addValue("ind", preferredInd), Integer.class);
    return n == null ? 1 : n;
  }

  public void insertSpecies(long layerId, String code, BigDecimal minHeight, int order, String preferredInd,
      String userId) {
    jdbc.update("INSERT INTO the.standards_regime_layer_species (silv_tree_species_code, standards_regime_layer_id,"
            + " min_height, species_order, preferred_ind, entry_timestamp, entry_userid, update_timestamp,"
            + " update_userid, revision_count) VALUES (:code, :lid, :h, :ord, :ind, SYSDATE, :user, SYSDATE, :user, 1)",
        p("lid", layerId).addValue("code", code).addValue("h", minHeight).addValue("ord", order)
            .addValue("ind", preferredInd).addValue("user", userId));
    audit.record(SPECIES, "I", null, speciesRow(layerId, code));
  }

  /** SUB_SPECIES CHANGE: code (when it changed) and min height, revision-checked; {@code < 1} = modified. */
  public int updateSpecies(long layerId, String oldCode, String newCode, BigDecimal minHeight, String preferredInd,
      long revisionCount, String userId) {
    Map<String, Object> before = speciesRow(layerId, oldCode);
    int n = jdbc.update("UPDATE the.standards_regime_layer_species SET silv_tree_species_code = :new, min_height = :h,"
            + " update_timestamp = SYSDATE, update_userid = :user, revision_count = revision_count + 1"
            + " WHERE standards_regime_layer_id = :lid AND silv_tree_species_code = :old AND preferred_ind = :ind"
            + " AND revision_count = :rc",
        p("lid", layerId).addValue("new", newCode).addValue("old", oldCode).addValue("h", minHeight)
            .addValue("ind", preferredInd).addValue("rc", revisionCount).addValue("user", userId));
    if (n == 1) audit.record(SPECIES, "U", before, speciesRow(layerId, newCode));
    return n;
  }

  /** SUB_SPECIES REMOVE, revision-checked; returns the row count. */
  public int deleteSpecies(long layerId, String code, String preferredInd, long revisionCount) {
    Map<String, Object> before = speciesRow(layerId, code);
    int n = jdbc.update("DELETE FROM the.standards_regime_layer_species WHERE standards_regime_layer_id = :lid"
            + " AND silv_tree_species_code = :code AND preferred_ind = :ind AND revision_count = :rc",
        p("lid", layerId).addValue("code", code).addValue("ind", preferredInd).addValue("rc", revisionCount));
    if (n == 1) audit.record(SPECIES, "D", before, null);
    return n;
  }

  /**
   * The re-order after a species delete: every row of the list after the deleted one moves up one (legacy's loop
   * started at order 0 and decremented the wrong rows; fixed, see report).
   */
  public void closeSpeciesGap(long layerId, String preferredInd, int deletedOrder, String userId) {
    List<Map<String, Object>> after = jdbc.queryForList("SELECT * FROM the.standards_regime_layer_species"
            + " WHERE standards_regime_layer_id = :lid AND preferred_ind = :ind AND species_order > :ord"
            + " ORDER BY species_order",
        p("lid", layerId).addValue("ind", preferredInd).addValue("ord", deletedOrder));
    for (Map<String, Object> row : after) {
      String code = (String) row.get("SILV_TREE_SPECIES_CODE");
      jdbc.update("UPDATE the.standards_regime_layer_species SET species_order = species_order - 1,"
              + " update_timestamp = SYSDATE, update_userid = :user, revision_count = revision_count + 1"
              + " WHERE standards_regime_layer_id = :lid AND silv_tree_species_code = :code",
          p("lid", layerId).addValue("code", code).addValue("user", userId));
      audit.record(SPECIES, "U", row, speciesRow(layerId, code));
    }
  }

  // ── shared ───────────────────────────────────────────────────────────

  private static <T> T first(List<T> rows) {
    return rows.isEmpty() ? null : rows.get(0);
  }

  private static String nul(String s) {
    return s == null || s.isEmpty() ? null : s;
  }
}
