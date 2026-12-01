package ca.bc.gov.nrs.results.api.opening.stocking.common;

import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** RESULTS_STANDARDS.edit_ssid, shared by RESULTS311 and RESULTS312. */
class EditSsidTest {

  private static final BigDecimal R = new BigDecimal(200);

  private static List<String> run(EditSsid.RegimeFacts f, EditSsid.Prior prior, String action, String client,
      boolean hasClient, boolean covers) {
    List<RuleViolation> out = new ArrayList<>();
    EditSsid.check(R, f, () -> prior, action, client, () -> hasClient, () -> covers, out);
    return out.stream().map(RuleViolation::key).toList();
  }

  @Test
  void notFoundStopsWithoutReadingThePriorSu() {
    AtomicInteger reads = new AtomicInteger();
    List<RuleViolation> out = new ArrayList<>();
    EditSsid.check(R, null, () -> {
      reads.incrementAndGet();
      return new EditSsid.Prior(true, null);
    }, "U", "1", () -> false, () -> false, out);
    assertThat(out).extracting(RuleViolation::key).containsExactly("results.web.usr.database.record.regimeNRF");
    assertThat(reads).hasValue(0);
  }

  @Test
  void expiryAndClientOnlyWhenChangedDistrictAlways() {
    EditSsid.RegimeFacts f = new EditSsid.RegimeFacts("SUB", true, 2);
    assertThat(run(f, new EditSsid.Prior(true, new BigDecimal(100)), "U", "00012345", false, false)).containsExactly(
        "results.web.usr.database.record.regimeAPP", "results.web.usr.database.record.regimeExpired",
        "results.web.usr.database.record.regimeClient", "results.web.usr.database.record.regimeDistrict");
    assertThat(run(f, new EditSsid.Prior(true, R), "U", "00012345", false, true))
        .containsExactly("results.web.usr.database.record.regimeAPP");
    assertThat(run(f, new EditSsid.Prior(false, null), "U", "00012345", false, true))
        .containsExactly("results.web.usr.database.record.regimeAPP");
    assertThat(run(new EditSsid.RegimeFacts("APP", false, 2), new EditSsid.Prior(true, null), "U", "", false, true))
        .isEmpty();
  }

  @Test
  void changedRule() {
    assertThat(EditSsid.changed(new EditSsid.Prior(true, new BigDecimal("200.0")), R, "U")).isFalse();
    assertThat(EditSsid.changed(new EditSsid.Prior(true, new BigDecimal(100)), R, "U")).isTrue();
    assertThat(EditSsid.changed(new EditSsid.Prior(true, null), R, "U")).isTrue();
    assertThat(EditSsid.changed(new EditSsid.Prior(false, null), R, "U")).isFalse();
    // RESULTS311 inserts with 'I': always changed.
    assertThat(EditSsid.changed(new EditSsid.Prior(false, null), R, "I")).isTrue();
  }
}
