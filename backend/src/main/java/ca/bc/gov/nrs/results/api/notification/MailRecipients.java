package ca.bc.gov.nrs.results.api.notification;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Org unit inbox addresses ({@code RESULTS_DISTRICT_PROFILE.INBOX_NOTIFIER_EMAIL_ADDRESS}, maintained on
 * RESULTS515 District Options), as legacy {@code EmailNotification} found them through
 * {@code OracleDistrictOptionsManager.queryDistrictOptions} → {@code RESULTS_DISTRICT_OPTIONS.GET}
 * (docs/legacy/plsql-catalog.md "RESULTS_DISTRICT_OPTIONS.GET"), and the batch's region address
 * ({@code RESULTS_601_BATCH_SCRIPT.GET_REGION_EMAIL}).
 */
@Component
public class MailRecipients {

  /** {@code sendEmailToHQ}: hard-coded HFPSP - Silviculture Practices Section. */
  public static final long HQ_ORG_UNIT_NO = 1617L;
  /** {@code sendEmailToFPR}: hard-coded HFP - Forest Practices Branch. */
  public static final long FPR_ORG_UNIT_NO = 1610L;

  private final NamedParameterJdbcTemplate jdbc;

  public MailRecipients(NamedParameterJdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * The inbox of an org unit: GET step 1 (ORG_UNIT, unexpired) for {@code "<code> - <name>"}, step 2
   * (RESULTS_DISTRICT_PROFILE) for the address. A district without a profile row has no address; an
   * unknown or expired org unit has neither (legacy then said "The district null - null ...", here
   * {@code " - "}).
   */
  public MailRecipient orgUnitInbox(Long orgUnitNo) {
    if (orgUnitNo == null) return new MailRecipient("", " - ");
    List<Map<String, Object>> rows = jdbc.queryForList(
        "SELECT ou.org_unit_code, ou.org_unit_name,"
            + " (SELECT rdp.inbox_notifier_email_address FROM the.results_district_profile rdp"
            + "   WHERE rdp.org_unit_no = ou.org_unit_no) AS inbox_email"
            + " FROM the.org_unit ou WHERE ou.org_unit_no = :no AND ou.expiry_date > SYSDATE",
        new MapSqlParameterSource("no", orgUnitNo));
    if (rows.isEmpty()) return new MailRecipient("", " - ");
    Map<String, Object> r = rows.get(0);
    return new MailRecipient((String) r.get("INBOX_EMAIL"),
        nz(r.get("ORG_UNIT_CODE")) + " - " + nz(r.get("ORG_UNIT_NAME")));
  }

  /** The district inbox of an org unit ({@code sendEmailToDistrict(orgUnitNo)}). */
  public MailRecipient district(Long orgUnitNo) {
    return orgUnitInbox(orgUnitNo);
  }

  /** {@code sendEmailToHQ}: org unit 1617. */
  public MailRecipient hq() {
    return orgUnitInbox(HQ_ORG_UNIT_NO);
  }

  /** {@code sendEmailToFPR}: org unit 1610. */
  public MailRecipient fpr() {
    return orgUnitInbox(FPR_ORG_UNIT_NO);
  }

  /**
   * {@code GET_REGION_EMAIL(p_org_unit_no)} (batch CC): the inbox address of the org unit's
   * {@code ROLLUP_REGION_NO}; "" when none.
   */
  public String regionEmail(Long orgUnitNo) {
    if (orgUnitNo == null) return "";
    List<String> v = jdbc.queryForList(
        "SELECT rdp.inbox_notifier_email_address FROM the.org_unit org1, the.results_district_profile rdp"
            + " WHERE org1.org_unit_no = :no AND rdp.org_unit_no = org1.rollup_region_no",
        new MapSqlParameterSource("no", orgUnitNo), String.class);
    return v.isEmpty() || v.get(0) == null ? "" : v.get(0).trim();
  }

  private static String nz(Object o) {
    return o == null ? "" : o.toString();
  }
}
