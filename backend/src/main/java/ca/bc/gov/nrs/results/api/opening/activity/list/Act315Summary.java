package ca.bc.gov.nrs.results.api.opening.activity.list;

/**
 * What the frontend resolver of {@code /openings/:id/activities/:atuId} needs to pick the screen, as legacy 315
 * Details did ({@code Results315ActivitiesAction} "Details"): base {@code DN} goes to RESULTS316, any other base to
 * RESULTS317 ({@code results_ind = 'Y'} as COMPLETE, else PLANNED).
 */
public record Act315Summary(long activityTreatmentUnitId, long openingId, String silvBaseCode, String resultsInd) {}
