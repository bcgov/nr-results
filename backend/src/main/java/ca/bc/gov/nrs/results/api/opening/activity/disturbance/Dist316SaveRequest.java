package ca.bc.gov.nrs.results.api.opening.activity.disturbance;

import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;

/**
 * RESULTS316 Save: the editable fields as typed (legacy {@code dataBean} copied into {@code saveBean}). The fields
 * the screen does not show (base, technique, results indicator) are taken from the stored row on the server, as
 * the legacy session form kept them from the GET.
 *
 * @param keyCheck                tombstone key-changed payload
 * @param revisionCount           the ATU revision as loaded (null when adding)
 * @param openingRevisionCount    the opening revision as loaded ({@code UPDATE_AUDIT_INFO} lock)
 * @param disturbanceCompletedInd {@code Y} when the checkbox is checked, else {@code N} (form reset)
 */
public record Dist316SaveRequest(
    TombstoneKeyCheck keyCheck,
    Long revisionCount,
    Long openingRevisionCount,
    String activityLicenseeId,
    String silvSystemCode,
    String silvSystemVariantCode,
    String silvCutPhaseCode,
    String disturbanceStartDate,
    String atuCompletionDate,
    String treatmentAmount,
    String drForestFileId,
    String drCuttingPermitId,
    String drCutBlockId,
    String disturbanceCode,
    String disturbanceCompletedInd) {}
