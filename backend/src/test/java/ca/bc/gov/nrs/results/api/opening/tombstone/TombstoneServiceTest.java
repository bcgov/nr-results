package ca.bc.gov.nrs.results.api.opening.tombstone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.dao.ClientDao;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.OpeningAccessRules;
import ca.bc.gov.nrs.results.api.security.ResultsAccessGuard;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** RESULTS_TOMBSTONE.GET outcomes and VIEW security, branch by branch. */
class TombstoneServiceTest {

  private final TombstoneDao dao = mock(TombstoneDao.class);
  private final ClientDao clients = mock(ClientDao.class);
  private final OpeningEditFactsDao editFacts = mock(OpeningEditFactsDao.class);
  private final ResultsAccessGuard guard = mock(ResultsAccessGuard.class);
  private final TombstoneService service =
      new TombstoneService(dao, clients, editFacts, guard, mock(NamedParameterJdbcTemplate.class));

  private static final UserContext MINISTRY = new UserContext("IDIR\\M", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  private static final UserContext LICENSEE =
      new UserContext("BCEID\\L", "RESULTS_UPDATE", false, null, "", "00012345", "00");
  /** BCTS logged in as a client: ministry with a client number. */
  private static final UserContext BCTS_CLIENT =
      new UserContext("IDIR\\B", "RESULTS_UPDATE", true, 1900L, "T", "00012345", "00");
  private static final UserContext SYS_ADMIN =
      new UserContext("IDIR\\A", "RESULTS_SYSTEM_ADMIN", true, 1817L, "D", "", "");

  private static TombstoneDao.Row row(String licence) {
    return new TombstoneDao.Row(1817L, "APP", "Approved", null, null, null, " 82A", "007", "1.2", "  12", 42L,
        "LIC-1", licence, "1", "TM1", "B1", new BigDecimal("12.5"), new BigDecimal("10.12345"),
        new BigDecimal("9.25"), new BigDecimal("0"));
  }

  private static TombstoneDao.Row clientSearchRow() {
    return new TombstoneDao.Row(1817L, "APP", "Approved", "00099999", "01", "OTHER CO", " 82A", "007", "1.2",
        "  12", 42L, "LIC-1", "A12345", "1", "TM1", "B1", null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
  }

  @BeforeEach
  void tenure() {
    when(dao.firstTenure(42L)).thenReturn(new TombstoneDao.Tenure("FTML", "B1", "1", "A12345"));
    when(dao.primeBlockClients(anyLong(), anyString())).thenReturn(List.of());
    when(dao.primeFileClientsA(anyLong())).thenReturn(List.of());
    when(dao.primeOpeningGrossArea(anyLong())).thenReturn(new BigDecimal[] {new BigDecimal("0.5")});
    when(dao.openingFacts(42L)).thenReturn(new TombstoneDao.OpeningFacts(3L, "FTML"));
  }

  private static List<String> keys(Throwable e) {
    return ((BusinessRuleException) e).getViolations().stream().map(RuleViolation::key).toList();
  }

  // ---- count outcomes ----

  @Test
  void moreThanOneRowIsTooMany() {
    when(dao.find(any())).thenReturn(List.of(row("A12345"), row("A12345")));
    assertThatThrownBy(() -> service.get(42L, MINISTRY))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.tombstone.toomany"));
  }

  @Test
  void noRowGivesNotFoundWithTheLegacyArgumentSplit() {
    when(dao.find(any())).thenReturn(List.of());
    // Opening 42 exists on its own, so GET_NRF_REASON names nothing.
    when(dao.openingIdExists(42L)).thenReturn(true);
    assertThatThrownBy(() -> service.get(42L, MINISTRY)).satisfies(e -> {
      RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
      assertThat(v.key()).isEqualTo("results.web.usr.database.no.records.found");
      assertThat(v.args()).isEmpty();
    });
  }

  @Test
  void notFoundReasonListIsSplitOnCommasSoOnlyTheFirstLabelIsShown() {
    assertThat(TombstoneService.packageArgs("Opening ID, Licence Number"))
        .containsExactly("Opening ID", " Licence Number");
    assertThat(TombstoneService.packageArgs(null)).isEmpty();
    when(dao.find(any())).thenReturn(List.of());
    assertThatThrownBy(() -> service.get(42L, MINISTRY))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).args())
            .containsExactly("Opening ID"));
  }

  // ---- display, areas, flags ----

  @Test
  void ministryUserSeesTheOpeningWithTheRoaDisplayClientAndLegacyAreaTexts() {
    when(dao.find(any())).thenReturn(List.of(row("A12345")));
    when(dao.displayClient(42L)).thenReturn(new TombstoneDao.DisplayClient("00012345", "00"));
    when(clients.clientName("00012345")).thenReturn("ACME FOREST");
    Tombstone t = service.get(42L, MINISTRY);
    assertThat(t.keys().openingId()).isEqualTo("42");
    assertThat(t.keys().orgUnitNo()).isEqualTo("1817");
    assertThat(t.keys().clientNumber()).isEqualTo("00012345");
    assertThat(t.clientName()).isEqualTo("ACME FOREST");
    assertThat(t.exhibitAArea()).isEqualTo("12.5");
    assertThat(t.disturbanceGrossArea()).isEqualTo("10.1235");
    assertThat(t.narArea()).isEqualTo("9.3");
    assertThat(t.forestCoverArea()).isEqualTo("0.0");
    assertThat(t.openingGrossArea()).isEqualTo(".5");
    assertThat(t.openingRevisionCount()).isEqualTo(3L);
    // the client rules never ran for a ministry user without a client
    verify(dao, never()).primeBlockClients(anyLong(), anyString());
  }

  @Test
  void noPrimeRowGivesGrossAreaZero() {
    when(dao.find(any())).thenReturn(List.of(row("A12345")));
    when(dao.primeOpeningGrossArea(42L)).thenReturn(new BigDecimal[0]);
    assertThat(service.get(42L, MINISTRY).openingGrossArea()).isEqualTo("0");
  }

  @Test
  void clientSearchShowsTheMatchedFileClientAndItsPublicName() {
    when(dao.find(any())).thenReturn(List.of(clientSearchRow()));
    // run() directly: search() would resolve the typed client against the database first.
    TombstoneKeys typed = new TombstoneKeys("", "00099999", "01", "", "", "", "", "", "LIC-1", "", "", "", "");
    Tombstone t = service.withFlags(service.run(typed, TombstoneKeys.EMPTY, MINISTRY), MINISTRY);
    assertThat(t.keys().clientNumber()).isEqualTo("00099999");
    assertThat(t.keys().clientLocnCode()).isEqualTo("01");
    assertThat(t.clientName()).isEqualTo("OTHER CO");
    assertThat(t.exhibitAArea()).isEmpty();
    verify(dao, never()).displayClient(anyLong());
  }

  @Test
  void systemAdminIsAlwaysEditEnabled() {
    when(dao.find(any())).thenReturn(List.of(row("A12345")));
    assertThat(service.get(42L, SYS_ADMIN).editEnabled()).isTrue();
    verify(editFacts, never()).facts(any(), any(), any(), any(), any());
  }

  @Test
  void editEnabledFollowsGetOpeningSecurityAndCanUpdateTheWriteFence() {
    when(dao.find(any())).thenReturn(List.of(row("A12345")));
    when(dao.displayClient(42L)).thenReturn(new TombstoneDao.DisplayClient("00012345", "00"));
    when(dao.primeFileClientsA(42L)).thenReturn(List.of("00012345"));
    when(editFacts.facts(eq(42L), eq("00012345"), eq(1817L), eq("A12345"), any())).thenReturn(
        new OpeningAccessRules.EditFacts("42", "00012345", 1817L, "A12345", null, null, "FTML"));
    when(guard.canUpdateOpening(42L, LICENSEE)).thenReturn(true);
    Tombstone t = service.get(42L, LICENSEE);
    assertThat(t.editEnabled()).isTrue();
    assertThat(t.canUpdate()).isTrue();
  }

  @Test
  void editEnabledFailsClosed() {
    when(editFacts.facts(any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("db"));
    assertThat(service.editEnabled(42L, "", 1817L, "", MINISTRY)).isFalse();
  }

  // ---- view security ----

  private boolean view(UserContext user, boolean clientSearch) {
    return service.viewAllowed(row("A12345"), clientSearch, user);
  }

  @Test
  void ministryWithoutClientMaySeeAnything() {
    assertThat(view(MINISTRY, false)).isTrue();
    assertThat(view(MINISTRY, true)).isTrue();
  }

  @Test
  void bctsAsClientInTheOpeningsBctsOrgMaySee() {
    when(dao.bctsOrgUnit("A12345")).thenReturn(1900L);
    assertThat(view(BCTS_CLIENT, false)).isTrue();
  }

  @Test
  void bctsAsClientWithANonBctsLicenceMaySeeBecauseNullIsNotDifferent() {
    when(dao.bctsOrgUnit("A12345")).thenReturn(null);
    assertThat(view(BCTS_CLIENT, false)).isTrue();
  }

  @Test
  void bctsAsClientInAnotherOrgNeedsTheDistrictTenureDefaultClientComparedAsANumber() {
    when(dao.bctsOrgUnit("A12345")).thenReturn(1800L);
    when(dao.distTenrClient(1800L)).thenReturn("12345");
    assertThat(view(BCTS_CLIENT, false)).isTrue();
  }

  @Test
  void bctsAsClientInAnotherOrgFallsThroughToTheClientRules() {
    when(dao.bctsOrgUnit("A12345")).thenReturn(1800L);
    when(dao.distTenrClient(1800L)).thenReturn("00077777");
    assertThat(view(BCTS_CLIENT, false)).isFalse();
    when(dao.primeFileClientsA(42L)).thenReturn(List.of("00012345"));
    assertThat(view(BCTS_CLIENT, false)).isTrue();
  }

  @Test
  void bctsAsClientWithoutLicenceOnTheRowUsesTheClientRules() {
    TombstoneDao.Row noLicence = row(null);
    assertThat(service.viewAllowed(noLicence, false, BCTS_CLIENT)).isFalse();
    verify(dao, never()).bctsOrgUnit(any());
  }

  @Test
  void viewableCategoryIsOpenToAllClients() {
    when(dao.viewableCount("FTML", 42L)).thenReturn(1);
    assertThat(view(LICENSEE, false)).isTrue();
  }

  @Test
  void categoryIsUpperCasedForTheViewableCheck() {
    when(dao.firstTenure(42L)).thenReturn(new TombstoneDao.Tenure("p87", "B1", "1", "A12345"));
    when(dao.viewableCount("P87", 42L)).thenReturn(1);
    assertThat(view(LICENSEE, false)).isTrue();
  }

  @Test
  void anOpeningWithoutTenureIsOpenToAllClients() {
    when(dao.firstTenure(42L)).thenReturn(new TombstoneDao.Tenure("FTML", null, null, null));
    assertThat(view(LICENSEE, false)).isTrue();
  }

  @Test
  void aSpaceCuttingPermitIsStillTenure() {
    when(dao.firstTenure(42L)).thenReturn(new TombstoneDao.Tenure("FTML", null, " ", null));
    assertThat(view(LICENSEE, false)).isFalse();
  }

  @Test
  void licenseeSeesOpeningsWhereTheyAreTheRHolder() {
    when(dao.primeBlockClients(42L, "R")).thenReturn(List.of("00099999", "00012345"));
    assertThat(view(LICENSEE, false)).isTrue();
  }

  @Test
  void anRHolderHidesTheOpeningFromTheOAndALicensees() {
    when(dao.primeBlockClients(42L, "R")).thenReturn(List.of("00099999"));
    when(dao.primeBlockClients(42L, "O")).thenReturn(List.of("00012345"));
    when(dao.primeFileClientsA(42L)).thenReturn(List.of("00012345"));
    assertThat(view(LICENSEE, false)).isFalse();
  }

  @Test
  void withoutRTheOHolderDecides() {
    when(dao.primeBlockClients(42L, "O")).thenReturn(List.of("00012345"));
    assertThat(view(LICENSEE, false)).isTrue();
    when(dao.primeBlockClients(42L, "O")).thenReturn(List.of("00099999"));
    when(dao.primeFileClientsA(42L)).thenReturn(List.of("00012345"));
    assertThat(view(LICENSEE, false)).isFalse();
  }

  @Test
  void withoutRorOTheALicenseeDecides() {
    when(dao.primeFileClientsA(42L)).thenReturn(List.of("00012345"));
    assertThat(view(LICENSEE, false)).isTrue();
    when(dao.primeFileClientsA(42L)).thenReturn(List.of("00099999"));
    assertThat(view(LICENSEE, false)).isFalse();
  }

  @Test
  void anotherLicenseesOpeningRaisesTheLegacyError() {
    when(dao.find(any())).thenReturn(List.of(row("A12345")));
    when(dao.primeFileClientsA(42L)).thenReturn(List.of("00099999"));
    assertThatThrownBy(() -> service.get(42L, LICENSEE))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.error.opening.licensee"));
  }

  @Test
  void nonMinistryUserWithoutClientIsRefusedOnAClientSearchOnly() {
    UserContext noClient = new UserContext("BCEID\\N", "RESULTS_VIEW_ONLY", false, null, "", "", "");
    assertThat(view(noClient, false)).isTrue();
    assertThat(view(noClient, true)).isFalse();
  }

  // ---- Go validators ----

  private static TombstoneSearchRequest go(String openingId, String licence, String cp, String block, String org) {
    return new TombstoneSearchRequest(
        new TombstoneKeys(org, "", "", "", "", "", "", openingId, "", licence, cp, "", block), null);
  }

  @Test
  void licenceAndCpAloneAreRefusedByTheJavaMinimumCriteria() {
    assertThatThrownBy(() -> service.search(go("", "A12345", "1", "", ""), MINISTRY))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.tombstone.minimum.criteria"));
  }

  @Test
  void openingIdMustBeAnInteger() {
    assertThatThrownBy(() -> service.search(go("4x", "", "", "", ""), MINISTRY))
        .satisfies(e -> assertThat(keys(e)).containsExactly("sil.error.usr.numeric.int.type"));
  }

  @Test
  void openingIdAloneIsEnoughOnGo() {
    when(dao.find(any())).thenReturn(List.of(row("A12345")));
    assertThat(service.search(go("42", "", "", "", ""), MINISTRY).keys().openingId()).isEqualTo("42");
  }

  @Test
  void goUpperCasesLicenceCpAndBlock() {
    when(dao.find(any())).thenReturn(List.of(row("A12345")));
    service.search(go("", "a12345", "", "b1", ""), MINISTRY);
    verify(dao).find(org.mockito.ArgumentMatchers.argThat(r -> "A12345".equals(r.forestFileId())
        && "B1".equals(r.cutBlockId())));
  }

  @Test
  void nonNumericOrgUnitIsInvalid() {
    assertThatThrownBy(() -> service.search(go("42", "", "", "", "DCK"), MINISTRY))
        .satisfies(e -> assertThat(keys(e)).containsExactly("sil.error.usr.invalid.value"));
  }

  @Test
  void numericEqualsComparesAsOracleNumbers() {
    assertThat(TombstoneService.numericEquals("12345", "00012345")).isTrue();
    assertThat(TombstoneService.numericEquals("12345", "00012346")).isFalse();
    assertThat(TombstoneService.numericEquals(null, "1")).isFalse();
  }
}
