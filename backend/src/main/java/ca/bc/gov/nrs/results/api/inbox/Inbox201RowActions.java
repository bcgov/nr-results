package ca.bc.gov.nrs.results.api.inbox;

/**
 * Per-row RESULTS201 buttons as {@code results201InboxSrch.jsp} rendered them with
 * {@code Results201FieldManager} (visible) and {@code Results201ButtonManager} / the WebADE checks (enabled).
 * See {@link Inbox201ButtonRules}. A button is shown when visible and clickable when also enabled.
 */
public record Inbox201RowActions(
    boolean submitVisible,
    boolean submitEnabled,
    boolean acceptVisible,
    boolean acceptEnabled,
    boolean approveVisible,
    boolean approveEnabled,
    boolean preApproveVisible,
    boolean preApproveEnabled,
    boolean notApproveVisible,
    boolean notApproveEnabled,
    boolean deleteVisible,
    boolean deleteEnabled,
    boolean approveCheckboxVisible,
    boolean approveCheckboxEnabled,
    boolean detailsEnabled,
    boolean historyEnabled) {}
