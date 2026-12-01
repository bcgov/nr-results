package ca.bc.gov.nrs.results.api.xml.pipeline;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.w3c.dom.Element;

/**
 * The per-opening state legacy kept in the {@code RESULTS_ACCUMU_*_TEMP} tables and package globals, for one
 * {@code rst:Opening} of a submission (docs/legacy/esf-submissions.md §5-§9). Created by the orchestrator, filled by
 * the three areas ({@link XmlOpeningArea}, {@link XmlStandardsArea}, {@link XmlActivityArea}) in legacy call order,
 * discarded after the opening (the temp tables were cleared per opening).
 *
 * <p>Shared fields are the ones more than one area reads. Anything an area keeps only for itself goes in
 * {@link #attachment}. A field set by one area and read by another is documented on the field; if you need another
 * shared value, add a field here and say so in your report (the integrator owns this class).
 */
public class XmlOpeningWork {

  private final XmlSubmissionContext submission;
  private final Element opening;
  private final List<XmlMessage> messages = new ArrayList<>();
  private final Map<Class<?>, Object> attachments = new HashMap<>();

  /** Resolved / generated OPENING_ID (VALID_OPENING; null until then; 0 = none found by get_opening_id). */
  public Long openingId;
  /** {@code g_opening_action_code}: I, O, U, C, V, A, M (set by accumulate_opening; null without OpeningDefinition). */
  public String actionCode;
  /** OPEN_CATEGORY_CODE as accumulated (submitted or existing). */
  public String openCategoryCode;
  /** OPENING.OPENING_STATUS_CODE of an existing opening (null for a new one). */
  public String existingOpeningStatusCode;
  /** ADMIN_DISTRICT_NO of the opening row being accumulated. */
  public Long adminDistrictNo;
  /** Opening geometry present ({@code spatial_present_ind}). */
  public boolean openingSpatialPresent;
  /** {@code results_opening_validation.opening_spatial_only} (set by the opening area after accumulation). */
  public boolean openingSpatialOnly;
  /** {@code standard_spatial_only} (set by the standards area after accumulation). */
  public boolean standardsSpatialOnly;
  /** Accumulated SUs: UPPER(standards_unit_id) -> STOCKING_STANDARD_UNIT_ID (standards area; read by polygons, milestones). */
  public final Map<String, Long> ssuIdsByLabel = new LinkedHashMap<>();
  /** The opening contains a MilestoneDeclaration (declarer roles needed, §12.2). */
  public boolean hasMilestoneDeclaration;

  // process_xml_submission package flags (C.2).
  /** {@code v_process_silv_or_distrubance}. */
  public boolean processedSilvOrDisturbance;
  /** {@code v_process_fc}. */
  public boolean processedForestCover;
  /** {@code v_process_milestone}. */
  public boolean processedMilestone;
  /** {@code v_opening_update_ind}. */
  public boolean openingUpdateInd;
  /** {@code v_opening_status_code} ('SUB' for a silviculture prescription amendment). */
  public String openingStatusOverride;
  /**
   * Legacy left C.2 step 6 early (the remaining posting steps of every area are skipped) — set by the opening area
   * when C.3 process_user_data fails or C.8 meets an invalid forest cover geometry. Areas check it at the start of
   * each process method; the orchestrator also stops calling process steps once it is set.
   */
  public boolean processAborted;

  public XmlOpeningWork(XmlSubmissionContext submission, Element opening) {
    this.submission = submission;
    this.opening = opening;
  }

  public XmlSubmissionContext submission() {
    return submission;
  }

  /** The namespace-aware DOM of this {@code rst:Opening} (already XSD-valid). */
  public Element opening() {
    return opening;
  }

  public void add(XmlMessage m) {
    messages.add(m);
  }

  public List<XmlMessage> messages() {
    return messages;
  }

  /** Legacy stopped the opening at the first step that returned any message (every kind is fatal, §3.1). */
  public boolean hasErrors() {
    return !messages.isEmpty();
  }

  /** Area-private state, created on first use. */
  @SuppressWarnings("unchecked")
  public <T> T attachment(Class<T> type, Supplier<T> create) {
    return (T) attachments.computeIfAbsent(type, k -> create.get());
  }
}
