package ca.bc.gov.nrs.results.api.opening.stocking.edit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Results311FieldManager / StockingStandardsAmndFieldManager field locks, StockingStandardButtonManager button
 * rules, and the audit mode (getPageTitle, the MIN to SPA upgrade).
 */
class Su311LocksTest {

  private static final Su311Locks.Declared NONE = new Su311Locks.Declared("", "", "");
  private static final Su311Locks.Declared RG = new Su311Locks.Declared("2010-01-01", "", "");
  private static final Su311Locks.Declared FG = new Su311Locks.Declared("", "2020-01-01", "");
  private static final Su311Locks.Declared NR = new Su311Locks.Declared("", "", "2015-01-01");

  @Test
  void minorAmendmentLocksTheChildPanels() {
    assertThat(Su311Locks.childPanels(Su311Mode.MIN)).isFalse();
    assertThat(Su311Locks.offsetRadios(Su311Mode.MIN, NONE)).isFalse();
    assertThat(Su311Locks.regenOffset(Su311Mode.MIN, NONE)).isFalse();
    assertThat(Su311Locks.regenEarlyLate(Su311Mode.MIN, NONE)).isFalse();
    assertThat(Su311Locks.noRegenEarlyLate(Su311Mode.MIN, NONE)).isFalse();
    for (Su311Mode m : new Su311Mode[] {Su311Mode.COR, Su311Mode.VAR, Su311Mode.SPA}) {
      assertThat(Su311Locks.childPanels(m)).isTrue();
    }
  }

  @Test
  void standardsIdOnlyInSpaAndMinAndNotOnceFgIsDeclared() {
    assertThat(Su311Locks.standardsRegimeId(Su311Mode.SPA, NONE)).isTrue();
    assertThat(Su311Locks.standardsRegimeId(Su311Mode.MIN, NONE)).isTrue();
    assertThat(Su311Locks.standardsRegimeId(Su311Mode.COR, NONE)).isFalse();
    assertThat(Su311Locks.standardsRegimeId(Su311Mode.VAR, NONE)).isFalse();
    assertThat(Su311Locks.standardsRegimeId(Su311Mode.SPA, FG)).isFalse();
    assertThat(Su311Locks.standardsRegimeId(Su311Mode.SPA, RG)).isTrue();
  }

  @Test
  void declaredMilestonesLockTheirOffsets() {
    Su311Mode m = Su311Mode.COR;
    assertThat(Su311Locks.offsetRadios(m, NONE)).isTrue();
    assertThat(Su311Locks.offsetRadios(m, RG)).isFalse();
    assertThat(Su311Locks.offsetRadios(m, FG)).isFalse();
    assertThat(Su311Locks.offsetRadios(m, NR)).isFalse();
    // Regen delay: RG or NR declared.
    assertThat(Su311Locks.regenOffset(m, RG)).isFalse();
    assertThat(Su311Locks.regenOffset(m, NR)).isFalse();
    assertThat(Su311Locks.regenOffset(m, FG)).isTrue();
    // FG early/late: NR or FG declared.
    assertThat(Su311Locks.regenEarlyLate(m, FG)).isFalse();
    assertThat(Su311Locks.regenEarlyLate(m, NR)).isFalse();
    assertThat(Su311Locks.regenEarlyLate(m, RG)).isTrue();
    // No regen early/late: any declared.
    assertThat(Su311Locks.noRegenEarlyLate(m, RG)).isFalse();
    assertThat(Su311Locks.noRegenEarlyLate(m, NONE)).isTrue();
  }

  @Test
  void addAndDeleteSuOnlyInCorAndSpaWithoutSpatialRequired() {
    assertThat(Su311Locks.addSu(Su311Mode.COR, false)).isTrue();
    assertThat(Su311Locks.addSu(Su311Mode.SPA, false)).isTrue();
    assertThat(Su311Locks.addSu(Su311Mode.VAR, false)).isFalse();
    assertThat(Su311Locks.addSu(Su311Mode.MIN, false)).isFalse();
    assertThat(Su311Locks.addSu(Su311Mode.COR, true)).isFalse();
    assertThat(Su311Locks.deleteSu(Su311Mode.SPA, true)).isFalse();
    assertThat(Su311Locks.deleteSu(Su311Mode.COR, false)).isTrue();
  }

  @Test
  void childEditsAreOffInMinorAmendment() {
    assertThat(Su311Locks.saveChild(Su311Mode.MIN)).isFalse();
    assertThat(Su311Locks.saveChild(Su311Mode.VAR)).isTrue();
  }

  @Test
  void modesBySlugOrCodeWithLegacyTitles() {
    assertThat(Su311Mode.of("correction")).isEqualTo(Su311Mode.COR);
    assertThat(Su311Mode.of("variation")).isEqualTo(Su311Mode.VAR);
    assertThat(Su311Mode.of("minor")).isEqualTo(Su311Mode.MIN);
    assertThat(Su311Mode.of("siteplan")).isEqualTo(Su311Mode.SPA);
    assertThat(Su311Mode.of("spa")).isEqualTo(Su311Mode.SPA);
    assertThat(Su311Mode.of("new")).isNull();
    assertThat(Su311Mode.VAR.title()).isEqualTo("Approved Variation");
    assertThat(Su311Mode.SPA.title()).isEqualTo("Site Plan Amendment");
  }

  @Test
  void aMinorAmendmentOfAnSuWithARegimeIsASitePlanAmendment() {
    assertThat(Su311Mode.MIN.upgradedFor("123")).isEqualTo(Su311Mode.SPA);
    assertThat(Su311Mode.MIN.upgradedFor("")).isEqualTo(Su311Mode.MIN);
    assertThat(Su311Mode.COR.upgradedFor("123")).isEqualTo(Su311Mode.COR);
  }
}
