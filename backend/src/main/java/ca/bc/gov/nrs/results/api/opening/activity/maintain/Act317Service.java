package ca.bc.gov.nrs.results.api.opening.activity.maintain;

import ca.bc.gov.nrs.results.api.audit.OracleText;
import ca.bc.gov.nrs.results.api.codes.CodeListService;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuAudit;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuPa;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuRecord;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.activity.AtuValidator;
import ca.bc.gov.nrs.results.api.opening.tombstone.Tombstone;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS317 Maintain Activity Detail (legacy {@code Results317MntActRsltsAction} + {@code RESULTS_317_MNT_ACT_RSLTS}
 * GET / SAVE / REMOVE, nr-mof-db {@code PACKAGE_BODIES/V9.00812}; docs/legacy/screens.md A317;
 * docs/activities.md §3-4). The ATU itself goes through the activities core ({@link AtuDraft}, {@link AtuValidator},
 * {@link AtuStore}, {@link AtuAudit}); the plant stock through {@link Act317PlantStock}.
 *
 * <p>Changes from legacy (register candidates, see the final report):
 * <ul>
 *   <li>REMOVE stamps the milestone / CBOA recalculation with the acting user (legacy never called
 *       {@code set_update_userid}, V9.00812 547-548, so they carried the ATU's previous {@code UPDATE_USERID}).</li>
 *   <li>The project-status {@code ~W} warning no longer skips the plant stock save and the OPENING update: legacy
 *       deleted the activity's plant stock (step 10), skipped the re-insert (step 11) and still committed, so the
 *       stock was lost.</li>
 *   <li>The Save / Delete button rule ({@code Results317ButtonManager.getUserPermission}) and the field locks
 *       (base, planned fields, project id) are enforced on the server (S9).</li>
 * </ul>
 */
@Service
public class Act317Service {

  public static final String SCREEN = "RESULTS317MNTACTRSLTSACTION";
  static final String PROJECT_ORG = "results.web.usr.database.record.projectId";
  static final String PROJECT_STATUS_UPDATED = "results.web.warning.project.status.updated";
  static final String SAVE_SUCCESS = "results.web.warning.save.success";
  static final String DELETE_SUCCESS = "results.web.warning.delete.success";

  /** {@code Results317MntActRsltsForm.dfFormatted} (formatCosts after GET). */
  private static final String COST_FORMAT = "##,###,###.##";

  /** Who is calling: the legacy user plus the two role facts 317's managers used. */
  public record Caller(UserContext user, boolean systemAdmin, boolean projectUpdate) {
    /** {@code Results317FieldManager.getProjectIdEnabled}. */
    public boolean projectIdEnabled() {
      return projectUpdate || systemAdmin;
    }
  }

  private final AtuReader reader;
  private final AtuValidator validator;
  private final AtuStore store;
  private final AtuAudit atuAudit;
  private final Act317Dao dao;
  private final Act317PlantStock plantStock;
  private final OpeningWriteSupport writes;
  private final TombstoneService tombstones;
  private final CodeListService codes;
  private final StoredObjects objects;
  private final MessageSource messages;
  private final Clock clock;

  @Autowired
  public Act317Service(AtuReader reader, AtuValidator validator, AtuStore store, AtuAudit atuAudit, Act317Dao dao,
      Act317PlantStock plantStock, OpeningWriteSupport writes, TombstoneService tombstones, CodeListService codes,
      StoredObjects objects, MessageSource messages) {
    this(reader, validator, store, atuAudit, dao, plantStock, writes, tombstones, codes, objects, messages,
        Clock.systemDefaultZone());
  }

  Act317Service(AtuReader reader, AtuValidator validator, AtuStore store, AtuAudit atuAudit, Act317Dao dao,
      Act317PlantStock plantStock, OpeningWriteSupport writes, TombstoneService tombstones, CodeListService codes,
      StoredObjects objects, MessageSource messages, Clock clock) {
    this.reader = reader;
    this.validator = validator;
    this.store = store;
    this.atuAudit = atuAudit;
    this.dao = dao;
    this.plantStock = plantStock;
    this.writes = writes;
    this.tombstones = tombstones;
    this.codes = codes;
    this.objects = objects;
    this.messages = messages;
    this.clock = clock;
  }

  // ── GET ───────────────────────────────────────────────────────────────

  /** A blank activity (315 Add Activity): the tombstone view check, then the user's flags. */
  @Transactional(readOnly = true)
  public Act317Views.Screen blank(long openingId, Caller c) {
    Tombstone t = tombstones.requireViewable(openingId, c.user());
    return new Act317Views.Screen(openingId, null, userPermission(c, t), c.projectIdEnabled(), false, List.of());
  }

  /**
   * {@code handleGet} + {@code RESULTS_317_MNT_ACT_RSLTS.GET}: the tombstone view check, then the activity. An id
   * that is not an activity of this opening is "Another user has modified this data" (legacy showed a blank form).
   */
  @Transactional(readOnly = true)
  public Act317Views.Screen screen(long openingId, long atuId, Caller c) {
    Tombstone t = tombstones.requireViewable(openingId, c.user());
    return load(openingId, require(openingId, atuId), t, c, List.of());
  }

  // ── SAVE ──────────────────────────────────────────────────────────────

  /**
   * Save ({@code handleSave}; {@code RESULTS_317_MNT_ACT_RSLTS.SAVE} steps 1-13, V9.00812 286-516): key check and
   * write fence; the button rule; the form (locks, forceFormats) and its Java validators; the project org unit
   * check; the UPD event for an updatable status; the ATU through the core; the project status warning; the plant
   * stock replaced; the OPENING touched (no revision check); the fresh screen with "Save successful.".
   *
   * @param atuId null to add
   */
  @Transactional
  public Act317Views.Screen save(long openingId, Long atuId, Act317Requests.Save req, Caller c) {
    UserContext user = c.user();
    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    Tombstone t = tombstones.requireViewable(openingId, user);
    requirePermission(c, t);
    AtuRecord stored = atuId == null ? null : require(openingId, atuId);
    Act317Views.Activity loaded = stored == null ? null : activity(stored);
    Act317Form f = Act317Form.of(req, loaded, c.projectIdEnabled());
    throwIfAny(Act317FormRules.validate(f, t.narArea(), new Act317FormRules.Codes(codes::list, loaded),
        LocalDate.now(clock)));

    // Step 1: the project's org unit must be the opening's (processing carries on; errors roll back at the end).
    List<RuleViolation> pkg = new ArrayList<>();
    Long orgUnitNo = longOf(t.keys().orgUnitNo());
    String projectId = f.projectId().isEmpty() ? null : f.projectId();
    if (orgUnitNo != null && projectId != null) {
      String code = dao.orgUnitCode(orgUnitNo);
      String part = Act317PlantStock.substr(projectId, 7, 3);
      if (code != null && part != null && !code.equals(part)) pkg.add(RuleViolation.error(PROJECT_ORG));
    }
    // Steps 2-3.
    atuAudit.updateEventIfUpdatable(openingId, op.openingStatusCode(), user.userId());
    // Step 4.
    String resultsInd = f.completionDate().isEmpty() ? "N" : "Y";
    BigDecimal actPlanted = "Y".equals(resultsInd) && "PL".equals(f.silvBaseCode()) && atuId != null
        ? dao.actualPlanted(atuId) : null;
    // Step 5.
    String oldStatus = reader.projectStatusOf(projectId);
    // Steps 6-8.
    AtuDraft d = draft(openingId, atuId, orgUnitNo, f, stored, resultsInd, actPlanted);
    if (atuId != null) d.revisionCount(req.revisionCount());
    List<RuleViolation> atuErrors = validator.validate(d);
    if (!atuErrors.isEmpty()) throw new BusinessRuleException(concat(pkg, atuErrors));
    try {
      if (atuId == null) store.add(d, user);
      else store.change(d, user);
    } catch (BusinessRuleException e) {
      throw new BusinessRuleException(concat(pkg, e.getViolations()));
    }
    throwIfAny(pkg);
    long id = d.activityTreatmentUnitId();
    // Step 9.
    List<UiMessage> msgs = new ArrayList<>();
    String newStatus = reader.projectStatusOf(projectId);
    if (oldStatus != null && newStatus != null && !oldStatus.equals(newStatus)) {
      msgs.add(UiMessage.info(text(PROJECT_STATUS_UPDATED)));
    }
    // Steps 10-11 (run even with the warning: fix, see the class comment).
    if (f.planting()) plantStock.deleteFor(id, resultsInd);
    if (!f.rows().isEmpty()) plantStock.save(id, resultsInd, stocks(f), user);
    // Step 12.
    touchOpening(openingId, user);
    msgs.add(UiMessage.info(text(SAVE_SUCCESS)));
    return load(openingId, require(openingId, id), t, c, msgs);
  }

  /**
   * The SAVE setters (V9.00812 342-397) on {@code results_atu.init} + {@code set_activity_treatment_unit_id}.
   * Values legacy held only in the session form (silviculture project, project unit, pruning species, unit of
   * measure, unit bid price) come from the stored activity.
   */
  AtuDraft draft(long openingId, Long atuId, Long orgUnitNo, Act317Form f, AtuRecord stored, String resultsInd,
      BigDecimal actPlanted) {
    AtuDraft d = AtuDraft.create().activityTreatmentUnitId(atuId)
        .set(AtuColumn.ORG_UNIT_NO, orgUnitNo)
        .set(AtuColumn.OPENING_ID, openingId)
        .projectId(f.projectId())
        .set(AtuColumn.SILVICULTURE_PROJECT_ID, stored == null ? null : stored.silvicultureProjectId())
        .set(AtuColumn.PROJECT_UNIT_ID, stored == null ? null : stored.projectUnitId())
        .set(AtuColumn.ACTIVITY_LICENSEE_ID, f.licenseeId())
        .set(AtuColumn.SILV_BASE_CODE, f.silvBaseCode())
        .set(AtuColumn.RESULTS_IND, resultsInd)
        .pa(AtuPa.TECHNIQUE_CODE, f.silvTechniqueCode())
        .pa(AtuPa.METHOD_CODE, f.silvMethodCode())
        .pa(AtuPa.OBJECTIVE_CODE_1, f.silvObjectiveCode1())
        .pa(AtuPa.OBJECTIVE_CODE_2, f.silvObjectiveCode2())
        .pa(AtuPa.OBJECTIVE_CODE_3, f.silvObjectiveCode3())
        .pa(AtuPa.FUND_SRCE_CODE, f.silvFundSourceCode())
        .pa(AtuPa.SURVEY_NUM_PLOTS, num(f.surveyNumPlots(), "surveyNumPlots", "Survey Number Plots"));
    if ("Y".equals(resultsInd)) {
      d.pa(AtuPa.TREATMENT_AMOUNT, num(f.treatmentAmount(), "treatmentAmount", "Treated Amount"))
          .pa(AtuPa.TREATMENT_COST, num(f.actualTreatmentCost(), "actualTreatmentCost", "Actual Costs ($)"))
          .pa(AtuPa.COMPLETION_DATE, date(f.completionDate()));
    } else {
      d.pa(AtuPa.TREATMENT_AMOUNT, num(f.plannedTreatmentAmount(), "plannedTreatmentAmount", "Planned Amount"))
          .pa(AtuPa.TREATMENT_COST, num(f.plannedTreatmentCost(), "plannedTreatmentCost", "Planned Costs ($)"))
          .pa(AtuPa.COMPLETION_DATE, date(f.plannedDate()));
    }
    return d.set(AtuColumn.TARGET_PREPARED_SPOTS, num(f.targetPreparedSpots(), "targetPreparedSpots",
            "Target Prepared Spots Per Ha"))
        .set(AtuColumn.PRUNING_MIN_CROWN_PCT, num(f.pruningMinCrownPct(), "pruningMinCrownPct", "Minimum % Live Crown"))
        .set(AtuColumn.PRUNE_HEIGHT, num(f.pruneHeight(), "pruneHeight", "Prune Height"))
        .set(AtuColumn.STEMS_TO_PRUNE, num(f.stemsToPrune(), "stemsToPrune", "Stems per Ha to Prune"))
        .set(AtuColumn.TOTAL_STEMS_PER_HA, num(f.totalStemsPerHa(), "totalStemsPerHa", "Total Stems per Ha"))
        .set(AtuColumn.SILV_TREE_SPECIES_CODE, stored == null ? null : stored.silvTreeSpeciesCode())
        .set(AtuColumn.MIN_ACCEPTABLE_DENSITY, num(f.minAcceptableDensity(), "minAcceptableDensity",
            "Minimum Accept. Density"))
        .set(AtuColumn.INTER_TREE_MIN_DISTANCE, num(f.interTreeMinDistance(), "interTreeMinDistance",
            "Minimum Accept. Inter-tree Spacing"))
        .set(AtuColumn.INTER_TREE_TARGET_DISTANCE, num(f.interTreeTargetDistance(), "interTreeTargetDistance",
            "Inter-tree Spacing"))
        .set(AtuColumn.INTER_TREE_VARIATION, num(f.interTreeVariation(), "interTreeVariation",
            "Inter-tree Distance Variation"))
        .set(AtuColumn.MAX_TREES_PER_PLOT, num(f.maxTreesPerPlot(), "maxTreesPerPlot", "Allowable Trees Per Plot"))
        .set(AtuColumn.MAX_TREES_PER_HA, num(f.maxTreesPerHa(), "maxTreesPerHa", "Allowable Trees Per Ha"))
        .set(AtuColumn.SURVEY_MIN_PLOTS_PER_STRATUM, num(f.surveyMinPlotsPerStratum(), "surveyMinPlotsPerStratum",
            "Survey Minimum Plots Per Stratum"))
        .set(AtuColumn.ACT_PLANTED_NO, actPlanted)
        .set(AtuColumn.SILV_ACTIVITY_MEASUREMENT_CODE, stored == null ? null : stored.silvActivityMeasurementCode())
        .set(AtuColumn.UNIT_BID_PRICE, stored == null ? null : stored.unitBidPrice())
        .set(AtuColumn.FIA_PROJECT_ID, f.fiaProjectId());
  }

  /** The grid rows as the 317 SAVE set them on {@code RESULTS_PLANTING_RSLT}. */
  List<Act317PlantStock.Stock> stocks(Act317Form f) {
    List<Act317PlantStock.Stock> out = new ArrayList<>();
    for (Act317Form.Row r : f.rows()) {
      String cbst = r.climateBasedSeedXferInd().isBlank() ? "N" : r.climateBasedSeedXferInd();
      out.add(Act317PlantStock.Stock.of(r.silvTreeSpeciesCode(),
          num(r.numberPlanted(), "plantingStock", "Number Planted"),
          num(r.plantedNoBeyondXferLimit(), "plantingStock", "Number Beyond Transfer Limit"), cbst,
          num(r.bidPricePerTree(), "plantingStock", "Bid Price Per Tree"), r.seedlotNumber(), r.sparRequestId()));
    }
    return out;
  }

  // ── REMOVE ────────────────────────────────────────────────────────────

  /**
   * Delete ({@code handleDelete} + {@code RESULTS_317_MNT_ACT_RSLTS.REMOVE}, V9.00812 525-585): key check and write
   * fence; the button rule; the UPD event for an updatable status; PL / DS plant stock deleted first (audited);
   * {@code validate_remove}; {@code RESULTS_ATU.remove} (acting user, see the class comment); the DEL event; the
   * OPENING touched; map-image objects deleted after commit.
   */
  @Transactional
  public Act317Views.Deleted delete(long openingId, long atuId, Act317Requests.Delete req, Caller c) {
    UserContext user = c.user();
    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    Tombstone t = tombstones.requireViewable(openingId, user);
    requirePermission(c, t);
    AtuRecord r = require(openingId, atuId);
    atuAudit.updateEventIfUpdatable(openingId, op.openingStatusCode(), user.userId());
    if ("PL".equals(r.silvBaseCode()) || "DS".equals(r.silvBaseCode())) plantStock.deleteAll(atuId);
    AtuDraft d = AtuDraft.of(r).revisionCount(req.revisionCount());
    throwIfAny(validator.validateRemove(d));
    List<String> keys = store.remove(d, user);
    atuAudit.deleteEvent(openingId, atuId, r.silvBaseCode(), user.userId());
    touchOpening(openingId, user);
    keys.forEach(objects::deleteAfterCommit);
    return new Act317Views.Deleted(openingId, atuId, List.of(UiMessage.info(text(DELETE_SUCCESS))));
  }

  // ── shared ────────────────────────────────────────────────────────────

  /**
   * {@code Results317ButtonManager.getUserPermission}: System Admin, or district jurisdiction over the opening's
   * org unit ({@code getHasDistJurisdiction}: only a district-level user is limited, to their own district), or a
   * client number.
   */
  static boolean userPermission(Caller c, Tombstone t) {
    UserContext u = c.user();
    if (c.systemAdmin() || u.hasClient()) return true;
    if (!"D".equals(u.orgLevel())) return true;
    return u.orgUnitNo() != null && u.orgUnitNo().toString().equals(t.keys().orgUnitNo());
  }

  private static void requirePermission(Caller c, Tombstone t) {
    if (!userPermission(c, t)) {
      throw new AccessDeniedException("RESULTS317 Save/Delete needs System Admin, district jurisdiction or a client");
    }
  }

  /** The activity of this opening, else "Another user has modified this data" (deleted or another opening's). */
  AtuRecord require(long openingId, long atuId) {
    AtuRecord r = reader.find(atuId).orElse(null);
    if (r == null || !Objects.equals(r.openingId(), openingId)) {
      throw new BusinessRuleException(RevisionCheck.modified2());
    }
    return r;
  }

  /** SAVE step 12 / REMOVE step 7: no revision check; 0 rows is {@code record.modified} (no arguments). */
  private void touchOpening(long openingId, UserContext user) {
    if (dao.touchOpening(openingId, user.userId()) != 1) {
      throw new BusinessRuleException(RuleViolation.error(RevisionCheck.MODIFIED));
    }
  }

  private Act317Views.Screen load(long openingId, AtuRecord r, Tombstone t, Caller c, List<UiMessage> msgs) {
    Act317Views.Activity a = activity(r);
    boolean stockBlocks = !a.plantingStock().isEmpty() && a.revisionCount() != null;
    return new Act317Views.Screen(openingId, a, userPermission(c, t), c.projectIdEnabled(), stockBlocks, msgs);
  }

  /** GET's OUT parameters (V9.00812 86-215) as the Java bean held them, costs formatted ({@code formatCosts}). */
  Act317Views.Activity activity(AtuRecord r) {
    long id = r.activityTreatmentUnitId();
    List<Act317Views.StockRow> stock = new ArrayList<>();
    if (r.resultsInd() != null) {
      for (Map<String, Object> row : dao.stock(id, r.resultsInd())) stock.add(stockRow(row));
    }
    return new Act317Views.Activity(id, nz(r.activityLicenseeId()),
        nz(reader.projectIdOf(r.silvicultureProjectId())), nz(r.silvBaseCode()), str(r.pa(AtuPa.TECHNIQUE_CODE)),
        str(r.pa(AtuPa.METHOD_CODE)), str(r.pa(AtuPa.OBJECTIVE_CODE_1)), str(r.pa(AtuPa.OBJECTIVE_CODE_2)),
        str(r.pa(AtuPa.OBJECTIVE_CODE_3)), str(r.pa(AtuPa.FUND_SRCE_CODE)), day(r.atuCompletionDate()),
        day(r.plannedDate()), nz(r.resultsInd()), cost(r.actualTreatmentCost()), cost(r.plannedTreatmentCost()),
        str(r.treatmentAmount()), str(r.plannedTreatmentAmount()), nz(r.silvActivityMeasurementCode()),
        nz(r.fiaProjectId()), str(r.actPlantedNo()), dao.hasCommentLinks(id) ? "Y" : "N", reader.mapRenderInd(id),
        str(r.targetPreparedSpots()), str(r.pruningMinCrownPct()), str(r.stemsToPrune()), str(r.totalStemsPerHa()),
        str(r.pruneHeight()), str(r.minAcceptableDensity()), str(r.interTreeMinDistance()),
        str(r.interTreeTargetDistance()), str(r.interTreeVariation()), str(r.maxTreesPerPlot()),
        str(r.maxTreesPerHa()), str(r.pa(AtuPa.SURVEY_NUM_PLOTS)), str(r.surveyMinPlotsPerStratum()),
        r.revisionCount(), List.copyOf(stock));
  }

  static Act317Views.StockRow stockRow(Map<String, Object> row) {
    String seedlot = str(row.get("SEEDLOT_NUMBER"));
    // results317MntActRsltsPL.jsp: the Lot shows the seedlot, else the vegetative lot.
    String lot = seedlot.isEmpty() ? str(row.get("VEG_LOT_ID")) : seedlot;
    Object seq = row.get("PLANT_RSLT_SEQ_NO");
    return new Act317Views.StockRow(seq == null ? 0 : ((Number) seq).intValue(),
        str(row.get("SILV_TREE_SPECIES_CODE")), str(row.get("SILV_TREE_SPECIES_DESC")),
        str(row.get("NUMBER_PLANTED")), str(row.get("PLANTED_NO_BEYOND_XFER_LIMIT")),
        str(row.get("CLIMATE_BASED_SEED_XFER_IND")), str(row.get("BID_PRICE_PER_TREE")), lot,
        str(row.get("SPAR_REQUEST_ID")), str(row.get("SEEDLING_STOCK_TYPE_CODE")),
        str(row.get("SEEDLING_CONTAINER_CODE")), str(row.get("SEEDLING_STOCK_AGE_CODE")));
  }

  /** A legacy VARCHAR2 parameter as the column's NUMBER ("" is NULL). */
  static BigDecimal num(String v, String field, String label) {
    if (v == null || v.isBlank()) return null;
    try {
      return new BigDecimal(v.trim());
    } catch (NumberFormatException e) {
      // Legacy: an implicit TO_NUMBER failure ended the save with the Oracle text; the validators let few through.
      throw new BusinessRuleException(RuleViolation.fieldError(field, "sil.error.usr.numeric.type", label));
    }
  }

  /** {@code sil_date_conversion.convert_to_date} of a validated YYYY-MM-DD value. */
  static LocalDate date(String v) {
    return v == null || v.isBlank() ? null : LocalDate.parse(v.trim());
  }

  static String cost(BigDecimal v) {
    if (v == null) return "";
    return new DecimalFormat(COST_FORMAT).format(Double.parseDouble(OracleText.number(v)));
  }

  static String day(LocalDate d) {
    return d == null ? "" : d.toString();
  }

  /** Implicit {@code TO_CHAR} of a column value; NULL is "". */
  static String str(Object o) {
    if (o == null) return "";
    if (o instanceof BigDecimal b) return OracleText.number(b);
    if (o instanceof Number n) return OracleText.number(new BigDecimal(n.toString()));
    return o.toString();
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }

  private static Long longOf(String s) {
    if (s == null || s.isBlank()) return null;
    try {
      return Long.valueOf(s.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static List<RuleViolation> concat(List<RuleViolation> a, List<RuleViolation> b) {
    List<RuleViolation> out = new ArrayList<>(a);
    out.addAll(b);
    return out;
  }

  private static void throwIfAny(List<RuleViolation> v) {
    if (!v.isEmpty()) throw new BusinessRuleException(v);
  }

  private String text(String key) {
    return messages.getMessage(key, null, key, Locale.CANADA);
  }
}
