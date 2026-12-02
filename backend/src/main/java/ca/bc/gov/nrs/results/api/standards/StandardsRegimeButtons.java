package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.security.ResultsRoles;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.util.Collection;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Legacy {@code biz/standards/StandardsButtonManager} (docs/legacy/screens.md "RESULTS205 Standards Proposal",
 * Buttons; business-rules-java.md standards state table): the approve / reject / pre-approve enablement, enforced
 * server-side. Pure; RESULTS505 (phase 10) can reuse {@link #enableSave()}.
 *
 * <p>{@code getIsAuthorized(action)} was the WebADE grant of {@code <screen>/<action>} for the screen the button
 * manager was initialised with ({@code getCurrentScreen()}); {@link Caller#canPerform} takes the full action name.
 * Role tests ({@code getIsSystemAdmin}, {@code getIsApproval}, {@code getIsPreview}) are on roles actually held, not
 * the ranking (ResultsUser set one flag per WebADE role).
 *
 * @param screen  the WebADE screen action, e.g. {@code RESULTS205STDSPROPOSALACTION}
 * @param caller  the user
 * @param regime  the regime as read
 */
public record StandardsRegimeButtons(String screen, Caller caller, Regime regime) {

  public static final String STATUS_DRAFT = "DFT";
  public static final String STATUS_SUBMITTED = "SUB";
  public static final String STATUS_APPROVED = "APP";

  /**
   * The user as the button manager saw them.
   *
   * @param user       org unit, org level and client
   * @param roles      canonical RESULTS roles held
   * @param canPerform WebADE {@code canPerformAction} for a full action name
   */
  public record Caller(UserContext user, Collection<String> roles, Predicate<String> canPerform) {

    public Caller {
      roles = Set.copyOf(roles);
    }

    boolean systemAdmin() {
      return roles.contains(ResultsRoles.SYSTEM_ADMIN);
    }

    boolean approval() {
      return roles.contains(ResultsRoles.APPROVAL);
    }

    boolean preview() {
      return roles.contains(ResultsRoles.PREVIEW);
    }

    boolean declaration() {
      return roles.contains(ResultsRoles.DECLARATION);
    }

    boolean update() {
      return roles.contains(ResultsRoles.UPDATE);
    }

    /** Legacy {@code getName().startsWith("IDIR")} (the user id carries the domain prefix). */
    boolean idir() {
      return user.userId() != null && user.userId().toUpperCase(java.util.Locale.ROOT).startsWith("IDIR");
    }

    /** Legacy {@code getName().startsWith("BCEID")}. */
    boolean bceid() {
      return user.userId() != null && user.userId().toUpperCase(java.util.Locale.ROOT).startsWith("BCEID");
    }
  }

  /**
   * The regime facts the button manager read.
   *
   * @param standardsRegimeId null for a new (unsaved) regime ("Empty bean?")
   * @param statusCode        STANDARDS_REGIME_STATUS_CODE
   * @param fspLinked         FSP id list not blank
   * @param orgUnitNos        regime org units
   * @param clientNumbers     regime clients
   * @param ripId             existing pre-approval id, "" when none
   */
  public record Regime(Long standardsRegimeId, String statusCode, boolean fspLinked, Collection<Long> orgUnitNos,
      Collection<String> clientNumbers, String ripId) {

    public Regime {
      statusCode = statusCode == null ? "" : statusCode;
      orgUnitNos = Set.copyOf(orgUnitNos);
      clientNumbers = Set.copyOf(clientNumbers);
      ripId = ripId == null ? "" : ripId;
    }

    public static Regime of(StandardsRegimeView v) {
      return of(v.header(), v.orgUnits(), v.clients());
    }

    public static Regime of(StandardsRegimeView.Header h, Collection<StandardsRegimeView.OrgUnit> orgUnits,
        Collection<StandardsRegimeView.Client> clients) {
      return new Regime(h.standardsRegimeId(), h.standardsRegimeStatusCode(), !h.fspIdList().isEmpty(),
          orgUnits.stream().map(StandardsRegimeView.OrgUnit::orgUnitNo).toList(),
          clients.stream().map(StandardsRegimeView.Client::clientNumber).toList(), h.ripId());
    }
  }

  private boolean authorized(String button) {
    return caller.canPerform().test(screen + "/" + button);
  }

  /** {@code matchesOrgUnit}: the user's org unit is one of the regime's. */
  public boolean matchesOrgUnit() {
    Long own = caller.user().orgUnitNo();
    return own != null && regime.orgUnitNos().contains(own);
  }

  /** {@code matchesClient}: the user's client is one of the regime's. */
  public boolean matchesClient() {
    String own = caller.user().clientNumber();
    return !own.isEmpty() && regime.clientNumbers().contains(own);
  }

  /**
   * {@code getEnableSave}: Save grant, then BCTS timber-sale org level T (PTWeb 43461), sysadmin, not FSP-linked,
   * new regime, or org unit / client match.
   */
  public boolean enableSave() {
    if (!authorized("Save")) return false;
    if ("T".equalsIgnoreCase(caller.user().orgLevel())) return true;
    if (caller.systemAdmin()) return true;
    if (regime.fspLinked()) return false;
    if (regime.standardsRegimeId() == null) return true;
    return matchesOrgUnit() || matchesClient();
  }

  /**
   * {@code get205SaveEnabled}: status APP or SUB, and sysadmin, or approval / preview with an org unit or client
   * match. Does not check FSP (legacy discrepancy noted in screens.md; kept).
   */
  public boolean save205Enabled() {
    String s = regime.statusCode();
    if (!STATUS_APPROVED.equals(s) && !STATUS_SUBMITTED.equals(s)) return false;
    if (caller.systemAdmin()) return true;
    boolean match = matchesOrgUnit() || matchesClient();
    return (caller.approval() || caller.preview()) && match;
  }

  /**
   * The role / district / status part of {@code getApproveEnabled} without the button grant: status SUB, and
   * sysadmin, or approval with {@code getEnableSave}. Used by the inbox approval as well.
   */
  public boolean approveAllowed() {
    if (!STATUS_SUBMITTED.equals(regime.statusCode())) return false;
    if (caller.systemAdmin()) return true;
    return caller.approval() && enableSave();
  }

  /** {@code getApproveEnabled}: the Approve grant and {@link #approveAllowed()}. */
  public boolean approveEnabled() {
    return authorized("Approve") && approveAllowed();
  }

  /**
   * {@code getRejectEnabled}: the Not Approve grant, status SUB, and sysadmin, or approval / preview with
   * {@code get205SaveEnabled}.
   */
  public boolean rejectEnabled() {
    return authorized("Not Approve") && rejectAllowed();
  }

  /** The role / district / status part of {@link #rejectEnabled()}, without the button grant. */
  public boolean rejectAllowed() {
    if (!STATUS_SUBMITTED.equals(regime.statusCode())) return false;
    if (caller.systemAdmin()) return true;
    return (caller.approval() || caller.preview()) && save205Enabled();
  }

  /**
   * {@code getIsPreviewVisible}: not approve-enabled, preview role, no pre-approval yet, and
   * {@code get205SaveEnabled}. The legacy page also needed the Pre-Approve grant to submit (WebADE checked the
   * button action), so it is required here too.
   */
  public boolean previewVisible() {
    return !approveEnabled() && caller.preview() && regime.ripId().isBlank() && save205Enabled()
        && authorized("Pre-Approve");
  }

  /** {@code getIsApproveVisible}: Approve shows (maybe disabled) whenever Pre-Approve does not. */
  public boolean approveVisible() {
    return approveEnabled() || !previewVisible();
  }

  // ── RESULTS505 (phase 10; StandardsButtonManager, business-rules-java.md 4.5) ──────────────────

  /** {@code getEnableSaveNonFsp}: {@link #enableSave()} without the timber-sale and FSP clauses. */
  public boolean enableSaveNonFsp() {
    if (!authorized("Save")) return false;
    if (caller.systemAdmin()) return true;
    if (regime.standardsRegimeId() == null) return true;
    return matchesOrgUnit() || matchesClient();
  }

  /** {@code getEnableDelete}: the Delete grant, {@code getEnableSave}, status DFT. */
  public boolean enableDelete() {
    return authorized("Delete") && enableSave() && STATUS_DRAFT.equalsIgnoreCase(regime.statusCode());
  }

  /**
   * {@code getEnableSubmit}: the Submit grant, status DFT, {@code getEnableSaveNonFsp}, and a layer record (legacy:
   * the selected tab's layer id).
   */
  public boolean enableSubmit(boolean layerPresent) {
    return authorized("Submit") && STATUS_DRAFT.equalsIgnoreCase(regime.statusCode()) && enableSaveNonFsp()
        && layerPresent;
  }

  /** {@code getEnableCopy}: the Copy grant and a layer record; not for a non-sysadmin on an FSP-linked regime. */
  public boolean enableCopy(boolean layerPresent) {
    if (!caller.systemAdmin() && regime.fspLinked()) return false;
    return authorized("Copy") && layerPresent;
  }

  /** {@code getEnableLayerSpecies}: {@code getEnableSave} and a layer record. */
  public boolean enableLayerSpecies(boolean layerPresent) {
    return enableSave() && layerPresent;
  }

  /** {@code getEnableDeleteLayer}: the Delete Layer grant, {@code getEnableSave}, and a layer record. */
  public boolean enableDeleteLayer(boolean layerPresent) {
    return authorized("Delete Layer") && enableSave() && layerPresent;
  }

  /** {@code getEnableClient}: the Select Client grant, sysadmin only, and {@code getEnableSave}. */
  public boolean enableClient() {
    return authorized("Select Client") && caller.systemAdmin() && enableSave();
  }

  /**
   * {@code getCopyLayerEnabled}: a layer selected, any of its nine values present, and {@code getEnableSave}.
   */
  public boolean copyLayerEnabled(String layerSelected, boolean anyLayerValue) {
    if (layerSelected == null || layerSelected.isBlank()) return false;
    return anyLayerValue && enableSave();
  }

  /**
   * {@code getSelectionEnabled} (org unit {@code < > << >>}): a TSO user with the Save grant; else sysadmin, a BCeID
   * user or a user with a client get {@code getEnableSave}; IDIR users without a client never.
   */
  public boolean selectionEnabled() {
    if (authorized("Save") && "T".equalsIgnoreCase(caller.user().orgLevel())) return true;
    if (caller.systemAdmin() || caller.bceid() || caller.user().hasClient()) return enableSave();
    return false;
  }

  /** {@code getEditEnabled} (RESULTS205 Edit): sysadmin only. */
  public boolean editEnabled() {
    return caller.systemAdmin();
  }

  /**
   * {@code get205CopyEnabled}: sysadmin; an IDIR user with approval, declaration or update; a BCeID user with
   * declaration or update.
   */
  public boolean copy205Enabled() {
    if (caller.systemAdmin()) return true;
    if (caller.idir() && (caller.approval() || caller.declaration() || caller.update())) return true;
    return caller.bceid() && (caller.declaration() || caller.update());
  }

  /** {@code hasApproveAuthority} (Ministry Default Standard select): approval or sysadmin. */
  public boolean defaultIndEditable() {
    return caller.approval() || caller.systemAdmin();
  }
}
