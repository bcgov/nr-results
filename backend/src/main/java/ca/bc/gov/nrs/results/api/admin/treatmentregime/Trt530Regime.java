package ca.bc.gov.nrs.results.api.admin.treatmentregime;

/**
 * One TREATMENT_REGIME row as {@code RESULTS_530_TREATMENT_REGIME.get} listed it (V9.00839 body 13-47). Texts are
 * {@code ""} for NULL (legacy bean setters). {@code becSiteSeriesCd} = BEC_SITE_SERIES,
 * {@code becSiteSeriesPhaseCd} = BEC_SITE_TYPE.
 *
 * @param hasActivityInd {@code DECODE(COUNT(tra.treatment_regime_id),0,'N','Y')}
 */
public record Trt530Regime(
    long treatmentRegimeId,
    String treatmentRegimeName,
    Long orgUnitNo,
    String bgcZoneCode,
    String bgcSubzoneCode,
    String bgcVariant,
    String bgcPhase,
    String becSiteSeriesCd,
    String becSiteSeriesPhaseCd,
    String becSeral,
    String hasActivityInd,
    long revisionCount) {}
