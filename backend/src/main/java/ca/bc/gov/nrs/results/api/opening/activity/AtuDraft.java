package ca.bc.gov.nrs.results.api.opening.activity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Set;

/**
 * The state {@code RESULTS_ATU} kept in package variables between {@code init}, the setters, {@code validate}
 * and {@code add / change / remove} (V9.00850 body 7-240): the current value of every column ({@code g_x}),
 * which columns the caller set ({@code gb_x = 'Y'}), the pa values ({@code g_pa_x} / {@code gb_pa_x}), the
 * Silviculture Project business key ({@code g_project_id}) and the previous row ({@code r_previous}).
 *
 * <p>One draft per activity per request (legacy's session-global state is gone: S4). Build it the way the legacy
 * caller drove the package:
 * <pre>{@code
 * AtuDraft d = AtuDraft.create();                       // results_atu.init            (316 ADD, 317 SAVE, 531 COPY)
 * AtuDraft d = AtuDraft.of(reader.require(atuId));      // results_atu.init(id) + get  (316 CHANGE, 315/316/317 REMOVE)
 * d.set(AtuColumn.SILV_BASE_CODE, "PL")                 // set_silv_base_code
 *  .pa(AtuPa.TECHNIQUE_CODE, "PL")                       // set_pa_technique_code
 *  .projectId("PL2006DCR0005")                           // set_project_id
 *  .revisionCount(screenRevision);                       // set_revision_count
 * }</pre>
 *
 * <p>Semantics kept from legacy:
 * <ul>
 *   <li>{@code change} writes only the columns that were set; setting {@code null} writes NULL. An empty string
 *       is NULL (Oracle VARCHAR2).</li>
 *   <li>{@link #of} loads values without marking them set, and fills the pa values from the actual or planned
 *       columns ({@code set_plans_and_actuals}).</li>
 *   <li>{@link #isActual()} uses the <b>current</b> {@code RESULTS_IND} and {@code ATU_COMPLETION_DATE} (loaded or
 *       set), not the pa completion date.</li>
 *   <li>The routing of pa values ({@code reconcile_planned_vs_actual}) is done by {@link AtuValidator#validate} and
 *       again by {@link AtuStore#add} / {@link AtuStore#change}, exactly as legacy ran it in each; it is not
 *       idempotent when an actual activity's completion date is cleared (the second pass then routes to the
 *       planned columns), and that is reproduced.</li>
 * </ul>
 */
public final class AtuDraft {

  private Long activityTreatmentUnitId;
  private Long activityTuSeqNo;
  private Long revisionCount;
  private String projectId;
  private final EnumMap<AtuColumn, Object> values = new EnumMap<>(AtuColumn.class);
  private final EnumSet<AtuColumn> set = EnumSet.noneOf(AtuColumn.class);
  private final EnumMap<AtuPa, Object> pa = new EnumMap<>(AtuPa.class);
  private final EnumSet<AtuPa> paSet = EnumSet.noneOf(AtuPa.class);
  private AtuRecord previous;

  private AtuDraft() {}

  /** {@code RESULTS_ATU.init} (no id): everything NULL, nothing set. */
  public static AtuDraft create() {
    return new AtuDraft();
  }

  /**
   * {@code RESULTS_ATU.init(id)} when the row exists: {@code get} loaded every column (no set flags), then
   * {@code set_plans_and_actuals}. The loaded revision count is kept until {@link #revisionCount} replaces it.
   * For an id that no longer exists legacy left everything NULL; use {@code create().activityTreatmentUnitId(id)}.
   */
  public static AtuDraft of(AtuRecord r) {
    AtuDraft d = new AtuDraft();
    d.activityTreatmentUnitId = r.activityTreatmentUnitId();
    d.activityTuSeqNo = r.activityTuSeqNo();
    d.revisionCount = r.revisionCount();
    for (AtuColumn c : AtuColumn.values()) d.values.put(c, r.value(c));
    boolean actual = d.isActual();
    for (AtuPa p : AtuPa.values()) d.pa.put(p, d.values.get(p.column(actual)));
    return d;
  }

  // ── setters (the public RESULTS_ATU setters) ──────────────────────────

  /**
   * {@code set_<column>}: the value is written by change even when NULL. The actual/planned columns
   * ({@link AtuColumn#routed()}) had private setters in legacy; use {@link #pa} for them.
   */
  public AtuDraft set(AtuColumn c, Object value) {
    if (c.routed()) {
      throw new IllegalArgumentException(c + " is set through AtuPa." + paOf(c) + " (legacy set_pa_*)");
    }
    setColumn(c, value);
    return this;
  }

  /** {@code set_pa_<x>}: routed to the actual or planned column by reconcile. */
  public AtuDraft pa(AtuPa p, Object value) {
    pa.put(p, coerce(p.actual(), value));
    paSet.add(p);
    return this;
  }

  /** {@code set_project_id}: the Silviculture Project business key ({@code PL2006DCR0005}). */
  public AtuDraft projectId(String businessKey) {
    this.projectId = businessKey == null || businessKey.isEmpty() ? null : businessKey;
    return this;
  }

  /** {@code set_activity_treatment_unit_id}. */
  public AtuDraft activityTreatmentUnitId(Long id) {
    this.activityTreatmentUnitId = id;
    return this;
  }

  /** {@code set_activity_tu_seq_no} (add only; defaults to MAX+1 for the opening). */
  public AtuDraft activityTuSeqNo(Long seq) {
    this.activityTuSeqNo = seq;
    return this;
  }

  /** {@code set_revision_count}: the revision the caller loaded (change / remove lock on it). */
  public AtuDraft revisionCount(Long rc) {
    this.revisionCount = rc;
    return this;
  }

  // ── getters (the RESULTS_ATU getters) ─────────────────────────────────

  public Long activityTreatmentUnitId() {
    return activityTreatmentUnitId;
  }

  public Long activityTuSeqNo() {
    return activityTuSeqNo;
  }

  public Long revisionCount() {
    return revisionCount;
  }

  public String projectId() {
    return projectId;
  }

  /** {@code get_<column>}: the current value (loaded or set). */
  public Object value(AtuColumn c) {
    return values.get(c);
  }

  /** {@code gb_<column> = 'Y'}. */
  public boolean isSet(AtuColumn c) {
    return set.contains(c);
  }

  /** The set columns, in UPDATE order. */
  public Set<AtuColumn> setColumns() {
    return EnumSet.copyOf(set);
  }

  /** {@code get_pa_<x>}. */
  public Object pa(AtuPa p) {
    return pa.get(p);
  }

  /** {@code gb_pa_<x> = 'Y'}. */
  public boolean isPaSet(AtuPa p) {
    return paSet.contains(p);
  }

  /** {@code GET_SILV_BASE_CODE}. */
  public String silvBaseCode() {
    return (String) values.get(AtuColumn.SILV_BASE_CODE);
  }

  /** {@code GET_RESULTS_IND}. */
  public String resultsInd() {
    return (String) values.get(AtuColumn.RESULTS_IND);
  }

  public Long openingId() {
    return (Long) values.get(AtuColumn.OPENING_ID);
  }

  /** {@code activity_is_actual}: current {@code RESULTS_IND = 'Y'} or current completion date not null. */
  public boolean isActual() {
    return "Y".equals(resultsInd()) || values.get(AtuColumn.ATU_COMPLETION_DATE) != null;
  }

  /** {@code activity_is_planned}. */
  public boolean isPlanned() {
    return !isActual();
  }

  /** {@code activity_is_planting}: base PL or DS. */
  public boolean isPlanting() {
    return "PL".equals(silvBaseCode()) || "DS".equals(silvBaseCode());
  }

  /** {@code activity_is_pruning}: base PR. */
  public boolean isPruning() {
    return "PR".equals(silvBaseCode());
  }

  /** {@code activity_is_denudation}: base DN. */
  public boolean isDenudation() {
    return "DN".equals(silvBaseCode());
  }

  // ── package internals ─────────────────────────────────────────────────

  /** The private setters (also used for defaults that legacy set with a setter, so they are written). */
  void setColumn(AtuColumn c, Object value) {
    values.put(c, coerce(c, value));
    set.add(c);
  }

  /**
   * {@code reconcile_planned_vs_actual}: each set pa value goes to the actual column when the activity is
   * actual (decided once, before any routing), else to the planned column, marking it set.
   */
  void reconcilePlannedVsActual() {
    boolean actual = isActual();
    for (AtuPa p : AtuPa.values()) {
      if (paSet.contains(p)) setColumn(p.column(actual), pa.get(p));
    }
  }

  /** {@code r_previous} (null until loaded or when the row does not exist). */
  AtuRecord previous() {
    return previous;
  }

  void previous(AtuRecord r) {
    this.previous = r;
  }

  private static AtuPa paOf(AtuColumn c) {
    for (AtuPa p : AtuPa.values()) if (p.actual() == c || p.planned() == c) return p;
    return null;
  }

  private static Object coerce(AtuColumn c, Object v) {
    // Oracle VARCHAR2: '' is NULL.
    if (v == null || (v instanceof String str && str.isEmpty())) return null;
    Class<?> t = c.type();
    if (t == BigDecimal.class && v instanceof Number n && !(v instanceof BigDecimal)) {
      return new BigDecimal(n.toString());
    }
    if (t == Long.class && v instanceof Number n && !(v instanceof Long)) return n.longValue();
    if (t == LocalDate.class && v instanceof LocalDateTime dt) return dt.toLocalDate();
    if (!t.isInstance(v)) {
      throw new IllegalArgumentException(c + " expects " + t.getSimpleName() + ", got " + v.getClass().getSimpleName());
    }
    return v;
  }
}
