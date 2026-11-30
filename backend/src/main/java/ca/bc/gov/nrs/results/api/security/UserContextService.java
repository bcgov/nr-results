package ca.bc.gov.nrs.results.api.security;

import ca.bc.gov.nrs.results.api.util.RequestUtil;
import java.util.List;
import java.util.Map;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Builds the legacy-equivalent {@link UserContext} for the current request.
 *
 * <p>The org unit comes from the FAM {@code _DISTRICT-<code>} scope and is
 * resolved to {@code ORG_UNIT_NO} and {@code ORG_LEVEL_CODE} (legacy
 * {@code SIL_GET_ORG_LEVEL}). Client location: legacy defaulted a client's
 * location from {@code ClientLocationManager}, falling back to {@code "00"}.
 */
@Service
public class UserContextService {

  /** Legacy fallback client location when the default can't be determined. */
  static final String DEFAULT_CLIENT_LOCN = "00";

  private final NamedParameterJdbcTemplate jdbc;

  public UserContextService(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public UserContext current() {
    OrgUnit org = orgUnit(RequestUtil.getCurrentDistrictCode());
    String client = RequestUtil.getCurrentClientNumber();
    return new UserContext(
        RequestUtil.getCurrentAuditUserId(),
        RequestUtil.getEffectiveRole(),
        RequestUtil.isMinistryUser(),
        org == null ? null : org.orgUnitNo(),
        org == null ? "" : org.orgLevel(),
        client,
        client.isEmpty() ? "" : DEFAULT_CLIENT_LOCN);
  }

  /** ORG_UNIT row for a district/org code, or null. */
  @Cacheable("orgUnitByCode")
  public OrgUnit orgUnit(String orgUnitCode) {
    if (orgUnitCode == null || orgUnitCode.isBlank()) return null;
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT org_unit_no, org_level_code FROM the.org_unit WHERE org_unit_code = :code",
        new MapSqlParameterSource("code", orgUnitCode.trim().toUpperCase()));
    if (rows.isEmpty()) return null;
    Map<String, Object> r = rows.get(0);
    return new OrgUnit(((Number) r.get("ORG_UNIT_NO")).longValue(), (String) r.get("ORG_LEVEL_CODE"));
  }

  public record OrgUnit(long orgUnitNo, String orgLevel) {}
}
