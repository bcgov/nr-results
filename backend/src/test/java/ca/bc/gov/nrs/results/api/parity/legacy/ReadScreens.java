package ca.bc.gov.nrs.results.api.parity.legacy;

import static ca.bc.gov.nrs.results.api.parity.legacy.ParitySupport.tombstoneGet;
import static ca.bc.gov.nrs.results.api.parity.legacy.ParitySupport.userParams;

import ca.bc.gov.nrs.results.api.eventtracking.Evt610Service;
import ca.bc.gov.nrs.results.api.eventtracking.Evt615Service;
import ca.bc.gov.nrs.results.api.inbox.Inbox201SearchRequest;
import ca.bc.gov.nrs.results.api.inbox.Inbox201SearchService;
import ca.bc.gov.nrs.results.api.opening.activity.disturbance.Dist316Service;
import ca.bc.gov.nrs.results.api.opening.activity.list.Act315Service;
import ca.bc.gov.nrs.results.api.opening.activity.list.Act315Sort;
import ca.bc.gov.nrs.results.api.opening.activity.maintain.Act317Service;
import ca.bc.gov.nrs.results.api.opening.attachment.AttachmentService;
import ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc320Service;
import ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Detail;
import ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc321Service;
import ca.bc.gov.nrs.results.api.opening.forestcover.view.Fc329Service;
import ca.bc.gov.nrs.results.api.opening.inquiry.OpeningInquiryService;
import ca.bc.gov.nrs.results.api.opening.landstatus.LandStatusService;
import ca.bc.gov.nrs.results.api.opening.milestone.screen.Ms325Service;
import ca.bc.gov.nrs.results.api.opening.stocking.history.StdsHistoryService;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310Service;
import ca.bc.gov.nrs.results.api.opening.tenure.MultiTenureService;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.projects.Proj521Service;
import ca.bc.gov.nrs.results.api.search.standards.StandardsSearchRequest;
import ca.bc.gov.nrs.results.api.search.standards.StandardsSearchResponse;
import ca.bc.gov.nrs.results.api.search.standards.StandardsSearchRow;
import ca.bc.gov.nrs.results.api.search.standards.StandardsSearchService;
import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.parity.legacy.ReadScreen.Case;
import ca.bc.gov.nrs.results.api.parity.legacy.ReadScreen.Context;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The screens compared by {@code LegacyReadParityIT}. Each entry says which legacy procedure the screen's GET
 * called (docs/legacy/plsql-catalog.md section), which new service replaced it, and the mapping where names
 * don't line up by themselves. Names that match ({@code P_NAR_AREA} ↔ {@code narArea}) need nothing.
 *
 * <p>To add a screen: add a {@link ReadScreen} to {@link #all()} with its parameter file in
 * {@code parity/legacy-procs}, run the IT, then turn the report's "Unmapped fields" into aliases / ignores.
 * SQL and mappings here are unverified until run against TEST.
 */
public final class ReadScreens {

  /** Per opening, the maximum child cases (ATUs, SUs, polygons, events) per screen. */
  static final int CHILD_LIMIT = Integer.parseInt(ParitySupport.env("RESULTS_PARITY_CHILD_LIMIT", "5"));

  private ReadScreens() {}

  public static List<ReadScreen> all() {
    return List.of(tombstone(), s301(), s305(), s310(), s310Layers(), s313(), s315(), s316(), s317(), s320(),
        s321(), s325(), s329(), s330(), s401(), s521(), s610(), s615(), s201(), s501());
  }

  static Map<String, Object> with(Map<String, Object> base, Object... kv) {
    Map<String, Object> m = new LinkedHashMap<>(base);
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }

  static String limit() {
    return " FETCH FIRST " + CHILD_LIMIT + " ROWS ONLY";
  }

  // ---------------------------------------------------------------- opening screens

  /** RESULTS_TOMBSTONE.MAINLINE GET (plsql-catalog "RESULTS_TOMBSTONE") vs TombstoneService.get. */
  static ReadScreen tombstone() {
    return ReadScreen.opening("TOMBSTONE", "Opening header (every opening tab)", (ctx, id) -> List.of(new Case(
        "opening " + id, ProcSignature.load("RESULTS_TOMBSTONE", "MAINLINE"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(TombstoneService.class).get(id, ctx.user()),
        ScreenMapping.all()
            .ignoreModern("openingGrossArea", "openCategoryCode", "openingRevisionCount", "editEnabled",
                "canUpdate"))));
  }

  /** RESULTS_301_OPENING_INQUIRY.GET (plsql-catalog 301 GET) vs OpeningInquiryService.get. */
  static ReadScreen s301() {
    return ReadScreen.opening("301", "Opening inquiry", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_301_OPENING_INQUIRY", "MAINLINE"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(OpeningInquiryService.class).get(id, ctx.user()),
        ScreenMapping.screen()
            .alias("P_O_OPENING_NUMBER_1", "openingNumber1").alias("P_O_OPENING_NUMBER_2", "openingNumber2")
            .alias("P_O_OPENING_NUMBER_3", "openingNumber3").alias("P_O_OPENING_NUMBER_4", "openingNumber4")
            .alias("P_O_LICENSEE_OPENING_ID", "licenseeOpeningId")
            // inputs of Save / Delete, or never populated (P_COMMENT_TEXT: 301 GET)
            .ignoreLegacy("P_COMMENT_TEXT", "P_AUDIT_EVENT_ID", "P_INCLUDE_EXHIBIT_A_IND")
            .ignoreModern("openingId")
            .list("P_RESULTS", "maps", "openingMapImageId"))));
  }

  /** RESULTS_305_MULTI_TENURE.GET vs MultiTenureService.get. */
  static ReadScreen s305() {
    return ReadScreen.opening("305", "Multi-tenure list", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_305_MULTI_TENURE", "MAINLINE"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(MultiTenureService.class).get(id, ctx.user()),
        ScreenMapping.screen()
            .ignoreLegacy("P_.*_C", "P_CUT_BLOCK_OPEN_ADMIN_ID", "P_OPENING_PRIME_LICENCE_IND", "P_UPDATE_USERID",
                "P_REVISION_COUNT", "P_OPENING_GROSS_AREA")
            .ignoreModern("openingId")
            .list("P_RESULTS", "rows", "cutBlockOpenAdminId"))));
  }

  /** RESULTS_310_STOCKING_STDS.GET vs Ssu310Service.get. */
  static ReadScreen s310() {
    return ReadScreen.opening("310", "Stocking standards units", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_310_STOCKING_STDS", "MAINLINE"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(Ssu310Service.class).get(id, ctx.user()),
        ScreenMapping.screen()
            .alias("P_REVISION_COUNT_OP", "openingRevisionCount")
            // per-row edit-area inputs of Save / Amendment
            .ignoreLegacy("P_STANDARDS_UNIT_ID", "P_OLD_STANDARDS_REGIME_ID", "P_STDS_REGIME_ID_DISPLAY_ONLY",
                "P_NET_AREA", "P_MAX_ALLOW_SOIL_DIST_PCT", "P_STOCKING_ECOLOGY_ID", "P_STOCKING_STANDARD_UNIT_ID",
                "P_REGEN_DATE", "P_UPDATE_USERID", "P_REVISION_COUNT_SSU", "P_REVISION_COUNT_SE",
                "P_OPENING_GROSS_AREA", "P_BGC_.*", "P_BEC_.*")
            .ignoreModern("openingStatusCode")
            .list("P_RESULTS", "units", "stockingStandardUnitId")
            .column("P_RESULTS", "BEC_SITE_SERIES_CD", "becSiteSeries")
            .column("P_RESULTS", "BEC_SITE_SERIES_PHASE_CD", "becSiteType")
            .ignoreFields("P_RESULTS", "fgDueLatePassed"))));
  }

  /** RESULTS_310_SUB_LAYER.MAINLINE per SU vs Ssu310Service.layers. */
  static ReadScreen s310Layers() {
    return ReadScreen.opening("310-layers", "Stocking layers of each SU", (ctx, id) -> {
      List<Case> cases = new ArrayList<>();
      for (Long ssu : ctx.ids("SELECT stocking_standard_unit_id FROM the.stocking_standard_unit"
          + " WHERE opening_id = :openingId ORDER BY 1" + limit(), id)) {
        cases.add(new Case("opening " + id + " / SSU " + ssu, ProcSignature.load("RESULTS_310_SUB_LAYER", "MAINLINE"),
            Map.of("P_STOCKING_STANDARD_UNIT_ID", ssu.toString()),
            () -> ctx.bean(Ssu310Service.class).layers(id, ssu, ctx.user()),
            ScreenMapping.screen().ignoreLegacy("P_STOCKING_STANDARD_UNIT_ID").list("P_RESULTS", "", "layer")));
      }
      return cases;
    });
  }

  /** RESULTS_313_STOCKING_STD_HIS.GET (tombstone object) vs StdsHistoryService.list. */
  static ReadScreen s313() {
    return ReadScreen.opening("313", "Stocking standards history", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_313_STOCKING_STD_HIS", "GET"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(StdsHistoryService.class).list(id, ctx.user()),
        ScreenMapping.screen().ignoreLegacy("P_OPENING_GROSS_AREA")
            .list("P_RESULTS", "", "stockingEventHistoryId"))));
  }

  /** RESULTS_315_ACTIVITIES.GET vs Act315Service.list (R59: legacy order undefined). */
  static ReadScreen s315() {
    return ReadScreen.opening("315", "Activities list", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_315_ACTIVITIES", "MAINLINE"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(Act315Service.class).list(id, Act315Sort.COMPLETION_DATE, ctx.user()),
        ScreenMapping.screen()
            .ignoreLegacy("P_ACTIVITY_TREATMENT_UNIT_ID", "P_REVISION_COUNT", "P_OPENING_GROSS_AREA")
            .ignoreModern("openingId", "sortOrder")
            .list("P_RESULTS", "rows", "activityTreatmentUnitId")
            .ignoreColumns("P_RESULTS", "SILV_COMMENT_TYPE_CODE")
            .ignoreFields("P_RESULTS", "plannedDate"))));
  }

  /** RESULTS_316_DISTURB_RSLTS.GET per disturbance vs Dist316Service.get. */
  static ReadScreen s316() {
    return ReadScreen.opening("316", "Disturbance details", (ctx, id) -> {
      List<Case> cases = new ArrayList<>();
      for (Long atu : ctx.ids("SELECT activity_treatment_unit_id FROM the.activity_treatment_unit"
          + " WHERE opening_id = :openingId AND silv_base_code = 'DN' ORDER BY 1" + limit(), id)) {
        cases.add(new Case("opening " + id + " / ATU " + atu,
            ProcSignature.load("RESULTS_316_DISTURB_RSLTS", "MAINLINE"),
            with(tombstoneGet(id, ctx.user()), "P_ACTIVITY_TREATMENT_UNIT_ID", atu.toString()),
            () -> ctx.bean(Dist316Service.class).get(id, atu, ctx.user()),
            ScreenMapping.screen()
                .ignoreLegacy("P_OPENING_GROSS_AREA", "P_SPATIAL_IND", "P_UPDATE_USERID")
                .ignoreModern("notFoundWarning")));
      }
      return cases;
    });
  }

  /** RESULTS_317_MNT_ACT_RSLTS.GET (tombstone object, planting stock VARRAY) vs Act317Service.screen. */
  static ReadScreen s317() {
    return ReadScreen.opening("317", "Activity details", (ctx, id) -> {
      List<Case> cases = new ArrayList<>();
      boolean admin = ctx.roles().contains(ResultsRoles.SYSTEM_ADMIN);
      boolean projectUpdate = ctx.roles().contains(ResultsRoles.PROJECT_UPDATE);
      for (Long atu : ctx.ids("SELECT activity_treatment_unit_id FROM the.activity_treatment_unit"
          + " WHERE opening_id = :openingId AND silv_base_code <> 'DN' ORDER BY 1" + limit(), id)) {
        cases.add(new Case("opening " + id + " / ATU " + atu, ProcSignature.load("RESULTS_317_MNT_ACT_RSLTS", "GET"),
            with(tombstoneGet(id, ctx.user()), "P_ACTIVITY_TREATMENT_UNIT_ID", atu.toString()),
            () -> ctx.bean(Act317Service.class).screen(id, atu,
                new Act317Service.Caller(ctx.user(), admin, projectUpdate)),
            ScreenMapping.screen()
                .alias("P_ACTIVITY_LICENSEE_ID", "activity.licenseeId")
                .alias("P_ATU_COMPLETION_DATE", "activity.completionDate")
                .alias("P_SILV_ACTIVITY_MEASUREMENT_CD", "activity.silvActivityMeasurementCode")
                .alias("P_ACT_PLANTED_NO", "activity.actPlantedNum")
                .ignoreLegacy("P_OPENING_GROSS_AREA", "P_TOMBSTONE_OPENING_GROSS_AREA", "P_UPDATE_USERID")
                .ignoreModern("openingId", "userPermission", "projectIdEnabled", "stockBlocksDelete")
                .list("P_PLANTING_STOCK_ARRAY", "activity.plantingStock", "plantRsltSeqNo")
                .ignoreColumns("P_PLANTING_STOCK_ARRAY", "ACTIVITY_TREATMENT_UNIT_ID", "RESULTS_IND",
                    "REQUEST_SKEY", "ITEM_ID", "REVISION_COUNT")));
      }
      return cases;
    });
  }

  /** RESULTS_320_FOREST_COV_SUMM.GET vs Fc320Service.get. */
  static ReadScreen s320() {
    return ReadScreen.opening("320", "Forest cover summary", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_320_FOREST_COV_SUMM", "MAINLINE"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(Fc320Service.class).get(id, ctx.user()),
        ScreenMapping.screen()
            .alias("P_STOCKING_COMMENT", "commentInd")
            .alias("P_DISTURBANCE_EXISTS_IND", "disturbanceExists")
            .alias("P_OPENING_CATEGORY", "openingCategory")
            .ignoreLegacy("P_OPENING_GROSS_AREA")
            .ignoreModern("deleteEnabled", "newEnabled", "historyEnabled")
            .list("P_RESULTS", "rows", "forestCoverId", "forestCoverLayerId", "nonMappedAreaId")
            .column("P_RESULTS", "STOCKING_STANDARD_UNIT_ID", "standardsUnitId")
            .ignoreColumns("P_RESULTS", "SSU_SORT"))));
  }

  /**
   * RESULTS_321_OPEN_FOREST_COV.GET (+ RESULTS_321_SUB_LAYER / _SUB_SPECIES / _SUB_DAMAGE_AGENT / _SUB_NON_MAPPED
   * per polygon) vs Fc321Service.get, for the current forest cover and the latest archived land status date.
   */
  static ReadScreen s321() {
    return ReadScreen.opening("321", "Forest cover polygons (current and archived)", (ctx, id) -> {
      List<Case> cases = new ArrayList<>();
      List<String> dates = new ArrayList<>();
      dates.add(null);
      dates.addAll(ctx.jdbc().queryForList("SELECT TO_CHAR(MAX(opening_land_status_date),'YYYY-MM-DD')"
          + " FROM the.forest_cover_archive WHERE opening_id = :openingId",
          Map.of("openingId", id), String.class).stream().filter(d -> d != null).toList());
      for (String date : dates) {
        String when = date == null ? "current" : "archived " + date;
        Fc321Service fc = ctx.bean(Fc321Service.class);
        cases.add(new Case("opening " + id + " / " + when, ProcSignature.load("RESULTS_321_OPEN_FOREST_COV", "MAINLINE"),
            with(tombstoneGet(id, ctx.user()), "P_OPENING_LAND_STATUS_DATE", date),
            () -> fc.get(id, date, null, 0, null, ctx.user()),
            ScreenMapping.screen()
                .ignoreLegacy("P_OPENING_GROSS_AREA", "P_OPEN_CATEGORY_CODE", "P_OPENING_LAND_STATUS_DATE")
                .ignoreModern("landStatusDate", "historical", "index", "resultSetChanged", "editEnabled")
                .list("P_RESULTS", "polygons", "forestCoverId")
                .ignoreFields("P_RESULTS", "lastActionDate")));
        Fc321Detail first;
        try {
          first = fc.get(id, date, null, 0, null, ctx.user());
        } catch (RuntimeException e) {
          first = null; // the main case above reports the failure
        }
        List<Fc321Detail.Polygon> polys = first == null ? List.of() : first.polygons();
        for (Fc321Detail.Polygon p : polys.stream().limit(CHILD_LIMIT).toList()) {
          long fcId = p.forestCoverId();
          int index = polys.indexOf(p);
          Map<String, Object> in = new LinkedHashMap<>();
          in.put("P_ACTION", "GET");
          in.put("P_OPENING_ID", Long.toString(id));
          in.put("P_OPENING_LAND_STATUS_DATE", date);
          in.put("P_FOREST_COVER_ID", Long.toString(fcId));
          String subject = "opening " + id + " / " + when + " / FC " + fcId;
          cases.add(sub321(subject, "RESULTS_321_SUB_LAYER", in, () -> Map.of("rows",
              flat(fc.get(id, date, fcId, index, null, ctx.user()), "values")), "forestCoverLayerId"));
          cases.add(sub321(subject, "RESULTS_321_SUB_SPECIES", in, () -> Map.of("rows",
              flat(fc.get(id, date, fcId, index, null, ctx.user()), "species")), "forestLayer", "speciesOrder"));
          cases.add(sub321(subject, "RESULTS_321_SUB_DAMAGE_AGENT", in, () -> Map.of("rows",
              flat(fc.get(id, date, fcId, index, null, ctx.user()), "damage")), "forestLayer", "silvDamageAgent"));
          cases.add(sub321(subject, "RESULTS_321_SUB_NON_MAPPED", in, () -> Map.of("rows",
              fc.get(id, date, fcId, index, null, ctx.user()).nonMappedAreas()), "nonMappedAreaId"));
        }
      }
      return cases;
    });
  }

  private static Case sub321(String subject, String pkg, Map<String, Object> in,
      java.util.concurrent.Callable<Object> modern, String... keys) {
    return new Case(subject + " / " + pkg.substring("RESULTS_321_".length()), ProcSignature.load(pkg, "MAINLINE"), in,
        modern, ScreenMapping.screen().skipErrors()
            .ignoreLegacy("P_FOREST_COVER_ID", "P_OPENING_LAND_STATUS_DATE", "P_NON_MAPPED_AREA.*",
                "P_STOCKING_.*", "P_REVISION_COUNT")
            .list("P_RESULTS", "rows", keys)
            .ignoreColumns("P_RESULTS", "FOREST_COVER_ID", "REVISION_COUNT"));
  }

  /** The 321 layer children as one list (the screen groups them per layer). */
  static List<Object> flat(Fc321Detail d, String what) {
    List<Object> out = new ArrayList<>();
    for (Fc321Detail.Layer l : d.layers()) {
      switch (what) {
        case "values" -> out.addAll(l.values());
        case "species" -> out.addAll(l.species());
        default -> out.addAll(l.damageAgents());
      }
    }
    return out;
  }

  /** RESULTS_325_MILESTONES.GET vs Ms325Service.get. */
  static ReadScreen s325() {
    return ReadScreen.opening("325", "Milestones", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_325_MILESTONES", "MAINLINE"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(Ms325Service.class).get(id, new Ms325Service.Caller(ctx.user(), ctx.roles())),
        ScreenMapping.screen()
            .ignoreLegacy("P_SILV_MILESTONE_TYPE_CODE", "P_STOCKING_STANDARD_UNIT_ID", "P_DECLARED_DATE",
                "P_DECLARED_USERID", "P_COMMENT_TEXT", "P_UNDECLARE_NOTE", "P_UPDATE_USERID", "P_REVISION_COUNT",
                "P_OPENING_GROSS_AREA", "P_EXTENT_FEASIBLE_DECLARED_IND")
            .ignoreModern("openingId", "saveAllowed", "declaredDateDisabled")
            .list("P_RESULTS", "rows", "stockingStandardUnitId", "silvMilestoneType")
            .ignoreColumns("P_RESULTS", "DECLARE_TYPE")
            .ignoreFields("P_RESULTS", "dueEarly", "dueLate", "updateEnabled", "undeclareEnabled"))));
  }

  /** RESULTS_329_FOREST_COVER_HIST.GET vs Fc329Service.history. */
  static ReadScreen s329() {
    return ReadScreen.opening("329", "Forest cover history", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_329_FOREST_COVER_HIST", "MAINLINE"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(Fc329Service.class).history(id, ctx.user()),
        ScreenMapping.screen().ignoreLegacy("P_OPENING_GROSS_AREA")
            .list("P_RESULTS", "", "fcDate", "openingMapImageId")
            .ignoreFields("P_RESULTS", "landStatusDate"))));
  }

  /** RESULTS_330_LAND_STATUS.GET vs LandStatusService.get. */
  static ReadScreen s330() {
    return ReadScreen.opening("330", "Land status", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_330_LAND_STATUS", "MAINLINE"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(LandStatusService.class).get(id, ctx.user()),
        ScreenMapping.screen().ignoreLegacy("P_OPENING_GROSS_AREA")
            .list("P_RESULTS", "rows", "openingLandStatusDate"))));
  }

  /** RESULTS_401_ATTACHMENTS.GET vs AttachmentService.list (R36: size now computed in KB). */
  static ReadScreen s401() {
    return ReadScreen.opening("401", "Attachments", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_401_ATTACHMENTS", "MAINLINE"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(AttachmentService.class).list(id, ctx.user()),
        ScreenMapping.screen()
            .ignoreLegacy("P_OPENING_ATTACHMENT_FILE_ID", "P_ATTACHMENT_.*", "P_MIME_TYPE.*",
                "P_OPENING_ATTACHMENT_GUID", "P_UPDATE_USERID", "P_REVISION_COUNT", "P_OPENING_GROSS_AREA")
            .ignoreModern("openingId")
            .list("P_RESULTS", "rows", "fileId")
            .column("P_RESULTS", "OPENING_ATTACHMENT_FILE_ID", "fileId")
            .column("P_RESULTS", "ATTACHMENT_NAME", "fileName")
            .column("P_RESULTS", "ATTACHMENT_DESCRIPTION", "description")
            .column("P_RESULTS", "FILE_SIZE", "fileSizeKb")
            .ignoreColumns("P_RESULTS", "OPENING_ID", "OPENING_ATTACHMENT_GUID"))));
  }

  /** RESULTS_521_OPENING_PROJ_LIST.GET vs Proj521Service.list. */
  static ReadScreen s521() {
    return ReadScreen.opening("521", "Projects of an opening", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_521_OPENING_PROJ_LIST", "GET"), tombstoneGet(id, ctx.user()),
        () -> ctx.bean(Proj521Service.class).list(id, ctx.user()),
        ScreenMapping.screen().ignoreLegacy("P_OPENING_GROSS_AREA")
            .list("P_RESULTS", "", "silvicultureProjectId"))));
  }

  /** RESULTS_610_EVENT_TRACK_HIST.GET type O vs Evt610Service.opening. */
  static ReadScreen s610() {
    return ReadScreen.opening("610", "Event history", (ctx, id) -> List.of(new Case("opening " + id,
        ProcSignature.load("RESULTS_610_EVENT_TRACK_HIST", "MAINLINE"),
        Map.of("P_ACTION", "GET", "P_TYPE", "O", "P_OPENING_ID", Long.toString(id)),
        () -> ctx.bean(Evt610Service.class).opening(id, ctx.user()),
        ScreenMapping.all()
            .ignoreLegacy("P_TYPE", "P_OPENING_ID", "P_REGIME_ID", "P_STANDARDS_.*", "P_OBJECTIVE")
            .ignoreModern("type", "opening.openingId", "standards.*")
            .list("P_RESULTS", "rows", "auditEventId", "stockingEventHistoryId")
            .ignoreFields("P_RESULTS", "descriptionTruncated")
            .column("P_RESULTS", "OPENING_AMENDMENT_NUMBER", "amendmentNumber"))));
  }

  /** RESULTS_615_EVENT_TRACK_DET.GET type O per event vs Evt615Service.opening. */
  static ReadScreen s615() {
    return ReadScreen.opening("615", "Event detail", (ctx, id) -> {
      List<Case> cases = new ArrayList<>();
      for (Long ev : ctx.ids("SELECT results_audit_event_id FROM the.results_audit_event"
          + " WHERE opening_id = :openingId ORDER BY results_audit_event_id DESC" + limit(), id)) {
        cases.add(new Case("opening " + id + " / event " + ev,
            ProcSignature.load("RESULTS_615_EVENT_TRACK_DET", "MAINLINE"),
            Map.of("P_ACTION", "GET", "P_TYPE", "O", "P_OPENING_ID", Long.toString(id),
                "P_RESULTS_AUDIT_EVENT_ID", ev.toString()),
            () -> ctx.bean(Evt615Service.class).opening(id, ev, ctx.user()),
            ScreenMapping.all()
                .alias("P_CP_ID", "opening.cuttingPermitId")
                .alias("P_CLIENT_LOCN_CODE", "opening.location")
                .alias("P_ACTION_DATE", "eventDate")
                .alias("P_DESCRIPTION", "event")
                .alias("P_OPENING_AMENDMENT_NUMBER", "amendmentNumber")
                .ignoreLegacy("P_TYPE", "P_OPENING_ID", "P_RESULTS_AUDIT_EVENT_ID", "P_STANDARDS_.*")
                .ignoreModern("type", "opening.openingId", "standards.*")
                .unorderedList("P_RESULTS", "rows", "tableName", "columnName", "businessIdentifier", "oldValue",
                    "newValue")
                .ignoreFields("P_RESULTS", "columnLabel")));
      }
      return cases;
    });
  }

  // ---------------------------------------------------------------- searches

  /** RESULTS_201_INBOX_SRCH.GET for a few criteria vs Inbox201SearchService.search. */
  static ReadScreen s201() {
    return ReadScreen.global("201", "Inbox search", (ctx, ignored) -> {
      List<Case> cases = new ArrayList<>();
      List<Map<String, Object>> subs = ctx.rows("SELECT opening_id, admin_district_no FROM the.opening"
          + " WHERE opening_status_code = 'SUB' ORDER BY opening_id DESC FETCH FIRST 1 ROWS ONLY", null);
      List<String[]> criteria = new ArrayList<>();
      criteria.add(new String[] {"status SUB", "SUB", null, null});
      criteria.add(new String[] {"status AMD", "AMD", null, null});
      if (!subs.isEmpty()) {
        Object district = subs.get(0).get("ADMIN_DISTRICT_NO");
        criteria.add(new String[] {"status SUB, district " + district, "SUB",
            district == null ? null : district.toString(), null});
        criteria.add(new String[] {"opening " + subs.get(0).get("OPENING_ID"), null, null,
            subs.get(0).get("OPENING_ID").toString()});
      }
      for (String[] c : criteria) {
        Map<String, Object> in = new LinkedHashMap<>();
        in.put("P_ACTION", "GET");
        in.put("P_USER_TYPE", ctx.user().ministry() ? "M" : "L");
        in.put("P_USER_ROLE", ctx.user().effectiveRole());
        in.put("P_CLIENT_NUMBER", ctx.user().ministry() ? null : ctx.user().clientNumber());
        in.put("P_OPENING_STATUS_CODE", c[1]);
        in.put("P_ADMIN_DISTRICT_NO", c[2]);
        in.put("P_OPENING_ID", c[3]);
        in.put("P_SORT_BY", "T");
        in.put("P_PREAPPROVED_IND", "N");
        in.put("P_UPDATE_USERID", ctx.user().userId());
        Inbox201SearchRequest req = new Inbox201SearchRequest(c[2], null, null, null, null, c[3], null, null, null,
            null, null, null, null, c[1], null, null, "T", false);
        cases.add(new Case(c[0], ProcSignature.load("RESULTS_201_INBOX_SRCH", "MAINLINE"), in,
            () -> ctx.bean(Inbox201SearchService.class).search(req, ctx.user()),
            ScreenMapping.all()
                .ignoreLegacy("P_USER_TYPE", "P_USER_ROLE", "P_CLIENT_NUMBER", "P_CLIENT_LOCN_CODE", "P_OPENING_.*",
                    "P_ADMIN_DISTRICT_NO", "P_PREAPPROVED_IND", "P_UPDATE_USERID", "P_XML_FILE_NAME",
                    "P_LICENSEE_OPENING_ID", "P_CUT_BLOCK_ID", "P_TIMBER_MARK", "P_CUTTING_PERMIT_ID",
                    "P_LICENCE_NO", "P_STANDARDS_ID", "P_REJECT_NOTE", ".*_REVISION_COUNT", "P_AUDIT_EVENT_ID")
                .ignoreModern("bulkApproveVisible", "approveSelectedEnabled", "clientName")
                .list("P_RESULTS", "rows", "inboxType", "openingId", "amendmentNumber", "reliefApplicationId",
                    "amalgamationId", "standardsId")
                .column("P_RESULTS", "OPEN_ID", "openingId")
                .column("P_RESULTS", "OPENING_AMENDMENT_NUMBER", "amendmentNumber")
                .column("P_RESULTS", "SILV_RELIEF_APPLICATION_ID", "reliefApplicationId")
                .column("P_RESULTS", "OPENING_AMALGAMATION_ID", "amalgamationId")
                .ignoreColumns("P_RESULTS", "CBOA_REVISION_COUNT", "SSU_REVISION_COUNT")
                .ignoreFields("P_RESULTS", "actions.*")));
      }
      return cases;
    });
  }

  /** RESULTS_501_STDS_SRCH.GET for a few regimes vs StandardsSearchService.search (all pages). */
  static ReadScreen s501() {
    return ReadScreen.global("501", "Standards search", (ctx, ignored) -> {
      List<Case> cases = new ArrayList<>();
      for (Map<String, Object> r : ctx.rows("SELECT standards_regime_id, standards_regime_status_code"
          + " FROM the.standards_regime ORDER BY standards_regime_id DESC FETCH FIRST 3 ROWS ONLY", null)) {
        String regime = r.get("STANDARDS_REGIME_ID").toString();
        String status = r.get("STANDARDS_REGIME_STATUS_CODE") == null ? null
            : r.get("STANDARDS_REGIME_STATUS_CODE").toString();
        cases.add(s501Case(ctx, "regime " + regime, regime, null));
        if (status != null) cases.add(s501Case(ctx, "regime " + regime + " + status " + status, regime, status));
      }
      return cases;
    });
  }

  private static Case s501Case(Context ctx, String subject, String regimeId, String status) {
    Map<String, Object> in = new LinkedHashMap<>();
    in.put("P_ACTION", "GET");
    in.put("P_STANDARDS_REGIME_ID", regimeId);
    in.put("P_STANDARDS_REGIME_STATUS_CODE", status);
    in.putAll(userParams(ctx.user()));
    StandardsSearchRequest req = new StandardsSearchRequest(null, null, regimeId, null, null, null, null, null, null,
        null, status, null, null, null, null, null, null, null);
    return new Case(subject, ProcSignature.load("RESULTS_501_STDS_SRCH", "MAINLINE"), in, () -> {
      StandardsSearchService svc = ctx.bean(StandardsSearchService.class);
      List<StandardsSearchRow> all = new ArrayList<>();
      StandardsSearchResponse page;
      int p = 0;
      do {
        page = svc.search(req, p++);
        all.addAll(page.content());
      } while (!page.content().isEmpty() && all.size() < page.totalElements() && p < 200);
      return Map.of("content", all, "clientName", page.clientName() == null ? "" : page.clientName());
    }, ScreenMapping.all()
        .ignoreLegacy("P_ORG_UNIT_NO", "P_CLIENT_NUMBER", "P_STANDARDS_.*", "P_FSP_ID", "P_DEFAULT_IND",
            "P_PREFERRED_SPECIES", "P_GEOGRAPHIC_DESCRIPTION", "P_ACCEPTABLE_SPECIES", "P_BGC_.*", "P_BEC_.*")
        .list("P_RESULTS", "content", "standardsRegimeId")
        .column("P_RESULTS", "DESCRIPTION", "statusDescription")
        .ignoreColumns("P_RESULTS", "FSP_ID_AND_AMD_NUM_LIST")
        .ignoreFields("P_RESULTS", "detailsReadOnly"));
  }
}
