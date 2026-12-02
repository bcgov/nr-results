package ca.bc.gov.nrs.results.api.admin.districtoptions;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** RESULTS515 form validators (Results515DistrictOptionsForm), docs/legacy/screens.md AD515. */
class Dist515RulesTest {

  @Test
  void goAndSaveNeedADistrict() {
    assertThat(Dist515Rules.searchRequired(null).key()).isEqualTo("sil.error.usr.required");
    assertThat(Dist515Rules.searchRequired(null).args()).containsExactly("District");
    assertThat(Dist515Rules.searchRequired(10L)).isNull();
    assertThat(Dist515Rules.loadedRequired(null).args()).containsExactly("District");
    assertThat(Dist515Rules.loadedRequired(10L)).isNull();
  }

  @Test
  void changingTheDistrictAfterGoIsAKeyChange() {
    assertThat(Dist515Rules.keyChanged(10L, 11L).key()).isEqualTo("results.web.error.user.keychanged.generic");
    assertThat(Dist515Rules.keyChanged(10L, null).key()).isEqualTo("results.web.error.user.keychanged.generic");
    assertThat(Dist515Rules.keyChanged(10L, 10L)).isNull();
    assertThat(Dist515Rules.keyChanged(null, 11L)).isNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"a.b", "a@b@c", "a!b@c", "a#b@c", "a b@c;d", "a@b/c", "o'neil@x.ca", "a\"@b", " "})
  void badEmails(String email) {
    assertThat(Dist515Rules.emailFormat(email).key()).isEqualTo("results.web.error.invalidEmailFormat");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "first.last@gov.bc.ca", "x-y_z@b"})
  void goodEmails(String email) {
    assertThat(Dist515Rules.emailFormat(email)).isNull();
  }

  @Test
  void emailMustFitTheColumn() {
    String ok = "a".repeat(95) + "@b.ca";
    assertThat(Dist515Rules.emailLength(ok)).isNull();
    assertThat(Dist515Rules.emailLength(ok + "x").key()).isEqualTo("sil.error.usr.field.char.length");
    assertThat(Dist515Rules.emailLength(ok + "x").args()).containsExactly("District Inbox Email", "100");
  }

  @Test
  void checkboxIndicator() {
    assertThat(Dist515Rules.indicator("Y")).isEqualTo("Y");
    assertThat(Dist515Rules.indicator(null)).isEqualTo("N");
    assertThat(Dist515Rules.indicator("on")).isEqualTo("N");
  }
}
