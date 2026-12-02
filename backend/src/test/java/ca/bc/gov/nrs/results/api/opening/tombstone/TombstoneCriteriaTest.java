package ca.bc.gov.nrs.results.api.opening.tombstone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneCriteria.Resolved;
import org.junit.jupiter.api.Test;

/** RESULTS_TOMBSTONE.GET criteria logic (V9.00897__RESULTS_TOMBSTONE.sql lines 477-744). */
class TombstoneCriteriaTest {

  /** Keys: org, client, locn, on1..on4, openingId, licensee, licence, cp, timberMark, block. */
  private static TombstoneKeys k(String org, String client, String locn, String on1, String on2, String on3,
      String on4, String openingId, String licensee, String licence, String cp, String tm, String block) {
    return new TombstoneKeys(org, client, locn, on1, on2, on3, on4, openingId, licensee, licence, cp, tm, block);
  }

  private static final TombstoneKeys LOADED =
      k("1817", "00012345", "00", " 82A", "007", "1.2", "  12", "42", "LIC-1", "A12345", "1", "TM1", "B1");

  @Test
  void openingIdOverridesEveryOtherCriterionAndTheClientSearch() {
    Resolved r = TombstoneCriteria.resolve(
        k("", "00012345", "00", "", "", "", "", "42", "LIC-1", "A12345", "", "", "B1"), TombstoneKeys.EMPTY);
    assertThat(r.openingId()).isEqualTo(42L);
    assertThat(r.clientSearch()).isFalse();
    String sql = TombstoneDao.build(r).sql();
    assertThat(sql).contains("o.opening_id = :openingId AND cboa.opening_prime_licence_ind = 'Y'")
        .doesNotContain(":cutBlockId").doesNotContain(":forestFileId").doesNotContain("ffc.");
  }

  @Test
  void allFourOpeningPartsAreLpadded() {
    Resolved r = TombstoneCriteria.resolve(k("", "", "", "82A", "7", "1.2", "12", "", "", "", "", "", ""),
        TombstoneKeys.EMPTY);
    assertThat(r.openingId()).isNull();
    assertThat(r.openingNumber1()).isEqualTo(" 82A");
    assertThat(r.openingNumber2()).isEqualTo("007");
    assertThat(r.openingNumber3()).isEqualTo("1.2");
    assertThat(r.openingNumber4()).isEqualTo("  12");
    var q = TombstoneDao.build(r);
    assertThat(q.params().getValue("grid")).isEqualTo(" 82");
    assertThat(q.params().getValue("letter")).isEqualTo("A");
    assertThat(q.params().getValue("quad")).isEqualTo("1");
    assertThat(q.params().getValue("subQuad")).isEqualTo("2");
    assertThat(q.params().getValue("openingNumber")).isEqualTo("12");
    assertThat(q.sql()).contains("cboa.opening_prime_licence_ind = 'Y'");
  }

  @Test
  void licenseeOpeningIdWithClientAndLocationIsTheClientSearch() {
    Resolved r = TombstoneCriteria.resolve(k("", "00012345", "00", "", "", "", "", "", "LIC-1", "", "", "", ""),
        TombstoneKeys.EMPTY);
    assertThat(r.clientSearch()).isTrue();
    String sql = TombstoneDao.build(r).sql();
    assertThat(sql).contains("ffc.client_number = :clientNumber").contains("ffc.client_locn_code = :clientLocnCode")
        .contains("the.v_client_public vcp").contains("ffc.forest_file_client_type_code = 'A'")
        .contains("c.forest_file_id(+) = ffc.forest_file_id");
  }

  @Test
  void clientWithoutLicenseeOpeningIdIsNotAClientFilter() {
    // Client + location alone: not a criterion group, and the client columns are only filtered on a client search.
    Resolved r = TombstoneCriteria.resolve(k("", "00012345", "00", "", "", "", "", "", "", "", "", "TM1", "B1"),
        TombstoneKeys.EMPTY);
    assertThat(r.clientSearch()).isFalse();
    assertThat(r.clientNumber()).isEqualTo("00012345");
    assertThat(TombstoneDao.build(r).sql()).doesNotContain("ffc.");
  }

  @Test
  void timberMarkAndBlockSearchDropsThePrimeLicenceFilter() {
    Resolved r = TombstoneCriteria.resolve(k("", "", "", "", "", "", "", "", "", "", "", "TM1", "B1"),
        TombstoneKeys.EMPTY);
    assertThat(r.timberMark()).isEqualTo("TM1");
    assertThat(r.cutBlockId()).isEqualTo("B1");
    String sql = TombstoneDao.build(r).sql();
    assertThat(sql).contains("cboa.timber_mark = :timberMark").contains("cboa.cut_block_id = :cutBlockId")
        .doesNotContain("opening_prime_licence_ind");
  }

  @Test
  void licenceAndBlockIsEnteredButNotAChangedGroupSoNewValuesAreUsedAsTyped() {
    Resolved r = TombstoneCriteria.resolve(k("", "", "", "", "", "", "", "", "", "A12345", "", "", "B1"),
        TombstoneKeys.EMPTY);
    assertThat(r.forestFileId()).isEqualTo("A12345");
    assertThat(r.cutBlockId()).isEqualTo("B1");
    assertThat(r.cuttingPermitId()).isNull();
  }

  @Test
  void licenceCpAndBlockIsTheFifthGroup() {
    Resolved r = TombstoneCriteria.resolve(k("", "", "", "", "", "", "", "", "", "A12345", "1", "", "B1"),
        TombstoneKeys.EMPTY);
    assertThat(r.forestFileId()).isEqualTo("A12345");
    assertThat(r.cuttingPermitId()).isEqualTo("1");
    assertThat(r.cutBlockId()).isEqualTo("B1");
  }

  @Test
  void licenceAndCpAloneMeetThePlsqlMinimum() {
    Resolved r = TombstoneCriteria.resolve(k("", "", "", "", "", "", "", "", "", "A12345", "1", "", ""),
        TombstoneKeys.EMPTY);
    assertThat(r.forestFileId()).isEqualTo("A12345");
    assertThat(TombstoneDao.build(r).sql()).contains("cboa.opening_prime_licence_ind = 'Y'");
  }

  @Test
  void nothingEnteredRaisesMinimumCriteria() {
    assertThatThrownBy(() -> TombstoneCriteria.resolve(
        k("1817", "", "", "82A", "", "", "", "", "", "A12345", "", "", ""), TombstoneKeys.EMPTY))
        .isInstanceOf(BusinessRuleException.class)
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations().get(0).key())
            .isEqualTo("results.web.tombstone.minimum.criteria"));
  }

  @Test
  void goAgainWithNothingChangedReusesEveryNewValue() {
    Resolved r = TombstoneCriteria.resolve(LOADED, LOADED);
    assertThat(r.openingId()).isEqualTo(42L);
    assertThat(r.forestFileId()).isEqualTo("A12345");
    assertThat(r.licenseeOpeningId()).isEqualTo("LIC-1");
    // Org unit unchanged: not a filter (and the opening id overrides anyway).
    assertThat(r.adminDistrictNo()).isNull();
    assertThat(r.clientSearch()).isFalse();
  }

  @Test
  void changingOnlyTheBlockSearchesByTheChangedGroupsNotTheLoadedOpeningId() {
    TombstoneKeys typed =
        k("1817", "00012345", "00", " 82A", "007", "1.2", "  12", "42", "LIC-1", "A12345", "1", "TM1", "B2");
    Resolved r = TombstoneCriteria.resolve(typed, LOADED);
    assertThat(r.openingId()).isNull();
    assertThat(r.openingNumber1()).isNull();
    assertThat(r.licenseeOpeningId()).isNull();
    assertThat(r.timberMark()).isEqualTo("TM1");
    assertThat(r.forestFileId()).isEqualTo("A12345");
    assertThat(r.cuttingPermitId()).isEqualTo("1");
    assertThat(r.cutBlockId()).isEqualTo("B2");
    assertThat(r.adminDistrictNo()).isNull();
  }

  @Test
  void unchangedTimberMarkGroupClearsTheBlockButTheLicenceGroupRestoresIt() {
    TombstoneKeys typed =
        k("1817", "00012345", "00", " 82A", "007", "1.2", "  12", "42", "LIC-1", "B99999", "1", "TM1", "B1");
    Resolved r = TombstoneCriteria.resolve(typed, LOADED);
    assertThat(r.timberMark()).isNull();
    assertThat(r.forestFileId()).isEqualTo("B99999");
    assertThat(r.cutBlockId()).isEqualTo("B1");
  }

  @Test
  void aValueOfXEqualsAnEmptyOneAsLegacyNvlDid() {
    // Licensee id 'X' vs '' compares equal, so the group is "unchanged".
    Resolved r = TombstoneCriteria.resolve(k("", "", "", "", "", "", "", "7", "X", "", "", "", ""),
        k("", "", "", "", "", "", "", "6", "", "", "", "", ""));
    assertThat(r.licenseeOpeningId()).isNull();
    assertThat(r.openingId()).isEqualTo(7L);
  }

  @Test
  void orgUnitFiltersOnlyWhenItDiffers() {
    TombstoneKeys typed = k("1817", "", "", "", "", "", "", "", "", "", "", "TM1", "B1");
    assertThat(TombstoneCriteria.resolve(typed, TombstoneKeys.EMPTY).adminDistrictNo()).isEqualTo(1817L);
    TombstoneKeys old = k("1817", "", "", "", "", "", "", "", "", "", "", "", "");
    assertThat(TombstoneCriteria.resolve(typed, old).adminDistrictNo()).isNull();
    TombstoneKeys other = k("1818", "", "", "", "", "", "", "", "", "", "", "", "");
    var r = TombstoneCriteria.resolve(typed, other);
    assertThat(r.adminDistrictNo()).isEqualTo(1817L);
    assertThat(TombstoneDao.build(r).sql()).contains("o.admin_district_no = :adminDistrictNo");
  }

  @Test
  void partialOpeningNumberIsKeptBesideAnotherCriterion() {
    Resolved r = TombstoneCriteria.resolve(k("", "", "", "82A", "", "", "", "", "", "", "", "TM1", "B1"),
        TombstoneKeys.EMPTY);
    assertThat(r.openingNumber1()).isEqualTo(" 82A");
    var q = TombstoneDao.build(r);
    assertThat(q.sql()).contains("LPAD(o.mapsheet_grid, 3) = :grid").doesNotContain(":square");
  }

  @Test
  void lpadTruncatesLikePlsql() {
    assertThat(TombstoneCriteria.lpad("12345", 4, ' ')).isEqualTo("1234");
    assertThat(TombstoneCriteria.lpad("7", 3, '0')).isEqualTo("007");
  }

  @Test
  void nrfReasonListsMissingCriteriaInLegacyOrder() {
    Resolved r = new Resolved(42L, null, null, null, null, "LIC-1", "00012345", null, "TM1", "B1", "A12345", null,
        null, false);
    TombstoneCriteria.NrfChecks none = new AllMissing();
    assertThat(TombstoneCriteria.nrfReason(r, none))
        .isEqualTo("Opening ID, Licensee Opening ID, Client Number, Timber Mark, Cut Block ID, Licence Number");
  }

  @Test
  void nrfReasonIsNullWhenEachCriterionExistsOnItsOwn() {
    Resolved r = new Resolved(null, null, null, null, null, null, null, null, "TM1", "B1", null, null, null, false);
    TombstoneCriteria.NrfChecks all = new AllMissing() {
      @Override
      public boolean timberMarkExists(String v) {
        return true;
      }

      @Override
      public boolean cutBlockIdExists(String v) {
        return true;
      }
    };
    assertThat(TombstoneCriteria.nrfReason(r, all)).isNull();
  }

  @Test
  void nrfReasonOpeningNumberNeedsAllFourParts() {
    Resolved partial = new Resolved(null, " 82A", "007", null, null, null, null, null, null, null, null, null, null,
        false);
    assertThat(TombstoneCriteria.nrfReason(partial, new AllMissing())).isNull();
    Resolved full = new Resolved(null, " 82A", "007", "1.2", "  12", null, null, "00", null, null, null, "9", null,
        false);
    assertThat(TombstoneCriteria.nrfReason(full, new AllMissing()))
        .isEqualTo("Opening Number, Client Location Code, Cutting Permit ID");
  }

  private static class AllMissing implements TombstoneCriteria.NrfChecks {
    @Override
    public boolean openingIdExists(long openingId) {
      return false;
    }

    @Override
    public boolean openingNumberExists(Resolved r) {
      return false;
    }

    @Override
    public boolean licenseeOpeningIdExists(String v) {
      return false;
    }

    @Override
    public boolean clientNumberExists(String v) {
      return false;
    }

    @Override
    public boolean clientLocnCodeExists(String v) {
      return false;
    }

    @Override
    public boolean timberMarkExists(String v) {
      return false;
    }

    @Override
    public boolean cutBlockIdExists(String v) {
      return false;
    }

    @Override
    public boolean forestFileIdExists(String v) {
      return false;
    }

    @Override
    public boolean cuttingPermitIdExists(String v) {
      return false;
    }
  }
}
