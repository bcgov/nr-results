package ca.bc.gov.nrs.results.api.opening.forestcover;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** ForestCoverStore.write order: accumulate, validate (stop on errors), process; ids in draft order. */
class ForestCoverCoreWriterTest {

  private final FcAccumulator accumulator = mock(FcAccumulator.class);
  private final FcValidator validator = mock(FcValidator.class);
  private final FcProcessor processor = mock(FcProcessor.class);
  private final FcErrorText errorText = mock(FcErrorText.class);
  private final ForestCoverCoreWriter writer = new ForestCoverCoreWriter(accumulator, validator, processor, errorText);

  private static ForestCoverDraft draft(boolean exhibitA) {
    ForestCoverDraft.Polygon p = new ForestCoverDraft.Polygon(null, null, "1", null, null, null, null, null, null,
        null, null, null, null, "IMM", "ART", exhibitA, List.of(), List.of());
    return new ForestCoverDraft(42L, List.of(p, p));
  }

  @Test
  void validationErrorsStopBeforeProcessing() {
    FcAccumulation acc = FcFixtures.valid();
    when(accumulator.accumulate(any(), any())).thenReturn(acc);
    when(validator.validate(acc)).thenReturn(List.of(FcError.of(116, null), FcError.of(128, null)));
    when(errorText.online(any(FcError.class))).thenReturn(RuleViolation.error("k"));
    assertThatThrownBy(() -> writer.save(draft(false), "U"))
        .satisfies(e -> assertThat(((BusinessRuleException) e).getViolations()).hasSize(2));
    verify(processor, never()).process(any());
  }

  @Test
  void returnsNewIdsInDraftOrder() {
    PolygonRow second = FcFixtures.with(FcFixtures.polygon(200, "2"), Map.of());
    PolygonRow first = FcFixtures.polygon(300, "1");
    FcAccumulation acc = FcFixtures.acc(List.of(
        new PolygonRow(1, 42, 200, null, null, "2", null, null, null, null, null, null, null, null, null, null, null,
            "U", null, FcAccumulation.GeometrySource.NONE, null, null, false),
        new PolygonRow(0, 42, 300, null, null, "1", null, null, null, null, null, null, null, null, null, null, null,
            "U", null, FcAccumulation.GeometrySource.NONE, null, null, false)),
        List.of(), List.of(), List.of(), List.of());
    when(accumulator.accumulate(any(), any())).thenReturn(acc);
    when(validator.validate(acc)).thenReturn(List.of());
    ForestCoverSaveResult r = writer.save(draft(true), "U");
    assertThat(r.forestCoverIds()).containsExactly(300L, 200L);
    assertThat(r.exhibitARequested()).isTrue();
    verify(processor).process(acc);
    assertThat(second.forestCoverId()).isNotEqualTo(first.forestCoverId());
  }
}
