package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import java.util.List;

/**
 * RESULTS531 header and activity grid ({@code RESULTS_531_TRMT_REG_ACT.get}, V9.00840 body 31-112).
 *
 * @param openingId                 copy mode: the opening the regime will be copied to; null in maintenance mode
 * @param disturbanceStartDate      copy mode, {@code YYYY-MM-DD} or ""
 * @param disturbanceCompletionDate copy mode, {@code YYYY-MM-DD} or ""
 * @param overrideActivationDate    the Over-ride Activation Date these planned dates were calculated with (legacy
 *                                  {@code originalOverrideActivationDate}); "" when none
 * @param canMaintain               {@code getIsMinistryUser() && getUserPermission()} for the regime's org unit
 */
public record Trt531Details(
    long treatmentRegimeId,
    String treatmentRegimeName,
    Long orgUnitNo,
    String orgUnitDesc,
    String bgcZoneCode,
    String bgcSubzoneCode,
    String bgcVariant,
    String bgcPhase,
    String becSiteSeriesCd,
    String becSiteSeriesPhaseCd,
    String becSeral,
    long revisionCount,
    Long openingId,
    String disturbanceStartDate,
    String disturbanceCompletionDate,
    String overrideActivationDate,
    List<Trt531Activity> activities,
    boolean canMaintain) {}
