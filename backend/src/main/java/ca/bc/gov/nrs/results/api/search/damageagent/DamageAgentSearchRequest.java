package ca.bc.gov.nrs.results.api.search.damageagent;

/** RESULTS125 criteria (results125DamageAgentSrch.jsp); both optional. */
public record DamageAgentSearchRequest(String damageAgentCode, String description) {

  public DamageAgentSearchRequest {
    damageAgentCode = damageAgentCode == null ? "" : damageAgentCode;
    description = description == null ? "" : description;
  }
}
