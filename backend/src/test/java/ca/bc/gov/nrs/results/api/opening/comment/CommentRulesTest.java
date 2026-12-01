package ca.bc.gov.nrs.results.api.opening.comment;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The legacy rules of RESULTS131 / RESULTS132 (docs/legacy/business-rules-java.md "Comments"). */
class CommentRulesTest {

  // Results131CommentListForm.sourceTypeCombo (:49-81)
  @Test
  void sourceTypeCombinationMustBeInTheXrefWhenBothAreGiven() {
    RuleViolation v = CommentRules.sourceTypeCombination("OPEN", "BOGUS", (s, t) -> null);
    assertThat(v.key()).isEqualTo("results.web.error.invalid.value");
    assertThat(v.args()).containsExactly("Comment Source and Type Combination");
    assertThat(CommentRules.sourceTypeCombination("OPEN", "GENERAL", (s, t) -> "OPEN")).isNull();
  }

  @Test
  void sourceTypeCombinationIsSkippedWhenEitherIsBlank() {
    assertThat(CommentRules.sourceTypeCombination("OPEN", null, (s, t) -> null)).isNull();
    assertThat(CommentRules.sourceTypeCombination("", "GENERAL", (s, t) -> null)).isNull();
  }

  // Results131CommentListForm.typeMandatory (:84-95)
  @Test
  void addNewNeedsACommentType() {
    RuleViolation v = CommentRules.typeMandatory("");
    assertThat(v.key()).isEqualTo("sil.error.usr.required");
    assertThat(v.args()).containsExactly("Comment Type");
    assertThat(CommentRules.typeMandatory("GENERAL")).isNull();
  }

  // Results132CommentEditorForm.dataEntered (:51-63): hasAValue, so blanks pass as legacy.
  @Test
  void commentCannotBeBlankButSpacesAreAValue() {
    assertThat(CommentRules.commentEntered(null).key()).isEqualTo("results.web.error.usr.cannot.be.blank");
    assertThat(CommentRules.commentEntered("").args()).containsExactly("Comment");
    assertThat(CommentRules.commentEntered("  ")).isNull();
  }

  // Results132CommentEditorForm StringLengthValidator(2000) (:70)
  @Test
  void commentIsLimitedTo2000CharactersAndBytes() {
    assertThat(CommentRules.commentLength("a".repeat(2000))).isNull();
    RuleViolation v = CommentRules.commentLength("a".repeat(2001));
    assertThat(v.key()).isEqualTo("results.web.error.invalid.length");
    assertThat(v.args()).containsExactly("Comment", "2000");
    // 1999 characters but 2001 bytes: legacy passed it and failed on the column.
    assertThat(CommentRules.commentLength("a".repeat(1997) + "éé")).isNotNull();
  }

  // getSaveAllowed (Results131CommentListForm, Results132CommentEditorForm)
  @Test
  void stockingCommentsAndRetiredOrAmalgamatedOpeningsAreReadOnly() {
    assertThat(CommentRules.stockingType("stocking")).isTrue();
    assertThat(CommentRules.stockingType("GENERAL")).isFalse();
    List<String> locked = List.of("Retired", "Amalgamate");
    assertThat(CommentRules.statusLocked(" Retired ", locked)).isTrue();
    assertThat(CommentRules.statusLocked("retired", locked)).isFalse();
    assertThat(CommentRules.statusLocked("Approved", locked)).isFalse();
    assertThat(CommentRules.statusLocked(null, locked)).isFalse();
  }

  // RESULTS_132_COMMENT_EDITOR required_value checks
  @Test
  void requiredKeysFollowEachLegacyProcedure() {
    CommentOwner su = new CommentOwner("SU", 1L, null, null, null, null);
    assertThat(CommentRules.missingKeyTable(su, "GENERAL", CommentRules.Op.GET)).isEqualTo("STOCKING_COMMENT_LINK");
    assertThat(CommentRules.missingKeyTable(su, "MILSTONE", CommentRules.Op.GET))
        .isEqualTo("STOCKING_MILESTONE_CMT_LINK");
    // GET with a NULL type: "type <> 'MILSTONE'" is NULL, neither check fires.
    assertThat(CommentRules.missingKeyTable(su, null, CommentRules.Op.GET)).isNull();
    assertThat(CommentRules.missingKeyTable(su, null, CommentRules.Op.ADD)).isEqualTo("STOCKING_COMMENT_LINK");

    CommentOwner suNoMilestone = new CommentOwner("SU", 1L, 9L, null, null, null);
    assertThat(CommentRules.missingKeyTable(suNoMilestone, "MILSTONE", CommentRules.Op.ADD))
        .isEqualTo("STOCKING_MILESTONE_CMT_LINK");
    assertThat(CommentRules.missingKeyTable(suNoMilestone, "MILSTONE", CommentRules.Op.GET)).isNull();

    CommentOwner rslt = new CommentOwner("RSLT", 1L, null, null, null, null);
    assertThat(CommentRules.missingKeyTable(rslt, "GENERAL", CommentRules.Op.REMOVE))
        .isEqualTo("ACTIVITY_TU_COMMENT_LINK");

    CommentOwner proj = new CommentOwner("PROJ", null, null, null, null, null);
    assertThat(CommentRules.missingKeyTable(proj, "GENERAL", CommentRules.Op.ADD)).isNull();
    assertThat(CommentRules.missingKeyTable(proj, "GENERAL", CommentRules.Op.REMOVE))
        .isEqualTo("SILV_PROJECT_COMMENT_LINK");

    RuleViolation m = CommentRules.missing("STOCKING_COMMENT_LINK");
    assertThat(m.key()).isEqualTo("results.web.usr.database.missing");
    assertThat(m.args()).containsExactly("RESULTS_132_COMMENT_EDITOR", "GET", "STOCKING_COMMENT_LINK");
  }
}
