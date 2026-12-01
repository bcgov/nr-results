package ca.bc.gov.nrs.results.api.inbox;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The assembled RESULTS_201_INBOX_SRCH.GET query. */
class Inbox201DaoTest {

  static Inbox201Dao.Criteria criteria(String type, String role, String client, String licence, Long opening,
      boolean pre, String sort) {
    return new Inbox201Dao.Criteria(type, role, 1817L, opening, null, null, null, null, null, null, null, client,
        null, licence, null, null, null, null, null, null, pre, sort);
  }

  @Test
  void ministryWithoutTenureOrClientGetsNoTenureQueryAndStandards() {
    String sql = Inbox201Dao.sql(criteria("M", "RESULTS_APPROVAL", null, null, null, false, "T"));
    assertThat(sql).contains("cboa.forest_file_id IS NULL AND cboa.cutting_permit_id IS NULL");
    assertThat(sql).contains("'Standards' inbox_type").contains("<> 'APP'");
    assertThat(sql).contains("'Relief' inbox_type");
    assertThat(sql).endsWith(Inbox201Dao.ORDER_TYPE);
    assertThat(sql).doesNotContain("open_viewable_category");
  }

  @Test
  void licenseeNeverSeesNoTenureOpeningsAndOnlyDraftStandards() {
    String sql = Inbox201Dao.sql(criteria("L", "RESULTS_UPDATE", "00001", null, null, false, "S"));
    assertThat(sql).doesNotContain("cboa.forest_file_id IS NULL");
    assertThat(sql).contains(Inbox201Dao.STANDARDS_LICENSEE);
    assertThat(sql).endsWith(Inbox201Dao.ORDER_SUBMIT);
  }

  @Test
  void openingCriteriaDropTheStandardsUnion() {
    String sql = Inbox201Dao.sql(criteria("M", "RESULTS_APPROVAL", null, null, 42L, false, "T"));
    assertThat(sql).doesNotContain("'Standards' inbox_type");
  }

  @Test
  void viewRolesSeeDraftStandardsOnlyAndUnknownRolesNone() {
    assertThat(Inbox201Dao.standardsQuery(criteria("M", "RESULTS_VIEW_ONLY", null, null, null, false, "T")))
        .contains("= 'DFT')");
    assertThat(Inbox201Dao.standardsQuery(criteria("M", null, null, null, null, false, "T"))).isNull();
  }

  @Test
  void preApprovedAndLicenceFilters() {
    String sql = Inbox201Dao.sql(criteria("M", "RESULTS_APPROVAL", null, "A1", null, true, "T"));
    assertThat(sql).contains(Inbox201Dao.PREAPPROVED).contains(Inbox201Dao.LICENCE);
    // a licence criterion drops q4 and the standards union
    assertThat(sql).doesNotContain("cboa.forest_file_id IS NULL").doesNotContain("'Standards' inbox_type");
    assertThat(Inbox201Dao.params(criteria("M", "x", null, null, null, true, "T")).getValue("preapproved"))
        .isEqualTo("Y");
  }

  @Test
  void textColumnsConvertToLongs() {
    assertThat(Inbox201Dao.toLong(" 12 ")).isEqualTo(12L);
    assertThat(Inbox201Dao.toLong("")).isNull();
  }
}
