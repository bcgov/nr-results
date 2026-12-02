package ca.bc.gov.nrs.results.api.opening.milestone.screen;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.milestone.screen.Ms325Rules.Roles;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Results325ButtonManager / Results325MilestonesForm rules. */
class Ms325RulesTest {

  private static final Roles SA = new Roles(true, false, false);
  private static final Roles AP = new Roles(false, true, false);
  private static final Roles DE = new Roles(false, false, true);
  private static final Roles NONE = new Roles(false, false, false);
  private static final LocalDate TODAY = LocalDate.of(2026, 11, 30);

  private static List<RuleViolation> save(String date, Roles roles, String rowUser, List<String> comments) {
    try {
      Ms325Rules.validateSave(date, TODAY, roles, rowUser, "IDIR\\ME", "00012345", "00099999", comments)
          .throwIfAny();
      return List.of();
    } catch (BusinessRuleException e) {
      return e.getViolations();
    }
  }

  @Test
  void rolesAreExactLegacyFlags() {
    assertThat(Roles.of(Set.of("RESULTS_SYSTEM_ADMIN"))).isEqualTo(SA);
    assertThat(Roles.of(Set.of("RESULTS_PREVIEW", "RESULTS_UPDATE")).mayDeclare()).isFalse();
    assertThat(Roles.of(Set.of("RESULTS_DECLARATION")).mayDeclare()).isTrue();
    assertThat(Roles.of(null).mayDeclare()).isFalse();
  }

  @Test
  void declaredDateIsRequiredAndFormatted() {
    assertThat(save("", SA, "", List.of())).extracting(RuleViolation::key).containsExactly("sil.error.usr.required");
    assertThat(save("", SA, "", List.of()).get(0).args()).containsExactly("Declared Date ");
    assertThat(save("2026/01/01", SA, "", List.of())).extracting(RuleViolation::key)
        .containsExactly("sil.error.usr.date.format.general");
    assertThat(save("2026-02-30", SA, "", List.of())).extracting(RuleViolation::key)
        .containsExactly("sil.error.usr.date.invalid.day");
    assertThat(save("2026-11-30", SA, "", List.of())).isEmpty();
  }

  @Test
  void declaredDateNotAfterToday() {
    List<RuleViolation> v = save("2026-12-01", SA, "", List.of());
    assertThat(v).extracting(RuleViolation::key).containsExactly("sil.error.usr.field.lessthanequal");
    assertThat(v.get(0).args()).containsExactly("Declared Date", "Today's Date");
    assertThat(v.get(0).field()).isEqualTo("declaredDate");
  }

  @Test
  void yearRange() {
    List<RuleViolation> v = save("1899-12-31", SA, "", List.of());
    assertThat(v).extracting(RuleViolation::key).containsExactly("sil.error.usr.field.range");
    assertThat(v.get(0).args()).containsExactly("Declared Date Year", "1900", "2050");
    // A future year fails both the today check and the range, as legacy listed both.
    assertThat(save("2051-01-01", SA, "", List.of())).extracting(RuleViolation::key)
        .containsExactly("sil.error.usr.field.lessthanequal", "sil.error.usr.field.range");
  }

  @Test
  void ownershipRuleForDeclarationUsers() {
    // A Declaration user who did not declare it, with both clients set and different.
    assertThat(save("2026-01-01", DE, "IDIR\\OTHER", List.of())).extracting(RuleViolation::key)
        .containsExactly(Ms325Rules.OWNERSHIP);
    // The declared user (case-insensitive), or other roles, or an undeclared row pass.
    assertThat(save("2026-01-01", DE, "idir\\me", List.of())).isEmpty();
    assertThat(save("2026-01-01", AP, "IDIR\\OTHER", List.of())).isEmpty();
    assertThat(save("2026-01-01", DE, "", List.of())).isEmpty();
    // Either client blank or both equal: allowed.
    assertThat(Ms325Rules.notOwner(DE, "IDIR\\OTHER", "IDIR\\ME", "", "00099999")).isFalse();
    assertThat(Ms325Rules.notOwner(DE, "IDIR\\OTHER", "IDIR\\ME", "00012345", " ")).isFalse();
    assertThat(Ms325Rules.notOwner(DE, "IDIR\\OTHER", "IDIR\\ME", "00012345", "00012345")).isFalse();
    // A user holding Declaration among other roles is still a Declaration user.
    assertThat(Ms325Rules.notOwner(new Roles(true, false, true), "IDIR\\OTHER", "IDIR\\ME", "1", "2")).isTrue();
  }

  @Test
  void everyCommentIsAtMost2000Characters() {
    List<RuleViolation> v = save("2026-01-01", SA, "", List.of("ok", "x".repeat(2001)));
    assertThat(v).extracting(RuleViolation::key).containsExactly("sil.error.usr.field.char.length");
    assertThat(v.get(0).args()).containsExactly("Comment", "2000");
    assertThat(v.get(0).field()).isEqualTo("comments[1].commentText");
    assertThat(save("2026-01-01", SA, "", List.of("x".repeat(2000)))).isEmpty();
    assertThat(save("2026-01-01", SA, "", List.of("é".repeat(1001)))).hasSize(1);
  }

  @Test
  void undeclareNote() {
    assertThat(Ms325Rules.undeclareNote(null).key()).isEqualTo("results.error.milestone.undeclare.note.required");
    assertThat(Ms325Rules.undeclareNote("  ").key()).isEqualTo("results.error.milestone.undeclare.note.required");
    assertThat(Ms325Rules.undeclareNote("x".repeat(1980))).isNull();
    assertThat(Ms325Rules.undeclareNote("x".repeat(1981)).key())
        .isEqualTo("results.error.milestone.undeclare.note.length");
  }

  @Test
  void updateButton() {
    assertThat(Ms325Rules.updateEnabled("APP", "Y", "FG", DE, true)).isTrue();
    assertThat(Ms325Rules.updateEnabled("FG", "N", "RG", SA, true)).isTrue();
    // FG / NR need forest cover.
    assertThat(Ms325Rules.updateEnabled("APP", "N", "FG", SA, true)).isFalse();
    assertThat(Ms325Rules.updateEnabled("APP", "N", "NR", SA, true)).isFalse();
    // Status APP / FG only (RET / AMG first).
    for (String s : List.of("RET", "AMG", "AMD", "SUB", "DFT")) {
      assertThat(Ms325Rules.updateEnabled(s, "Y", "PH", SA, true)).isFalse();
    }
    assertThat(Ms325Rules.updateEnabled("APP", "Y", "PH", NONE, true)).isFalse();
    assertThat(Ms325Rules.updateEnabled("APP", "Y", "PH", AP, false)).isFalse();
    assertThat(Ms325Rules.updateEnabled("APP", "Y", "", AP, true)).isFalse();
  }

  @Test
  void undeclareButton() {
    assertThat(Ms325Rules.undeclareEnabled("FG", "IDIR\\X", SA, "IDIR\\ME", "1", "2", true)).isTrue();
    assertThat(Ms325Rules.undeclareEnabled("FG", "", SA, "IDIR\\ME", "1", "2", true)).isFalse();
    assertThat(Ms325Rules.undeclareEnabled("AMG", "IDIR\\X", SA, "IDIR\\ME", "1", "2", true)).isFalse();
    assertThat(Ms325Rules.undeclareEnabled("AMD", "IDIR\\X", SA, "IDIR\\ME", "1", "2", true)).isFalse();
    assertThat(Ms325Rules.undeclareEnabled("APP", "IDIR\\X", DE, "IDIR\\ME", "1", "2", true)).isFalse();
    assertThat(Ms325Rules.undeclareEnabled("APP", "IDIR\\X", DE, "IDIR\\ME", "1", "1", true)).isTrue();
    assertThat(Ms325Rules.undeclareEnabled("APP", "IDIR\\X", NONE, "IDIR\\ME", "1", "1", true)).isFalse();
    assertThat(Ms325Rules.undeclareEnabled("APP", "IDIR\\X", AP, "IDIR\\ME", "1", "1", false)).isFalse();
  }

  @Test
  void saveAndCalendar() {
    assertThat(Ms325Rules.saveAllowed("APP", true)).isTrue();
    assertThat(Ms325Rules.saveAllowed("AMD", true)).isTrue();
    assertThat(Ms325Rules.saveAllowed("RET", true)).isFalse();
    assertThat(Ms325Rules.saveAllowed("AMG", true)).isFalse();
    assertThat(Ms325Rules.saveAllowed("APP", false)).isFalse();
    assertThat(Ms325Rules.declaredDateDisabled("RET")).isTrue();
    assertThat(Ms325Rules.declaredDateDisabled("AMG")).isFalse();
  }
}
