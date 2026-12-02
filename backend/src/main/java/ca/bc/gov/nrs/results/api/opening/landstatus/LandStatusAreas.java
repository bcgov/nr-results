package ca.bc.gov.nrs.results.api.opening.landstatus;

import java.math.BigDecimal;

/**
 * The eleven area columns of {@code OPENING_LAND_STATUS} (ha), as
 * {@code RESULTS_LAND_STATUS.CALCULATE_LAND_STATUS} returns them: never null,
 * rounded to the column's {@code NUMBER(7,1)} (the PL/SQL OUT variables were
 * {@code %TYPE} of the columns, so the values were rounded on assignment).
 */
public record LandStatusAreas(
    BigDecimal npUnnArea,
    BigDecimal npNatArea,
    BigDecimal npForArea,
    BigDecimal ncBrArea,
    BigDecimal nsrNplArea,
    BigDecimal nsrPlArea,
    BigDecimal nsrNatArea,
    BigDecimal srArtArea,
    BigDecimal srNatArea,
    BigDecimal matArea,
    BigDecimal fgNormArea) {}
