package ca.bc.gov.nrs.results.api.projects;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.activity.AtuAudit;
import ca.bc.gov.nrs.results.api.opening.activity.AtuColumn;
import ca.bc.gov.nrs.results.api.opening.activity.AtuDraft;
import ca.bc.gov.nrs.results.api.opening.activity.AtuReader;
import ca.bc.gov.nrs.results.api.opening.activity.AtuRecord;
import ca.bc.gov.nrs.results.api.opening.activity.AtuStore;
import ca.bc.gov.nrs.results.api.opening.write.LockedWrite;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import ca.bc.gov.nrs.results.api.validation.ClientField;
import ca.bc.gov.nrs.results.api.validation.LegacyValidators;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS525 Maintain Project ({@code Results525MaintainProjectAction}, {@code RESULTS_525_MAINTAIN_PROJECTS} get /
 * save / remove / save_item / remove_item, {@code RESULTS_SILVICULTURE_PROJECT}, and the Add Activity assignment
 * {@code RESULTS_105_ACTIVITY_SEARCH.assign_activities}); docs/legacy/screens.md "P525", docs/projects.md.
 *
 * <p>Differences from legacy, on purpose:
 * <ul>
 *   <li>The button rules legacy only applied by disabling buttons ({@code getUserPermission}, Add Activity on a
 *       Cancelled or unsaved project) are re-checked here ({@code results.error.forbidden}, as S9).</li>
 *   <li>R7: a stale project, activity or delete always rolls back with {@code record.modified2}: {@code remove_item}
 *       discarded the error and committed; {@code save_item} / {@code remove_item} of an activity that no longer
 *       exists (or left the project) did nothing silently.</li>
 *   <li>R25 (ruling pending, built as recommended): Add Activity sends the project revision, so the project touch
 *       of {@code assign_activities} matches, and a stale project rolls the assignment back. Legacy never sent the
 *       revision, so the touch never matched and the ignored error left the ATU update committed.</li>
 *   <li>{@code r_prev} (the "previous" project row) was a package global never cleared between calls on a pooled
 *       session, so the status rules could compare with another project's status; here it is always this
 *       project's stored row.</li>
 * </ul>
 */
@Service
public class Proj525Service {

  /** Who is calling: the user and the role facts the button managers read. */
  public record Caller(UserContext user, boolean systemAdmin, boolean projectView) {}

  static final String ADD_DESCRIPTION = "Project record entry";
  static final String CHANGE_DESCRIPTION = "Project details modified";
  static final String DELETE_DESCRIPTION = "Project deleted";
  static final RuleViolation FORBIDDEN = RuleViolation.error("results.error.forbidden");

  private final Proj525Dao dao;
  private final ClientDao clients;
  private final AtuReader atus;
  private final AtuStore atuStore;
  private final AtuAudit atuAudit;
  private final AuditService audit;
  private final NamedParameterJdbcTemplate jdbc;
  private final MessageSource messages;

  public Proj525Service(Proj525Dao dao, ClientDao clients, AtuReader atus, AtuStore atuStore, AtuAudit atuAudit,
      AuditService audit, NamedParameterJdbcTemplate jdbc, MessageSource messages) {
    this.dao = dao;
    this.clients = clients;
    this.atus = atus;
    this.atuStore = atuStore;
    this.atuAudit = atuAudit;
    this.audit = audit;
    this.jdbc = jdbc;
    this.messages = messages;
  }

  // ── reads ─────────────────────────────────────────────────────────────

  /**
   * Add New / menu entry: a blank form. The permission is judged on the default org unit (a district user's own;
   * {@code setDefaults}).
   */
  public Proj525Views.Screen blank(Caller c) {
    String org = "D".equals(c.user().orgLevel()) && c.user().orgUnitNo() != null ? c.user().orgUnitNo().toString()
        : "";
    return new Proj525Views.Screen(null, List.of(), Proj525Rules.userPermission(c.user(), c.systemAdmin(), org),
        c.projectView(), List.of());
  }

  /** Details from 520 / 521, or the URL: {@code get} by SILVICULTURE_PROJECT_ID. */
  @Transactional(readOnly = true)
  public Proj525Views.Screen get(long silvicultureProjectId, Caller c) {
    return load(silvicultureProjectId, c, List.of());
  }

  /**
   * Go: the "Go" validator chain, then {@code get} by the business key pieces (base and org code upper-cased by
   * {@code ProjectDataManager}, the sequence as typed; exact match in {@code get_key}). Not found is
   * "Project ID not found in RESULTS.".
   */
  @Transactional(readOnly = true)
  public Proj525Views.Screen lookup(String searchProjectId, Caller c) {
    String id = searchProjectId == null ? "" : searchProjectId;
    RuleViolation v = Proj525Rules.go(id);
    if (v != null) throw new BusinessRuleException(v);
    SilvProjectKey k = SilvProjectKey.parse(id);
    Long key = dao.keyOf(new SilvProjectKey(k.silvBaseCode().toUpperCase(Locale.ROOT), k.fiscalYear(),
        k.orgUnitCode().toUpperCase(Locale.ROOT), k.projectSequence()));
    if (key == null) throw new BusinessRuleException(notFound());
    return load(key, c, List.of());
  }

  Proj525Views.Screen load(long id, Caller c, List<UiMessage> msgs) {
    Map<String, Object> p = dao.project(id);
    if (p == null) throw new BusinessRuleException(notFound());
    List<Proj525Views.Unit> units = dao.units(id).stream().map(Proj525Service::unit).toList();
    Proj525Views.Project project = project(p, dao.figures(id, str(p.get("UNIT_BID_CODE"))));
    return new Proj525Views.Screen(project, units,
        Proj525Rules.userPermission(c.user(), c.systemAdmin(), project.orgUnitNo()), c.projectView(), msgs);
  }

  Proj525Views.Project project(Map<String, Object> p, SilvProjectFigures.Aggregates a) {
    String client = str(p.get("CLIENT_NUMBER"));
    String avgCost = SilvProjectFigures.text(SilvProjectFigures.avgUnitCost(a.costSum(), a.amountSum(),
        a.costBidPriceSum()));
    String avgBid = SilvProjectFigures.text(SilvProjectFigures.avgUnitBidPrice(a.avgBidPrice(), a.bidPriceSum()));
    String[] avg = SilvProjectFigures.avgLabelAndValue(avgCost, avgBid);
    String planned = SilvProjectFigures.text(SilvProjectFigures.plannedOnsiteCost(a));
    String actual = SilvProjectFigures.text(SilvProjectFigures.actualOnsiteCost(a));
    String[] onSite = SilvProjectFigures.onSiteLabelAndValue(planned, actual);
    String base = str(p.get("SILV_BASE_CODE"));
    String fy = num(p.get("FISCAL_YEAR"));
    String orgCode = str(p.get("ORG_UNIT_CODE"));
    return new Proj525Views.Project(((Number) p.get("SILVICULTURE_PROJECT_ID")).longValue(),
        str(p.get("PROJECT_ID")), base + fy + orgCode, base, fy, num(p.get("ORG_UNIT_NO")), orgCode,
        str(p.get("PROJECT_SEQUENCE")), str(p.get("PROJECT_LOCATION")), str(p.get("SILV_PROJECT_STATUS_CODE")), client,
        client.isEmpty() ? "" : str(clients.clientName(client)), str(p.get("START_DATE")), str(p.get("VIEW_DATE")),
        str(p.get("COORDINATOR_USERID")), num(p.get("OVERHEAD_COST")), str(p.get("CREW_CONTRACT_HIRE_CODE")),
        str(p.get("DIST_ADMIN_ZONE")), str(p.get("UNIT_BID_CODE")), str(p.get("PROJECT_COMMENTS_IND")), avgCost,
        avgBid, avg[0], avg[1], planned, actual, onSite[0], onSite[1], SilvProjectFigures.text(a.completedArea()),
        SilvProjectFigures.text(a.completedTrees()), SilvProjectFigures.text(a.completedPlots()),
        SilvProjectFigures.text(a.remainingArea()),
        SilvProjectFigures.text(SilvProjectFigures.remainingTrees(a.plannedTrees(), a.actualTrees())),
        SilvProjectFigures.text(a.remainingPlots()), num(p.get("TOTAL_BID_PRICE")), str(p.get("COMPLETION_DATE")),
        ((Number) p.get("REVISION_COUNT")).longValue());
  }

  static Proj525Views.Unit unit(Map<String, Object> r) {
    return new Proj525Views.Unit(num(r.get("PROJECT_UNIT_ID")), str(r.get("OPENING_MAPSHEET")),
        ((Number) r.get("ACTIVITY_TREATMENT_UNIT_ID")).longValue(), ((Number) r.get("OPENING_ID")).longValue(),
        str(r.get("SILV_BASE_CODE")), str(r.get("SILV_TECHNIQUE_CODE")), str(r.get("SILV_METHOD_CODE")),
        str(r.get("DIST_ADMIN_ZONE")), num(r.get("TREATMENT_AMOUNT")), str(r.get("UNIT_BID_PRICE")),
        str(r.get("COMPLETION_DATE")), num(r.get("ACTUAL_TREATMENT_COST")),
        ((Number) r.get("ATU_REVISION_COUNT")).longValue());
  }

  // ── Save ──────────────────────────────────────────────────────────────

  /**
   * Save: the Struts validators, then {@code RESULTS_525_MAINTAIN_PROJECTS.save} (every setter, {@code validate},
   * then {@code add} or {@code change}), then the re-GET with "Save successful.".
   *
   * @param id null for a new project
   */
  @Transactional
  public Proj525Views.Screen save(Long id, Proj525Requests.Save r, Caller c) {
    Map<String, Object> stored = null;
    if (id != null) {
      stored = dao.lockRow(id);
      if (stored == null) throw new BusinessRuleException(RevisionCheck.modified2());
    }
    // Org unit and project type were disabled for a saved project: the stored values were posted back.
    String orgUnitNo = stored == null ? r.orgUnitNo() : num(stored.get("ORG_UNIT_NO"));
    String base = stored == null ? r.silvBaseCode() : str(stored.get("SILV_BASE_CODE"));
    if (!Proj525Rules.userPermission(c.user(), c.systemAdmin(), orgUnitNo)) throw new BusinessRuleException(FORBIDDEN);
    Proj525Requests.Save form = new Proj525Requests.Save(orgUnitNo, base, r.projectSequence(), r.distAdminZone(),
        r.projectLocation(), r.clientNumber(), r.projectStatusCode(), r.viewDate(), r.startDate(),
        r.coordinatorUserid(), r.unitBidCode(), r.crewContractHireCode(), r.totalOverheadCost(), r.revisionCount());

    String client = ClientField.resolve(jdbc, form.clientNumber());
    List<String> completions = id == null ? List.of()
        : dao.units(id).stream().map(u -> str(u.get("COMPLETION_DATE"))).toList();
    Proj525Rules.save(form, client, completions).throwIfAny();

    SilvProjectRules.Values v = values(form, client, stored == null ? null : dec(stored.get("FISCAL_YEAR")));
    String storedStatus = stored == null ? null : str0(stored.get("SILV_PROJECT_STATUS_CODE"));
    SilvProjectRules.ActivityCounts counts = dao.activityCounts(id);
    List<RuleViolation> errors = new ArrayList<>();
    SilvProjectRules.mandatories(v, counts, errors);
    if (v.silvBaseCode() != null && v.orgUnitNo() != null && v.projectSequence() != null) {
      BigDecimal fy = SilvProjectRules.derivedFiscalYear(v.fiscalYear(), v.startDate());
      add(errors, SilvProjectRules.duplicate(id, dao.duplicate(v.silvBaseCode(), fy, v.orgUnitNo(),
          v.projectSequence())));
    }
    SilvProjectRules.status(v.projectStatusCode(), storedStatus, counts, errors);
    add(errors, SilvProjectRules.adminZone(v.orgUnitNo(), v.distAdminZone(),
        v.orgUnitNo() != null && v.distAdminZone() != null && dao.adminZoneOfOrg(v.orgUnitNo(), v.distAdminZone())));
    add(errors, SilvProjectRules.startDate(v.orgUnitNo(), v.distAdminZone(),
        v.orgUnitNo() == null || v.distAdminZone() == null ? 0 : dao.completedBefore(id, v.startDate())));
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);

    long saved;
    if (id == null) {
      SilvProjectRules.Values add = SilvProjectRules.addDefaults(v);
      saved = dao.nextId();
      audit.stop();
      audit.startEvent(AuditEventRequest.forProject(saved, "UPD", ADD_DESCRIPTION, c.user().userId()));
      dao.insert(saved, add, c.user());
      audit.record("SILVICULTURE_PROJECT", "I", null, dao.row(saved));
    } else {
      if (r.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
      saved = id;
      SilvProjectRules.Values change = v.withStatus(SilvProjectRules.changeStatus(v.projectStatusCode(),
          storedStatus, counts));
      audit.stop();
      audit.startEvent(AuditEventRequest.forProject(id, "UPD", CHANGE_DESCRIPTION, c.user().userId()));
      LockedWrite.update(Proj525Dao.TABLE)
          .set("silv_base_code", change.silvBaseCode())
          .set("fiscal_year", change.fiscalYear())
          .set("org_unit_no", change.orgUnitNo())
          .set("project_sequence", change.projectSequence())
          .set("project_location", change.projectLocation())
          .set("silv_project_status_code", change.projectStatusCode())
          .set("client_number", change.clientNumber())
          .set("start_date", change.startDate())
          .set("view_date", change.viewDate())
          .set("coordinator_userid", change.coordinatorUserid())
          .set("overhead_cost", change.overheadCost())
          .set("crew_contract_hire_code", change.crewContractHireCode())
          .set("dist_admin_zone", change.distAdminZone())
          .set("unit_bid_code", change.unitBidCode())
          .where("silviculture_project_id", id)
          .revision(r.revisionCount())
          .by(c.user())
          .execute(jdbc);
      audit.record("SILVICULTURE_PROJECT", "U", stored, dao.row(id));
    }
    return load(saved, c, List.of(UiMessage.info(text("results.web.warning.save.success", "Save successful."))));
  }

  /** The setters of {@code save}: empty text is NULL, the sequence upper-cased, dates and numbers converted. */
  static SilvProjectRules.Values values(Proj525Requests.Save f, String client, BigDecimal storedFiscalYear) {
    String seq = n(f.projectSequence());
    return new SilvProjectRules.Values(n(f.silvBaseCode()), storedFiscalYear,
        n(f.orgUnitNo()) == null ? null : Long.valueOf(f.orgUnitNo().trim()),
        seq == null ? null : seq.toUpperCase(Locale.ROOT), n(f.projectLocation()), n(f.projectStatusCode()),
        n(client), date(f.startDate()), date(f.viewDate()), n(f.coordinatorUserid()),
        n(f.totalOverheadCost()) == null ? null : new BigDecimal(f.totalOverheadCost().trim()),
        n(f.crewContractHireCode()), n(f.distAdminZone()), n(f.unitBidCode()));
  }

  // ── Delete ────────────────────────────────────────────────────────────

  /**
   * Delete ({@code remove}): {@code validate_remove} on the stored project, then the comment links (R47: their
   * comments are orphaned, as legacy), the DEL event "Project deleted", and the DELETE at the loaded revision.
   * Returns the blank form with "Delete successful." ({@code formBean.clear()}).
   */
  @Transactional
  public Proj525Views.Screen delete(long id, Proj525Requests.Delete r, Caller c) {
    Map<String, Object> stored = dao.lockRow(id);
    if (stored == null || r.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
    if (!Proj525Rules.userPermission(c.user(), c.systemAdmin(), num(stored.get("ORG_UNIT_NO")))) {
      throw new BusinessRuleException(FORBIDDEN);
    }
    List<RuleViolation> errors = new ArrayList<>();
    SilvProjectRules.remove(dao.activityCounts(id).all(), str0(stored.get("SILV_PROJECT_STATUS_CODE")), errors);
    if (!errors.isEmpty()) throw new BusinessRuleException(errors);
    dao.removeComments(id);
    audit.stop();
    audit.startEvent(AuditEventRequest.forProject(id, "DEL", DELETE_DESCRIPTION, c.user().userId()));
    LockedWrite.delete(Proj525Dao.TABLE).where("silviculture_project_id", id).revision(r.revisionCount())
        .execute(jdbc);
    audit.record("SILVICULTURE_PROJECT", "D", stored, null);
    Proj525Views.Screen blank = blank(c);
    return new Proj525Views.Screen(null, List.of(), blank.userPermission(), blank.projectView(),
        List.of(UiMessage.info(text("results.web.warning.delete.success", "Delete successful."))));
  }

  // ── Project units ─────────────────────────────────────────────────────

  /**
   * Save Update ({@code save_item}): the unit-row validators, an opening UPD event, then {@code RESULTS_ATU.change}
   * of the unit bid price only (no {@code RESULTS_ATU.validate}, as legacy), with its post-save (derived project
   * status: register R57) and milestone recalculation.
   */
  @Transactional
  public Proj525Views.Screen saveUnit(long id, long atuId, Proj525Requests.SaveUnit r, Caller c) {
    Map<String, Object> project = requireProject(id, c);
    Proj525Rules.saveUnit(str(project.get("UNIT_BID_CODE")), r.unitBidPrice()).throwIfAny();
    AtuRecord atu = requireUnit(id, atuId, r.atuRevisionCount());
    audit.stop();
    atuAudit.setupAudit(atu.openingId(), null, c.user().userId());
    String price = r.unitBidPrice().trim();
    AtuDraft d = AtuDraft.of(atu)
        .set(AtuColumn.UNIT_BID_PRICE, price.isEmpty() ? null : new BigDecimal(price))
        .revisionCount(r.atuRevisionCount());
    atuStore.change(d, c.user());
    return load(id, c, List.of(UiMessage.info(text("results.web.warning.save.success", "Save successful."))));
  }

  /**
   * Remove ({@code remove_item}): an opening UPD event, then {@code RESULTS_ATU.change} clearing the project and
   * the project unit (the activity stays; the other units keep their numbers); post-save re-derives the old
   * project's status. A stale activity is {@code record.modified2} (legacy discarded the error: R7).
   */
  @Transactional
  public Proj525Views.Screen removeUnit(long id, long atuId, Proj525Requests.RemoveUnit r, Caller c) {
    requireProject(id, c);
    AtuRecord atu = requireUnit(id, atuId, r.atuRevisionCount());
    audit.stop();
    atuAudit.setupAudit(atu.openingId(), null, c.user().userId());
    AtuDraft d = AtuDraft.of(atu)
        .set(AtuColumn.SILVICULTURE_PROJECT_ID, null)
        .set(AtuColumn.PROJECT_UNIT_ID, null)
        .revisionCount(r.atuRevisionCount());
    atuStore.change(d, c.user());
    return load(id, c, List.of(UiMessage.info(text("results.web.warning.delete.success", "Delete successful."))));
  }

  /**
   * Add Activity: the activities picked in RESULTS105 "Activity Search and Select" join the project
   * ({@code assign_activities}: one UPDATE, units numbered after the highest, no audit, no derived status), then
   * the project row is touched at the loaded revision. Register R25: the revision is sent and checked, so a stale
   * project rolls back with {@code record.modified2}.
   */
  @Transactional
  public Proj525Views.Screen assign(long id, Proj525Requests.Assign r, Caller c) {
    Map<String, Object> project = requireProject(id, c);
    if (SilvProjectRules.CANCELLED.equals(str(project.get("SILV_PROJECT_STATUS_CODE")))) {
      throw new BusinessRuleException(FORBIDDEN);
    }
    if (r.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
    if (!r.activityTreatmentUnitIds().isEmpty()) {
      dao.assignActivities(id, r.activityTreatmentUnitIds(), c.user());
      LockedWrite.update(Proj525Dao.TABLE).where("silviculture_project_id", id).revision(r.revisionCount())
          .by(c.user()).execute(jdbc);
    }
    return load(id, c, List.of());
  }

  /** The project (locked), and the user's permission over its org unit (else forbidden). */
  private Map<String, Object> requireProject(long id, Caller c) {
    Map<String, Object> project = dao.lockRow(id);
    if (project == null) throw new BusinessRuleException(RevisionCheck.modified2());
    if (!Proj525Rules.userPermission(c.user(), c.systemAdmin(), num(project.get("ORG_UNIT_NO")))) {
      throw new BusinessRuleException(FORBIDDEN);
    }
    return project;
  }

  /** An activity of this project at a known revision, else {@code record.modified2}. */
  private AtuRecord requireUnit(long id, long atuId, Long revision) {
    AtuRecord atu = atus.find(atuId).orElse(null);
    if (atu == null || revision == null || !Objects.equals(atu.silvicultureProjectId(), id)) {
      throw new BusinessRuleException(RevisionCheck.modified2());
    }
    return atu;
  }

  // ── helpers ───────────────────────────────────────────────────────────

  static RuleViolation notFound() {
    return RuleViolation.error("results.web.usr.database.no.records.found", "Project ID");
  }

  private String text(String key, String fallback) {
    return messages.getMessage(key, null, fallback, Locale.CANADA);
  }

  private static void add(List<RuleViolation> out, RuleViolation v) {
    if (v != null) out.add(v);
  }

  static String str(Object o) {
    return o == null ? "" : o.toString();
  }

  static String str0(Object o) {
    return o == null ? null : o.toString();
  }

  /** NUMBER text as the JDBC getString the beans used. */
  static String num(Object o) {
    if (o == null) return "";
    return o instanceof BigDecimal b ? SilvProjectFigures.text(b) : o.toString();
  }

  static BigDecimal dec(Object o) {
    return Proj525Dao.dec(o);
  }

  static String n(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  static LocalDate date(String s) {
    return s == null || s.trim().isEmpty() ? null : LegacyValidators.parse(s);
  }
}
