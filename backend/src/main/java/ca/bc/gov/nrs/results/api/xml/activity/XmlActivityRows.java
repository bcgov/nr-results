package ca.bc.gov.nrs.results.api.xml.activity;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * The rows legacy staged in the {@code RESULTS_ACCUMU_*_TEMP} tables for this area (docs/legacy/esf-submissions.md §6),
 * held in memory for one opening.
 */
public final class XmlActivityRows {

  private XmlActivityRows() {}

  /** {@code mof:spatialMetaData}: the temp tables' capture method / data source / observation date / comment. */
  public record SpatialMeta(String captureMethodCode, String dataSourceCode, LocalDate observationDate,
      String dataQualityComment) {
    static final SpatialMeta NONE = new SpatialMeta(null, null, null, null);
  }

  /**
   * One {@code RESULTS_ACCUMU_SILVIC_TEMP} row: a disturbance ({@code silv_ind = 'N'}, base DN) from
   * {@code ACCUMULATE_DISTURBANCE} or a silviculture activity ({@code silv_ind = 'Y'}) from
   * {@code ACCUMULATE_SILVICULTURE}, with its {@code RESULTS_XML_GEOMETRY_TEMP} row.
   *
   * @param seq                     accumulate order (disturbances first, then activities)
   * @param activityTreatmentUnitId resolved / pre-generated id; NULL when an update was not found
   * @param revisionCount           of the matched ATU (1 for a new id), NULL when not resolved
   * @param geometry                the submitted geometry ({@code spatial_present_ind = 'Y'}), else null
   * @param geometryArea            {@code results_spatial_util.get_feature_area(geometry, 1)}, null without geometry
   */
  public record SilvicRow(
      int seq,
      boolean silviculture,
      String activityLicenseeId,
      Long activityTreatmentUnitId,
      long openingId,
      Long adminDistrictNo,
      String silvBaseCode,
      String silvTechniqueCode,
      String silvMethodCode,
      LocalDate atuStartDate,
      LocalDate atuCompletionDate,
      String silvObjectiveCode1,
      String silvObjectiveCode2,
      String silvObjectiveCode3,
      String silvFundSrceCode,
      String fiaProjectId,
      String resultsInd,
      BigDecimal treatmentAmount,
      BigDecimal plannedTreatmentCost,
      String actionCode,
      long resultsSubmissionId,
      String submittedBy,
      Long revisionCount,
      String forestFileId,
      String cuttingPermitId,
      String cutBlockId,
      String disturbanceCode,
      String silvSystemCode,
      String silvSystemVariantCode,
      String silvCutPhaseCode,
      String disturbanceCompletedInd,
      XmlGeometryValue geometry,
      BigDecimal geometryArea,
      SpatialMeta meta) {

    /** {@code silv_ind}. */
    public String silvInd() {
      return silviculture ? "Y" : "N";
    }

    /** {@code spatial_present_ind = 'Y'}. */
    public boolean spatialPresent() {
      return geometry != null;
    }

    /** {@code NVL(activity_licensee_id, TO_CHAR(activity_treatment_unit_id))}. */
    public String licenseeIdMsg() {
      if (activityLicenseeId != null) return activityLicenseeId;
      return activityTreatmentUnitId == null ? null : activityTreatmentUnitId.toString();
    }
  }

  /**
   * One {@code RESULTS_ACCUMU_PLANT_TEMP} row ({@code ACCUMULATE_PLANT}, PROD with the CBST indicator).
   *
   * @param activityTreatmentUnitId the activity's id; 0 when the update was not resolved (the agent's
   *                                {@code getLong} of a NULL OUT parameter)
   * @param seedlotNumber           {@code UPPER(LPAD(lot, 5, '0'))}
   */
  public record PlantRow(long activityTreatmentUnitId, String seedlotNumber, String silvTreeSpeciesCode,
      BigDecimal numberPlanted, BigDecimal plantedNoBeyondXferLimit, String climateBasedSeedXferInd,
      String submittedBy) {
  }

  /**
   * One {@code RESULTS_ACCUMU_TENURE_TEMP} row as {@code ACCUMULATE_TENURE} wrote it (normalised keys and the
   * looked-up timber mark), re-derived from the {@code OpeningDefinition} because the tenure rows belong to the
   * opening area (edit_disturbance reads them).
   */
  public record TenureRow(long openingId, String forestFileId, String cuttingPermitId, String cutBlockId,
      String timberMark) {
  }

  /** One {@code RESULTS_ACCUMU_MILESTONE_TEMP} row as VALIDATE_MILESTONE reads it (keys upper case). */
  public record MilestoneRow(String standardsUnitId, String silvMilestoneTypeCode, long openingId,
      LocalDate declaredDate) {
  }
}
