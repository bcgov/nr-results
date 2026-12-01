package ca.bc.gov.nrs.results.api.opening.amalgamation.request;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.amalgamation.request.Amg345Dao.Facts;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** RESULTS345 rules (Results345OpenAmalgForm validators and button enables). */
class Amg345RulesTest {

  static Facts app(long id, long district) {
    return new Facts(id, district, "APP");
  }

  @Test
  void onlyAppOpeningsCanBeSelected() {
    RuleViolation v = Amg345Rules.selection(new Facts(1, 10L, "AMG"), false, null, null, List.of(), null);
    assertThat(v.key()).isEqualTo("results.web.warning.amalgamate.approve.status.only");
  }

  @Test
  void selectAsPrimaryOnlyWhileNoPrimaryIsChosen() {
    assertThat(Amg345Rules.selection(app(2, 10), true, 1L, app(1, 10), List.of(), null).key())
        .isEqualTo(Amg345Rules.PRIMARY_SELECTED);
    assertThat(Amg345Rules.selection(app(2, 10), true, null, null, List.of(), null)).isNull();
  }

  @Test
  void districtComparesWithThePrimaryElseTheFirstListItem() {
    assertThat(Amg345Rules.selection(app(3, 11), false, 1L, app(1, 10), List.of(2L), app(2, 11)).key())
        .isEqualTo("results.web.error.usr.app.district.not.same");
    assertThat(Amg345Rules.selection(app(3, 11), true, null, null, List.of(2L), app(2, 10)).key())
        .isEqualTo("results.web.error.usr.app.district.not.same");
    assertThat(Amg345Rules.selection(app(3, 10), false, null, null, List.of(), null)).isNull();
  }

  @Test
  void districtWinsOverDuplicateInTheChain() {
    RuleViolation v = Amg345Rules.selection(app(1, 11), false, 1L, app(1, 10), List.of(), null);
    assertThat(v.key()).isEqualTo("results.web.error.usr.app.district.not.same");
  }

  @Test
  void duplicatesOfTheListOrThePrimaryAreRefused() {
    RuleViolation v = Amg345Rules.selection(app(2, 10), false, 1L, app(1, 10), List.of(2L), app(2, 10));
    assertThat(v.key()).isEqualTo("sil.error.usr.field.duplicateEntries");
    assertThat(v.args()).containsExactly("Openings");
    assertThat(Amg345Rules.selection(app(1, 10), false, 1L, app(1, 10), List.of(), null).key())
        .isEqualTo("sil.error.usr.field.duplicateEntries");
  }

  @Test
  void submitNeedsAPrimaryAndAListedOpening() {
    assertThat(Amg345Rules.complete(null, List.of(2L)).key()).isEqualTo(Amg345Rules.INCOMPLETE);
    assertThat(Amg345Rules.complete(1L, List.of()).key()).isEqualTo(Amg345Rules.INCOMPLETE);
    assertThat(Amg345Rules.complete(1L, List.of(2L))).isNull();
  }

  @Test
  void submitRechecksStatusDistrictAndDuplicates() {
    Map<Long, Facts> locked = new LinkedHashMap<>();
    locked.put(1L, app(1, 10));
    locked.put(2L, new Facts(2, 10L, "AMG"));
    locked.put(3L, app(3, 11));
    List<RuleViolation> v = Amg345Rules.submit(List.of(1L, 2L, 3L, 4L), locked);
    assertThat(v).extracting(RuleViolation::key).containsExactly(Amg345Rules.NOT_APP, Amg345Rules.NOT_APP,
        "results.web.error.usr.app.district.not.same");
    assertThat(v.get(0).args()).containsExactly("2");
    assertThat(v.get(1).args()).containsExactly("4");
    assertThat(Amg345Rules.submit(List.of(1L, 1L), locked)).extracting(RuleViolation::key)
        .containsExactly("sil.error.usr.field.duplicateEntries");
    assertThat(Amg345Rules.submit(List.of(1L, 3L), Map.of(1L, app(1, 10), 3L, app(3, 10)))).isEmpty();
  }

  @Test
  void openingIdListEndsWithAComma() {
    assertThat(Amg345Rules.openingIdList(List.of(1L, 2L, 3L))).isEqualTo("1,2,3,");
  }
}
