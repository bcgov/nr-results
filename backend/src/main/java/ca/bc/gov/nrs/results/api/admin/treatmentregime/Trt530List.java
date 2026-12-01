package ca.bc.gov.nrs.results.api.admin.treatmentregime;

import java.util.List;

/**
 * RESULTS530 list for one org unit.
 *
 * @param orgUnitNo   the org unit searched
 * @param regimes     the regimes, ORDER BY treatment_regime_name (legacy)
 * @param canMaintain {@code getIsMinistryUser() && getUserPermission()} for this org unit; the UI enables Save,
 *                    Update and Delete with it plus the button's WebADE action (and the screen's own rules)
 */
public record Trt530List(Long orgUnitNo, List<Trt530Regime> regimes, boolean canMaintain) {}
