package ca.bc.gov.nrs.results.api.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.security.OpeningAccessDao;
import ca.bc.gov.nrs.results.api.security.OpeningAccessRules;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** ResultsSecurityManager port: pre-parse, client resolution (S1) and the per-opening matrix (§12.3-§12.5). */
class XmlSecurityTest {

  static final String SUBMITTER = "RESULTS_SYSTEM_ADMIN,RESULTS_APPROVAL,RESULTS_PREVIEW,RESULTS_DECLARATION,RESULTS_UPDATE";
  static final String DECLARER = "RESULTS_SYSTEM_ADMIN,RESULTS_APPROVAL,RESULTS_PREVIEW,RESULTS_DECLARATION";

  XmlSecurityDao dao;
  OpeningAccessDao access;
  XmlSecurity security;

  @BeforeEach
  void setUp() {
    dao = mock(XmlSecurityDao.class);
    access = mock(OpeningAccessDao.class);
    security = new XmlSecurity(dao, access, SUBMITTER, DECLARER, "RESULTS_SYSTEM_ADMIN");
    when(dao.regionCode("DCK")).thenReturn("RCO");
    when(access.updateFacts(anyLong(), any()))
        .thenReturn(new OpeningAccessRules.UpdateFacts(5L, false, false, null, false));
  }

  static XmlGrant g(String token) {
    return XmlGrant.of(token);
  }

  static XmlSubmissionRecord rec(boolean idir, String clientCode, String client, XmlGrant... grants) {
    return new XmlSubmissionRecord(10, XmlSubmissionStatus.PRO, false, "BCEID\\X", "X", "x@x", null, idir,
        List.of(grants), "RESULTS_UPDATE", client == null, client == null ? 5L : null, "D", client,
        client == null ? null : "00", "DCK", clientCode, "f.xml", 1, 1, Instant.EPOCH, null, null, 1, null, null);
  }

  XmlMessage check(XmlSubmissionRecord r, Long opening, boolean milestone, String category, String action) {
    return security.checkOpening(new XmlSecurity.OpeningCheck(r, opening, milestone, category, action));
  }

  @Test
  void preParseNeedsASubmitterRoleAnywhere() {
    assertThat(security.preParse(List.of(g("RESULTS_UPDATE_FOREST_CLIENT-00012345")))).isTrue();
    assertThat(security.preParse(List.of(g("RESULTS_VIEW_ONLY")))).isFalse();
    assertThat(security.preParse(List.of())).isFalse();
  }

  @Test
  void clientResolutionRejectsAClientTheUserDoesNotHold() {
    List<XmlGrant> grants = List.of(g("RESULTS_UPDATE_FOREST_CLIENT-00012345"),
        g("RESULTS_UPDATE_FOREST_CLIENT-00099999"));
    XmlSecurity.Client c = security.resolveClient(grants, "00099999", "02");
    assertThat(c.clientNumber()).isEqualTo("00099999");
    assertThat(c.locnCode()).isEqualTo("02");
    assertThat(c.rejected()).isFalse();
    // S1: legacy silently took the first client with location 00.
    XmlSecurity.Client bad = security.resolveClient(grants, "00011111", "00");
    assertThat(bad.rejected()).isTrue();
    assertThat(bad.userClients()).containsExactly("00012345", "00099999");
    // No client at all: a ministry user, no client.
    XmlSecurity.Client none = security.resolveClient(List.of(g("RESULTS_UPDATE_DISTRICT-DCK")), "00011111", "00");
    assertThat(none.rejected()).isFalse();
    assertThat(none.clientNumber()).isNull();
  }

  @Test
  void noOpeningIdCannotBeChecked() {
    assertThat(check(rec(true, "x", null, g("RESULTS_SYSTEM_ADMIN")), 0L, false, null, "U").literal())
        .isEqualTo("Cannot process security without an Opening Id");
  }

  @Test
  void adminAndHqAreAllowedWithoutTheWriteFence() {
    assertThat(check(rec(true, "x", null, g("RESULTS_SYSTEM_ADMIN")), 42L, false, null, "U")).isNull();
    assertThat(check(rec(true, "x", null, g("RESULTS_UPDATE_DISTRICT-HIS")), 42L, false, null, "U")).isNull();
    verify(access, never()).updateFacts(anyLong(), any());
  }

  @Test
  void aDistrictRoleStillNeedsUserCanUpdateOpening() {
    XmlSubmissionRecord r = rec(true, "x", null, g("RESULTS_UPDATE_DISTRICT-DCK"));
    // Fence: ministry user (but ministryInd only for steps 5/6), district 5 = user org 5.
    when(access.updateFacts(eq(42L), any())).thenReturn(new OpeningAccessRules.UpdateFacts(7L, false, false, null, false));
    assertThat(check(r, 42L, false, null, "U").literal()).isEqualTo("error-security-milestones");
    when(access.updateFacts(eq(42L), any())).thenReturn(new OpeningAccessRules.UpdateFacts(7L, true, false, null, false));
    assertThat(check(r, 42L, false, null, "U")).isNull();
    // An insert does not need the fence.
    assertThat(check(r, 42L, false, null, "I")).isNull();
  }

  @Test
  void theRegionOfTheSubmittedDistrictCounts() {
    when(access.updateFacts(eq(42L), any())).thenReturn(new OpeningAccessRules.UpdateFacts(5L, true, false, null, false));
    assertThat(check(rec(true, "x", null, g("RESULTS_UPDATE_REGION-RCO")), 42L, false, null, "U")).isNull();
    assertThat(check(rec(true, "x", null, g("RESULTS_UPDATE_REGION-RNI")), 42L, false, null, "U").literal())
        .isEqualTo("error-security-roles");
  }

  @Test
  void theBctsTsoGrantsUpdate() {
    when(dao.tsoCode(42L)).thenReturn("TCC");
    assertThat(check(rec(true, "x", null, g("RESULTS_UPDATE_DISTRICT-TCC")), 42L, false, null, "U")).isNull();
    verify(access, never()).updateFacts(anyLong(), any());
  }

  @Test
  void aLicenseeUsesTheirClientAndTheFenceWithMinistryIndOnlyForIdir() {
    XmlSubmissionRecord r = rec(false, "00012345", "00012345", g("RESULTS_UPDATE_FOREST_CLIENT-00012345"));
    when(access.updateFacts(eq(42L), any())).thenReturn(new OpeningAccessRules.UpdateFacts(5L, false, true, null, false));
    assertThat(check(r, 42L, false, null, "U")).isNull();
    ArgumentCaptor<UserContext> u = ArgumentCaptor.forClass(UserContext.class);
    verify(access).updateFacts(eq(42L), u.capture());
    assertThat(u.getValue().ministry()).isFalse();
    assertThat(u.getValue().clientNumber()).isEqualTo("00012345");
    // Another licensee's opening.
    when(access.updateFacts(eq(43L), any())).thenReturn(new OpeningAccessRules.UpdateFacts(5L, false, false, null, false));
    assertThat(check(r, 43L, false, null, "U").literal()).isEqualTo("error-security-milestones");
  }

  @Test
  void anIdirUserMatchedThroughTheClientIsMinistryForTheFence() {
    XmlSubmissionRecord r = rec(true, "00012345", "00012345", g("RESULTS_UPDATE_FOREST_CLIENT-00012345"));
    check(r, 42L, false, null, "U");
    ArgumentCaptor<UserContext> u = ArgumentCaptor.forClass(UserContext.class);
    verify(access).updateFacts(eq(42L), u.capture());
    assertThat(u.getValue().ministry()).isTrue();
  }

  @Test
  void milestoneDeclarationsNeedTheDeclarerRole() {
    XmlSubmissionRecord upd = rec(true, "x", null, g("RESULTS_UPDATE_DISTRICT-DCK"));
    when(access.updateFacts(eq(42L), any())).thenReturn(new OpeningAccessRules.UpdateFacts(5L, true, false, null, false));
    assertThat(check(upd, 42L, true, null, "U").literal()).isEqualTo("error-security-roles");
    XmlSubmissionRecord dec = rec(true, "x", null, g("RESULTS_DECLARATION_DISTRICT-DCK"));
    assertThat(check(dec, 42L, true, null, "U")).isNull();
  }

  @Test
  void p87OpeningsAreOpenToAnyDistrictUser() {
    XmlSubmissionRecord r = rec(true, "x", null, g("RESULTS_UPDATE_DISTRICT-DPG"));
    assertThat(check(r, 42L, false, "p87", "U")).isNull();
    when(dao.isP87(43L)).thenReturn(true);
    assertThat(check(r, 43L, false, null, "U")).isNull();
    // A client-scoped user is not an OrgUnit user.
    XmlSubmissionRecord lic = rec(false, "00012345", "00012345", g("RESULTS_UPDATE_FOREST_CLIENT-00099999"));
    assertThat(check(lic, 43L, false, null, "U").literal()).isEqualTo("error-security-roles");
  }

  @Test
  void anUnscopedGrantDoesNotMatchASpecificOrganisation() {
    XmlSubmissionRecord r = rec(true, "x", null, g("RESULTS_UPDATE"));
    assertThat(check(r, 42L, false, null, "U").literal()).isEqualTo("error-security-roles");
    assertThat(security.isAdmin(List.of(g("RESULTS_SYSTEM_ADMIN")))).isTrue();
    assertThat(security.isAdmin(List.of(g("RESULTS_SYSTEM_ADMIN_FOREST_CLIENT-00012345")))).isFalse();
  }
}
