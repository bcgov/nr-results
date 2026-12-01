package ca.bc.gov.nrs.results.api.xml.standards;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The standards area's private per-opening state ({@code XmlOpeningWork#attachment}): what legacy kept in
 * {@code RESULTS_ACCUMU_STANDARDS_TEMP}, {@code RESULTS_ACCUMU_STOCK_LAYER}, {@code RESULTS_ACCUMU_STOCK_LYR_SPP},
 * {@code RESULTS_ACCUMU_MILESTONE_TEMP} and the SU rows of {@code RESULTS_XML_GEOMETRY_TEMP}
 * (docs/legacy/esf-submissions.md §6). Rows are kept in insertion order: the legacy cursors without ORDER BY
 * returned them that way.
 */
final class XmlStandardsState {

  /** A {@code RESULTS_ACCUMU_STANDARDS_TEMP} row (§6 ACCUMULATE_STANDARDS column table). */
  record SuRow(long ssuId, Long regimeId, long openingId, long ecologyId, BigDecimal netArea, String bgcZone,
      String bgcSubzone, String bgcVariant, String bgcPhase, String becSiteSeries, String becSiteType,
      String becSeral, BigDecimal maxSoil, String standardsUnitId, Integer regenDelay, String regenObligationInd,
      Integer earlyOffset, Integer lateOffset, String rationale, long revisionCount, long ecoRevisionCount,
      String spatialPresentInd, String captureMethodCode, String dataSourceCode, LocalDate observationDate,
      String dataQualityComment, XmlGeometryValue geometry) {

    boolean spatial() {
      return "Y".equals(spatialPresentInd);
    }

    /** True when every BEC piece is NULL ({@code COALESCE(...) IS NULL}). */
    boolean noBec() {
      return bgcZone == null && bgcSubzone == null && bgcVariant == null && bgcPhase == null && becSiteSeries == null
          && becSiteType == null && becSeral == null;
    }
  }

  /** A {@code RESULTS_ACCUMU_STOCK_LAYER} row. */
  record LayerRow(long openingId, String standardsUnitId, String stockingLayerCode, long stockingLayerId,
      long ssuId, BigDecimal targetStocking, BigDecimal residualBasalArea, BigDecimal minHorizontalDistance,
      BigDecimal minPrefStockingStandard, BigDecimal minPostSpacing, BigDecimal minStockingStandard,
      BigDecimal maxPostSpacing, BigDecimal maxConifer, BigDecimal hghtRelativeToComp, String treeSizeUnitCode,
      long revisionCount) {

    /** The ten data columns in STOCKING_LAYER order. */
    List<Object> values() {
      List<Object> l = new ArrayList<>();
      l.add(targetStocking);
      l.add(residualBasalArea);
      l.add(minHorizontalDistance);
      l.add(minPrefStockingStandard);
      l.add(minPostSpacing);
      l.add(minStockingStandard);
      l.add(maxPostSpacing);
      l.add(maxConifer);
      l.add(hghtRelativeToComp);
      l.add(treeSizeUnitCode);
      return l;
    }
  }

  /** A {@code RESULTS_ACCUMU_STOCK_LYR_SPP} row. */
  record SppRow(long openingId, String standardsUnitId, String stockingLayerCode, String speciesCode,
      long stockingLayerId, long ssuId, String preferredInd, BigDecimal minHeight, long revisionCount) {}

  /** A {@code RESULTS_ACCUMU_MILESTONE_TEMP} row (PROD columns, §6 ACCUMULATE_MILESTONE). */
  record MilestoneRow(String standardsUnitId, String milestoneType, long openingId, LocalDate declaredDate,
      String commentText, String extentFeasibleDeclaredInd, long submissionId, String submittedBy) {}

  final List<SuRow> sus = new ArrayList<>();
  final List<LayerRow> layers = new ArrayList<>();
  final List<SppRow> species = new ArrayList<>();
  final List<MilestoneRow> milestones = new ArrayList<>();

  /** The temp SU of this SSU id, or null. */
  SuRow su(long ssuId) {
    for (SuRow s : sus) {
      if (s.ssuId() == ssuId) return s;
    }
    return null;
  }

  /** The temp SUs of the opening ({@code WHERE opening_id = :id}). */
  List<SuRow> sus(Long openingId) {
    return sus.stream().filter(s -> openingId != null && s.openingId() == openingId).toList();
  }

  /** {@code results_accumu_stock_layer WHERE opening_id AND stocking_standard_unit_id} (insertion order). */
  List<LayerRow> layers(Long openingId, long ssuId) {
    return layers.stream()
        .filter(l -> openingId != null && l.openingId() == openingId && l.ssuId() == ssuId).toList();
  }

  /** {@code results_accumu_stock_layer WHERE stocking_standard_unit_id} (no opening filter). */
  List<LayerRow> layersOfSu(long ssuId) {
    return layers.stream().filter(l -> l.ssuId() == ssuId).toList();
  }

  /** {@code results_accumu_stock_lyr_spp WHERE stocking_layer_id AND preferred_ind} (insertion order). */
  List<SppRow> species(long layerId, String preferredInd) {
    return species.stream()
        .filter(s -> s.stockingLayerId() == layerId && Objects.equals(s.preferredInd(), preferredInd)).toList();
  }

  /** {@code results_accumu_stock_lyr_spp WHERE opening_id AND stocking_standard_unit_id AND stocking_layer_id}. */
  List<SppRow> species(long openingId, long ssuId, long layerId) {
    return species.stream().filter(s -> s.openingId() == openingId && s.ssuId() == ssuId
        && s.stockingLayerId() == layerId).toList();
  }
}
