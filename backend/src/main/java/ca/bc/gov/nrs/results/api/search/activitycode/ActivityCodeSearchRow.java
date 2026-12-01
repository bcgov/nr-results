package ca.bc.gov.nrs.results.api.search.activitycode;

/**
 * One SIL67 row (Sil67ActivityCodeSearchBean): a SILV_ACTIVITY_XREF
 * combination. Callers take base, technique and method on Select (blank when
 * absent, e.g. RESULTS105 processMethodSearchResults).
 *
 * @param description "base desc/technique desc/method desc", omitting missing parts
 */
public record ActivityCodeSearchRow(
    String silvBaseCode,
    String silvTechniqueCode,
    String silvMethodCode,
    String silvActivityMeasurementCode,
    String description) {}
