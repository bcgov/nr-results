package ca.bc.gov.nrs.results.api.security;

/**
 * The caller as legacy RESULTS saw them ({@code ResultsUser} / {@code SilUser}):
 * the values the procs received with every opening read/write (the
 * "tombstone" parameters).
 *
 * @param userId          audit user id ({@code IDIR\JSMITH} / {@code BCEID\x}), legacy {@code P_USERID}
 * @param effectiveRole   highest main role (legacy {@code usersRoleName} / {@code P_USER_ROLE}), may be null
 * @param ministry        legacy {@code isMinistryUser} / {@code P_USER_IS_MINISTRY_IND}
 * @param orgUnitNo       {@code ORG_UNIT.ORG_UNIT_NO} of the user's org unit, legacy {@code P_USER_ORG_UNIT_NO}; null if none
 * @param orgLevel        {@code ORG_UNIT.ORG_LEVEL_CODE}: D district, R region, H HQ, T BCTS TSO; "" if none
 * @param clientNumber    active forest client, legacy {@code user_client} / {@code P_USER_CLIENT_NUMBER}; "" if none
 * @param clientLocnCode  client location, legacy {@code P_USER_CLIENT_LOCN_CODE}; "" if none
 */
public record UserContext(
    String userId,
    String effectiveRole,
    boolean ministry,
    Long orgUnitNo,
    String orgLevel,
    String clientNumber,
    String clientLocnCode) {

  public UserContext {
    orgLevel = orgLevel == null ? "" : orgLevel;
    clientNumber = clientNumber == null ? "" : clientNumber;
    clientLocnCode = clientLocnCode == null ? "" : clientLocnCode;
  }

  public boolean hasClient() {
    return !clientNumber.isBlank();
  }

  /** Legacy {@code asBctsClientUser}: a ministry user acting for a client; treated as a licensee. */
  public boolean bctsAsClient() {
    return ministry && hasClient();
  }

  /** Legacy {@code asBctsTSOUser}: ministry user whose org level is T (BCTS Timber Sales Office). */
  public boolean bctsTso() {
    return ministry && "T".equalsIgnoreCase(orgLevel);
  }

  /** {@code P_USER_IS_MINISTRY_IND}. */
  public String ministryInd() {
    return ministry ? "Y" : "N";
  }
}
