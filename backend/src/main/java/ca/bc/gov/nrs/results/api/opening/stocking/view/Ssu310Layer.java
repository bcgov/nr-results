package ca.bc.gov.nrs.results.api.opening.stocking.view;

/**
 * One row of the RESULTS310 layer grid ({@code RESULTS_310_SUB_LAYER.get_layers}, nr-mof-db
 * {@code PACKAGE_BODIES/V9.00801__RESULTS_310_SUB_LAYER.sql}). Texts as legacy showed them
 * ({@code ""} for NULL).
 *
 * @param layer                   {@code code || ' - ' || STOCKING_LAYER_CODE.description}; the screen
 *                                blanks the cell when it is "I - Inventory Layer"
 * @param preferredSpecies        up to 11 {@code CODE/minheight} entries by species order
 *                                ({@link Ssu310Formats#speciesList})
 * @param acceptableSpecies       same for the acceptable species
 * @param targetStocking          Well Spaced Trees Target
 * @param minStockingStandard     Well Spaced Trees Min
 * @param minPrefStockingStandard Well Spaced Trees Min Pref
 * @param minHorizontalDistance   Well Spaced Trees Min Hz(m)
 * @param residualBasalArea       Basal Area
 * @param minPostSpacing          Post Spacing Density Min
 * @param maxPostSpacing          Post Spacing Density Max
 * @param maxConifer              Max Conif (st/ha)
 * @param htToComp                {@code hght_relative_to_comp || tree_size_unit_code}
 */
public record Ssu310Layer(
    String layer,
    String preferredSpecies,
    String acceptableSpecies,
    String targetStocking,
    String minStockingStandard,
    String minPrefStockingStandard,
    String minHorizontalDistance,
    String residualBasalArea,
    String minPostSpacing,
    String maxPostSpacing,
    String maxConifer,
    String htToComp) {}
