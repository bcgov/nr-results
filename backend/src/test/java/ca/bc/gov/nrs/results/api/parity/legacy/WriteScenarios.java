package ca.bc.gov.nrs.results.api.parity.legacy;

import static ca.bc.gov.nrs.results.api.parity.legacy.ParitySupport.userParams;

import ca.bc.gov.nrs.results.api.opening.activity.list.Act315DeleteRequest;
import ca.bc.gov.nrs.results.api.opening.activity.list.Act315Service;
import ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Requests;
import ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Service;
import ca.bc.gov.nrs.results.api.opening.comment.CommentService;
import ca.bc.gov.nrs.results.api.opening.comment.CommentViews;
import ca.bc.gov.nrs.results.api.opening.milestone.screen.Ms325Service;
import ca.bc.gov.nrs.results.api.opening.milestone.screen.Ms325Views;
import ca.bc.gov.nrs.results.api.opening.tenure.MultiTenureService;
import ca.bc.gov.nrs.results.api.opening.tenure.TenureSaveRequest;
import ca.bc.gov.nrs.results.api.parity.legacy.TableEffects.Table;
import ca.bc.gov.nrs.results.api.parity.legacy.WriteScenario.Context;
import ca.bc.gov.nrs.results.api.parity.legacy.WriteScenario.Setup;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The write scenarios of {@code LegacyWriteParityIT}. Every legacy package used here was checked for COMMIT /
 * autonomous transactions in nr-mof-db (PACKAGE_BODIES by file name; docs/legacy/plsql-catalog.md "Commit /
 * transaction behaviour": only RESULTS_401_ATTACHMENTS and RESULTS_601_BATCH_SCRIPT commit), and the IT re-checks
 * the live source (ALL_SOURCE, dependencies and table triggers) before each run.
 *
 * <p>To add a scenario: a {@link WriteScenario} with a {@code prepare} query (keep the {@code /*OPENINGS*}{@code /}
 * marker so RESULTS_PARITY_OPENINGS is tried first), the tables the change can touch (rows that leave the opening
 * must stay inside the predicate), the legacy call as the Struts action made it, and the new service call with the
 * same input. SQL here is unverified until run against TEST.
 */
public final class WriteScenarios {

  private WriteScenarios() {}

  public static List<WriteScenario> all() {
    return List.of(tenurePrime(), activityRemove(), milestoneDeclare(), openingComment(), activityAmount());
  }

  static Map<String, Object> row(Map<String, Object> r) {
    Map<String, Object> m = new LinkedHashMap<>();
    r.forEach((k, v) -> m.put(k.toLowerCase(), v));
    return m;
  }

  static Optional<Setup> setup(String what, Optional<Map<String, Object>> r) {
    return r.map(x -> {
      Map<String, Object> v = row(x);
      long id = ((Number) v.get("opening_id")).longValue();
      return new Setup("opening " + id + " " + what, id, v);
    });
  }

  static List<Table> openingTables() {
    List<Table> t = new ArrayList<>();
    t.add(Table.of("THE.OPENING", "opening_id = :openingId", "OPENING_ID"));
    t.add(Table.of("THE.CUT_BLOCK_OPEN_ADMIN", "opening_id = :openingId", "CUT_BLOCK_OPEN_ADMIN_ID"));
    t.add(Table.of("THE.CUT_BLOCK", "cb_skey IN (SELECT c.cb_skey FROM the.cut_block_open_admin c"
        + " WHERE c.opening_id = :openingId)", "CB_SKEY"));
    t.add(Table.of("THE.STOCKING_MILESTONE", "stocking_standard_unit_id IN (SELECT s.stocking_standard_unit_id"
        + " FROM the.stocking_standard_unit s WHERE s.opening_id = :openingId)",
        "STOCKING_STANDARD_UNIT_ID", "SILV_MILESTONE_TYPE_CODE"));
    t.addAll(WriteScenario.auditTables());
    return t;
  }

  static Map<String, Object> inputs(Context ctx, Setup s, Object... kv) {
    Map<String, Object> m = new LinkedHashMap<>(userParams(ctx.user()));
    m.put("P_OPENING_ID", Long.toString(s.openingId()));
    m.put("P_NEW_OPENING_ID", Long.toString(s.openingId()));
    m.put("P_UPDATE_USERID", ctx.user().userId());
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }

  // ---------------------------------------------------------------- 305

  /**
   * RESULTS305 Save on a non-prime tenure with Primary Licence = Yes: {@code RESULTS_305_MULTI_TENURE.SAVE} →
   * CHANGE → UPDATE_PRIMARY (plsql-catalog "RESULTS_305_MULTI_TENURE.CHANGE / UPDATE_PRIMARY") vs
   * {@code MultiTenureService.save}.
   */
  static WriteScenario tenurePrime() {
    return new WriteScenario("W305-prime", "305 Save: make a second tenure the prime licence",
        "RESULTS_305_MULTI_TENURE",
        ctx -> setup("CBOA prime change", ctx.first("SELECT c.opening_id, c.cut_block_open_admin_id AS cboa_id,"
            + " c.revision_count, c.forest_file_id, c.cutting_permit_id, c.cut_block_id, c.timber_mark"
            + " FROM the.cut_block_open_admin c JOIN the.opening o ON o.opening_id = c.opening_id"
            + " WHERE o.opening_status_code = 'APP' AND c.opening_prime_licence_ind = 'N'"
            + " AND c.forest_file_id IS NOT NULL /*OPENINGS*/"
            + " AND (SELECT COUNT(*) FROM the.cut_block_open_admin x WHERE x.opening_id = c.opening_id) >= 2"
            + " AND (SELECT COUNT(*) FROM the.cut_block_open_admin x WHERE x.opening_id = c.opening_id"
            + "      AND x.opening_prime_licence_ind = 'Y') = 1"
            + " ORDER BY c.opening_id DESC FETCH FIRST 1 ROWS ONLY", "c")),
        s -> openingTables(),
        (ctx, s, caller) -> caller.call(ProcSignature.load("RESULTS_305_MULTI_TENURE", "MAINLINE"),
            inputs(ctx, s, "P_ACTION", "SAVE",
                "P_FOREST_FILE_ID_C", s.str("forest_file_id"), "P_CUTTING_PERMIT_ID_C", s.str("cutting_permit_id"),
                "P_CUT_BLOCK_ID_C", s.str("cut_block_id"), "P_TIMBER_MARK_C", s.str("timber_mark"),
                "P_CUT_BLOCK_OPEN_ADMIN_ID", s.str("cboa_id"), "P_OPENING_PRIME_LICENCE_IND", "Yes",
                "P_REVISION_COUNT", s.str("revision_count"))),
        (ctx, s) -> ctx.bean(MultiTenureService.class).save(s.openingId(), new TenureSaveRequest(
            ctx.keyCheck(s.openingId()), s.num("cboa_id"), s.num("revision_count"), s.str("forest_file_id"),
            s.str("cutting_permit_id"), s.str("cut_block_id"), s.str("timber_mark"), "Yes"), ctx.user()));
  }

  // ---------------------------------------------------------------- 315

  /**
   * RESULTS315 Delete of a planned activity: {@code RESULTS_315_ACTIVITIES} REMOVE → RESULTS_ATU.remove + DEL
   * event (plsql-catalog "RESULTS_315_ACTIVITIES remove") vs {@code Act315Service.remove}.
   */
  static WriteScenario activityRemove() {
    return new WriteScenario("W315-remove", "315 Delete: remove a planned activity", "RESULTS_315_ACTIVITIES",
        ctx -> setup("ATU remove", ctx.first("SELECT a.opening_id, a.activity_treatment_unit_id AS atu_id,"
            + " a.revision_count FROM the.activity_treatment_unit a JOIN the.opening o ON o.opening_id = a.opening_id"
            + " WHERE o.opening_status_code = 'APP' AND a.results_ind = 'N'"
            + " AND a.silv_base_code IN ('SU','SP','BR','JS','PR') AND a.silviculture_project_id IS NULL /*OPENINGS*/"
            + " AND NOT EXISTS (SELECT 1 FROM the.silv_relief_application r"
            + "      WHERE r.activity_treatment_unit_id = a.activity_treatment_unit_id)"
            + " AND NOT EXISTS (SELECT 1 FROM the.activity_treatment_geometry g"
            + "      WHERE g.activity_treatment_unit_id = a.activity_treatment_unit_id)"
            + " ORDER BY a.opening_id DESC FETCH FIRST 1 ROWS ONLY", "a")),
        s -> {
          List<Table> t = openingTables();
          t.add(Table.of("THE.ACTIVITY_TREATMENT_UNIT", "opening_id = :openingId OR activity_treatment_unit_id = :atu_id",
              "ACTIVITY_TREATMENT_UNIT_ID"));
          t.add(Table.of("THE.ACTIVITY_TU_COMMENT_LINK", "activity_treatment_unit_id = :atu_id",
              "ACTIVITY_TREATMENT_UNIT_ID", "SILVICULTURE_COMMENT_ID"));
          t.add(Table.of("THE.PLANTING_RSLT", "activity_treatment_unit_id = :atu_id",
              "ACTIVITY_TREATMENT_UNIT_ID", "RESULTS_IND", "PLANT_RSLT_SEQ_NO"));
          return t;
        },
        (ctx, s, caller) -> caller.call(ProcSignature.load("RESULTS_315_ACTIVITIES", "MAINLINE"),
            inputs(ctx, s, "P_ACTION", "REMOVE", "P_ACTIVITY_TREATMENT_UNIT_ID", s.str("atu_id"),
                "P_REVISION_COUNT", s.str("revision_count"))),
        (ctx, s) -> ctx.bean(Act315Service.class).remove(s.openingId(), s.num("atu_id"),
            new Act315DeleteRequest(ctx.keyCheck(s.openingId()), s.num("revision_count")), ctx.user()));
  }

  // ---------------------------------------------------------------- 325

  /**
   * RESULTS325 Save of an undeclared post-harvest milestone with today's date: {@code RESULTS_325_MILESTONES}
   * SAVE_ITEM (plsql-catalog "RESULTS_325_MILESTONES.MAINLINE / CHANGE_ITEM") vs {@code Ms325Service.declare}.
   */
  static WriteScenario milestoneDeclare() {
    return new WriteScenario("W325-declare", "325 Save: declare a PH milestone today", "RESULTS_325_MILESTONES",
        ctx -> setup("SSU PH declare", ctx.first("SELECT s.opening_id, m.stocking_standard_unit_id AS ssu_id,"
            + " m.silv_milestone_type_code AS ms_type, m.revision_count, m.extent_feasible_declared_ind AS dep,"
            + " o.opening_status_code AS status"
            + " FROM the.stocking_milestone m JOIN the.stocking_standard_unit s"
            + "   ON s.stocking_standard_unit_id = m.stocking_standard_unit_id"
            + " JOIN the.opening o ON o.opening_id = s.opening_id"
            + " WHERE o.opening_status_code = 'APP' AND m.silv_milestone_type_code = 'PH'"
            + " AND m.declared_date IS NULL /*OPENINGS*/"
            + " ORDER BY s.opening_id DESC FETCH FIRST 1 ROWS ONLY", "s")),
        s -> openingTables(),
        (ctx, s, caller) -> caller.call(ProcSignature.load("RESULTS_325_MILESTONES", "MAINLINE"),
            inputs(ctx, s, "P_ACTION", "SAVE_ITEM", "P_OPENING_STATUS_CODE", s.str("status"),
                "P_SILV_MILESTONE_TYPE_CODE", s.str("ms_type"), "P_STOCKING_STANDARD_UNIT_ID", s.str("ssu_id"),
                "P_DECLARED_DATE", LocalDate.now().toString(), "P_DECLARED_USERID", ctx.user().userId(),
                "P_REVISION_COUNT", s.str("revision_count"),
                "P_EXTENT_FEASIBLE_DECLARED_IND", s.str("dep") == null ? "N" : s.str("dep"))),
        (ctx, s) -> ctx.bean(Ms325Service.class).declare(s.openingId(), new Ms325Views.DeclareRequest(
            ctx.keyCheck(s.openingId()), currentRevision(ctx, s.openingId()), s.num("ssu_id"), s.str("ms_type"),
            s.num("revision_count"), LocalDate.now().toString(), s.str("dep"), true, List.of()),
            new Ms325Service.Caller(ctx.user(), ctx.roles())));
  }

  static Long currentRevision(Context ctx, long openingId) {
    return ctx.jdbc().queryForObject("SELECT revision_count FROM the.opening WHERE opening_id = :id",
        Map.of("id", openingId), Long.class);
  }

  // ---------------------------------------------------------------- 132

  /**
   * RESULTS132 Save of a new opening comment: {@code RESULTS_132_COMMENT_EDITOR} SAVE → ADD (plsql-catalog
   * "RESULTS_132_COMMENT_EDITOR.SAVE") vs {@code CommentService.save}.
   */
  static WriteScenario openingComment() {
    String text = "Legacy parity test comment (always rolled back)";
    return new WriteScenario("W132-comment", "132 Save: add an opening comment", "RESULTS_132_COMMENT_EDITOR",
        ctx -> setup("opening comment add", ctx.first("SELECT o.opening_id, x.silv_comment_type_code AS ctype"
            + " FROM the.opening o, (SELECT MIN(silv_comment_type_code) AS silv_comment_type_code"
            + "   FROM the.silv_comment_xref WHERE silv_comment_source_code = 'OPEN') x"
            + " WHERE o.opening_status_code = 'APP' AND x.silv_comment_type_code IS NOT NULL /*OPENINGS*/"
            + " ORDER BY o.opening_id DESC FETCH FIRST 1 ROWS ONLY", "o")),
        s -> {
          List<Table> t = openingTables();
          t.add(Table.of("THE.OPENING_COMMENT_LINK", "opening_id = :openingId", "OPENING_ID",
              "SILVICULTURE_COMMENT_ID").ref("SILVICULTURE_COMMENT_ID", "THE.SILVICULTURE_COMMENT"));
          t.add(Table.of("THE.SILVICULTURE_COMMENT", "silviculture_comment_id IN (SELECT l.silviculture_comment_id"
              + " FROM the.opening_comment_link l WHERE l.opening_id = :openingId)", "SILVICULTURE_COMMENT_ID"));
          return t;
        },
        (ctx, s, caller) -> caller.call(ProcSignature.load("RESULTS_132_COMMENT_EDITOR", "MAINLINE"),
            inputs(ctx, s, "P_ACTION", "SAVE", "P_REVISION_COUNT", null, "P_SILV_COMMENT_SOURCE", "OPEN",
                "P_SILV_COMMENT_TYPE", s.str("ctype"), "P_COMMENT_TEXT", text)),
        (ctx, s) -> ctx.bean(CommentService.class).save(s.openingId(), null,
            new CommentViews.SaveRequest("OPEN", s.str("ctype"), null, null, null, null, text), ctx.user()));
  }

  // ---------------------------------------------------------------- 317

  /**
   * RESULTS317 Save of a planned (non-planting) activity with its planned amount changed: the legacy GET, then
   * {@code RESULTS_317_MNT_ACT_RSLTS.SAVE} with the GET's values (plsql-catalog "RESULTS_317_MNT_ACT_RSLTS.SAVE")
   * vs {@code Act317Service.save} with the same values. Legacy's Java form validators are not run on the legacy
   * side (the proc is called directly), so a value only the form rejected shows as an ERROR difference.
   */
  static WriteScenario activityAmount() {
    return new WriteScenario("W317-amount", "317 Save: change a planned activity's planned amount",
        "RESULTS_317_MNT_ACT_RSLTS",
        ctx -> setup("ATU planned amount", ctx.first("SELECT a.opening_id, a.activity_treatment_unit_id AS atu_id"
            + " FROM the.activity_treatment_unit a JOIN the.opening o ON o.opening_id = a.opening_id"
            + " WHERE o.opening_status_code = 'APP' AND a.results_ind = 'N' AND a.silv_base_code IN ('SU','SP','BR')"
            + " AND a.silviculture_project_id IS NULL AND a.planned_treatment_amount IS NOT NULL /*OPENINGS*/"
            + " ORDER BY a.opening_id DESC FETCH FIRST 1 ROWS ONLY", "a")),
        s -> {
          List<Table> t = openingTables();
          t.add(Table.of("THE.ACTIVITY_TREATMENT_UNIT", "opening_id = :openingId", "ACTIVITY_TREATMENT_UNIT_ID"));
          return t;
        },
        (ctx, s, caller) -> {
          LegacyResult get = caller.call(ProcSignature.load("RESULTS_317_MNT_ACT_RSLTS", "GET"),
              inputs(ctx, s, "P_ACTION", "GET", "P_ACTIVITY_TREATMENT_UNIT_ID", s.str("atu_id")));
          if (!get.errorMessage().isEmpty()) return get;
          Map<String, Object> save = new LinkedHashMap<>(get.outs());
          save.put("P_ACTIVITY_TREATMENT_UNIT_ID", s.str("atu_id"));
          save.put("P_OPENING_ID", Long.toString(s.openingId()));
          save.put("P_PLANNED_TREATMENT_AMOUNT", bumped(get.out("P_PLANNED_TREATMENT_AMOUNT")));
          save.put("P_UPDATE_USERID", ctx.user().userId());
          save.put("P_ERROR_MESSAGE", null);
          return caller.call(ProcSignature.load("RESULTS_317_MNT_ACT_RSLTS", "SAVE"), save);
        },
        (ctx, s) -> {
          boolean admin = ctx.roles().contains(ResultsRoles.SYSTEM_ADMIN);
          boolean pu = ctx.roles().contains(ResultsRoles.PROJECT_UPDATE);
          Act317Service svc = ctx.bean(Act317Service.class);
          Act317Service.Caller c = new Act317Service.Caller(ctx.user(), admin, pu);
          var a = svc.screen(s.openingId(), s.num("atu_id"), c).activity();
          return svc.save(s.openingId(), s.num("atu_id"), new Act317Requests.Save(ctx.keyCheck(s.openingId()),
              a.revisionCount(), null, a.licenseeId(), a.silvBaseCode(), a.silvTechniqueCode(), a.silvMethodCode(),
              a.silvObjectiveCode1(), a.silvObjectiveCode2(), a.silvObjectiveCode3(), a.silvFundSourceCode(),
              a.plannedDate(), bumped(a.plannedTreatmentAmount()), a.plannedTreatmentCost(), a.completionDate(),
              a.treatmentAmount(), a.actualTreatmentCost(), a.fiaProjectId(), a.projectId(), a.targetPreparedSpots(),
              a.totalStemsPerHa(), a.stemsToPrune(), a.pruneHeight(), a.pruningMinCrownPct(),
              a.minAcceptableDensity(), a.interTreeTargetDistance(), a.interTreeMinDistance(),
              a.interTreeVariation(), a.maxTreesPerPlot(), a.maxTreesPerHa(), a.surveyNumPlots(),
              a.surveyMinPlotsPerStratum(), List.of()), c);
        });
  }

  /** The planned amount plus 0.1 (a valid one-decimal change), as text. */
  static String bumped(String amount) {
    BigDecimal b = amount == null || amount.isBlank() ? BigDecimal.ONE : new BigDecimal(amount.trim());
    return b.add(new BigDecimal("0.1")).stripTrailingZeros().toPlainString();
  }
}
