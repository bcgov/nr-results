package ca.bc.gov.nrs.results.api.opening.stocking.history;

import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS313 Stocking Standards History and RESULTS314 Stocking Standard History Details
 * (read-only). Spec: docs/legacy/screens.md "S313", "S314"; plsql-catalog
 * RESULTS_313_STOCKING_STD_HIS and RESULTS_314_STCKNG_STD_HIS_DET.
 */
@Service
public class StdsHistoryService {

  /** RESULTS313 screen entry action. */
  public static final String SCREEN_313 = "RESULTS313STDSHISTORYACTION";

  /** RESULTS314 screen entry action. */
  public static final String SCREEN_314 = "RESULTS314STDSHISTORYDETAILACTION";

  /** {@code RESULTS_STCKNG_LYR_ARC_VAR} is a VARRAY(5). */
  static final int MAX_LAYERS = 5;

  private final StdsHistoryDao dao;
  private final TombstoneService tombstones;

  public StdsHistoryService(StdsHistoryDao dao, TombstoneService tombstones) {
    this.dao = dao;
    this.tombstones = tombstones;
  }

  /**
   * RESULTS313 GET: the tombstone view rules ({@code RESULTS_TOMBSTONE.GET_TOMBSTONE_OBJECT}), then
   * every stocking event of the opening, newest first. No rows: the screen shows "No records found.".
   */
  @Transactional(readOnly = true)
  public List<StdsHistory313Row> list(long openingId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    return dao.events(openingId).stream()
        .map(e -> new StdsHistory313Row(e.id(), text(e.amendmentNumber()), nz(e.amendEventTimestamp()),
            nz(e.actionDescription()), Long.toString(e.suCount()), num(e.totalNar()), text(e.esfSubmissionId()),
            nz(e.submittedBy()), nz(e.approvedBy()), nz(e.approveDate())))
        .toList();
  }

  /**
   * RESULTS314 GET ({@code RESULTS_314_STCKNG_STD_HIS_DET.GET}) for the base event and an optional
   * SU, in the package's order:
   * <ol>
   *   <li>compare event = MAX(event id) of the opening below the base id (previous by id);</li>
   *   <li>base SU / compare SU = the requested SU when that event archived it, else that event's
   *       MIN SU ({@code validate_set_base_su} / {@code validate_set_comp_su});</li>
   *   <li>the SU pager = distinct SUs of both events, ascending;</li>
   *   <li>no SU requested and both events archived at least one SU: base SU = MIN over both events
   *       (it may be absent from the base event, which then shows empty); an SU requested: when the
   *       base event archived it, the compare side is forced to it, otherwise the base side is
   *       emptied;</li>
   *   <li>the base event must exist for the opening (legacy: NO_DATA_FOUND to Java); a missing
   *       compare event, or a detail with no or several ecology-archive rows, leaves that side
   *       empty; a missing compare event also suppresses the compare layers.</li>
   * </ol>
   *
   * @param stockingStandardUnitId the SU the pager asked for, or null on entry
   */
  @Transactional(readOnly = true)
  public StdsHistory314Detail detail(long openingId, long eventId, Long stockingStandardUnitId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    Long comp = dao.previousEventId(openingId, eventId);
    List<Long> both = comp == null ? List.of(eventId) : List.of(eventId, comp);

    Long baseSu = validateSetSu(openingId, eventId, stockingStandardUnitId);
    Long compSu = comp == null ? null : validateSetSu(openingId, comp, stockingStandardUnitId);

    List<String> suIds = dao.suList(openingId, both).stream().map(String::valueOf).toList();
    long numSus = dao.countSus(both);
    if (numSus >= 1 && stockingStandardUnitId == null) {
      baseSu = dao.minSu(openingId, both);
    } else if (stockingStandardUnitId != null) {
      if (dao.suMatchesEvent(eventId, stockingStandardUnitId)) {
        compSu = stockingStandardUnitId;
      } else {
        baseSu = null;
      }
    }

    StdsHistoryDao.EventRow base = dao.event(openingId, eventId)
        .orElseThrow(() -> new EntityNotFoundException(StdsHistory314Detail.class, "openingId",
            Long.toString(openingId), "stockingEventHistoryId", Long.toString(eventId)));
    StdsHistoryDao.EventRow compare = comp == null ? null : dao.event(openingId, comp).orElse(null);
    boolean noCompareRec = compare == null;

    StdsHistory314Detail.Unit baseUnit = baseSu == null ? null : unit(openingId, eventId, baseSu, true);
    StdsHistory314Detail.Unit compareUnit = null;
    if (comp != null && compSu != null) {
      compareUnit = unit(openingId, comp, compSu, !noCompareRec);
    }
    return new StdsHistory314Detail(suIds, event(base), compare == null ? null : event(compare), baseUnit,
        compareUnit);
  }

  /**
   * {@code validate_set_base_su} / {@code validate_set_comp_su}: the SU when the event archived it
   * for the opening, else the event's MIN SU (NULL when it archived none, or the SU is NULL and
   * nothing matches).
   */
  private Long validateSetSu(long openingId, long eventId, Long ssuId) {
    if (ssuId != null && dao.suInEvent(openingId, eventId, ssuId)) return ssuId;
    return dao.minSu(openingId, List.of(eventId));
  }

  /** One detail object: exactly one row, else empty (legacy WHEN OTHERS); layers when allowed. */
  private StdsHistory314Detail.Unit unit(long openingId, long eventId, long ssuId, boolean withLayers) {
    List<StdsHistoryDao.DetailRow> rows = dao.details(openingId, eventId, ssuId);
    if (rows.size() != 1) return null;
    StdsHistoryDao.DetailRow d = rows.get(0);
    String singleLayerInd = "";
    List<StdsHistory314Detail.Layer> layers = List.of();
    if (withLayers) {
      Map<Long, List<StdsHistoryDao.SpeciesRow>> species = dao.species(d.eventId(), d.ssuId());
      // StandardsUnitBean.setLayer: one slot per code (I, 1..4), last one wins; the indicator
      // follows the last layer set. The struct carried at most five layers.
      Map<String, StdsHistory314Detail.Layer> byCode = new LinkedHashMap<>();
      List<StdsHistoryDao.LayerRow> rows5 = dao.layers(d.eventId(), d.ssuId());
      for (StdsHistoryDao.LayerRow l : rows5.subList(0, Math.min(MAX_LAYERS, rows5.size()))) {
        String code = l.code();
        if (!List.of("I", "1", "2", "3", "4").contains(code)) continue;
        byCode.put(code, layer(l, species.getOrDefault(l.layerId(), List.of())));
        singleLayerInd = "I".equals(code) ? "Y" : "N";
      }
      layers = new ArrayList<>(byCode.values());
    }
    return new StdsHistory314Detail.Unit(Long.toString(d.eventId()), Long.toString(d.ssuId()),
        nz(d.standardsUnitId()), text(d.standardsRegimeId()), num(d.netArea()), num(d.maxSoilDist()),
        nz(d.varianceInd()), num(d.regenDelay()), nz(d.regenObligationInd()), num(d.nrEarly()), num(d.nrLate()),
        num(d.fgEarly()), num(d.fgLate()), nz(d.rationale()), nz(d.regimeName()), nz(d.expiryDate()),
        nz(d.objective()), nz(d.geographic()), nz(d.bgcZoneCode()), nz(d.bgcSubzoneCode()), nz(d.bgcVariant()),
        nz(d.bgcPhase()), nz(d.becSiteSeries()), nz(d.becSiteType()), nz(d.becSeral()), singleLayerInd, layers);
  }

  private static StdsHistory314Detail.Layer layer(StdsHistoryDao.LayerRow l, List<StdsHistoryDao.SpeciesRow> sp) {
    return new StdsHistory314Detail.Layer(Long.toString(l.layerId()), nz(l.code()), num(l.targetStocking()),
        num(l.minHorizontal()), num(l.minPreferred()), num(l.minPostSpacing()), num(l.maxPostSpacing()),
        num(l.maxConifer()), num(l.relativeHeight()), nz(l.treeSizeUnitCode()), num(l.residualBasalArea()),
        num(l.minStockingStandard()),
        sp.stream().map(s -> new StdsHistory314Detail.Species(nz(s.code()), nz(s.description()), num(s.minHeight()),
            nz(s.preferredInd()))).toList());
  }

  private static StdsHistory314Detail.Event event(StdsHistoryDao.EventRow e) {
    return new StdsHistory314Detail.Event(Long.toString(e.id()), nz(e.actionCode()), text(e.amendmentNumber()),
        Long.toString(e.suCount()), num(e.totalNar()), nz(e.submittedBy()), text(e.esfSubmissionId()),
        nz(e.amendEventTimestamp()), nz(e.approvedBy()), nz(e.approveDate()), nz(e.actionDescription()));
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }

  private static String text(Long n) {
    return n == null ? "" : Long.toString(n);
  }

  /** A NUMBER as the legacy Java read it (getString / BigDecimal.toString): plain, "" for NULL. */
  static String num(BigDecimal n) {
    if (n == null) return "";
    if (n.signum() == 0) return "0";
    return n.stripTrailingZeros().toPlainString();
  }
}
