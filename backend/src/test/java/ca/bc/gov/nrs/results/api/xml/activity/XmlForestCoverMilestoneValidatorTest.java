package ca.bc.gov.nrs.results.api.xml.activity;

import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.OPENING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.MilestoneRow;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** VALIDATE_MILESTONE (E.11): 74, 169, 170, 171, 238, 239 with the legacy suffixes. */
class XmlForestCoverMilestoneValidatorTest {

  private final XmlActivityDao dao = mock(XmlActivityDao.class);
  private final XmlForestCoverMilestoneValidator validator = new XmlForestCoverMilestoneValidator(dao);
  private static final LocalDate DAY = LocalDate.of(2026, 10, 1);

  @BeforeEach
  void setUp() {
    when(dao.ssuExists(anyLong(), anyString())).thenReturn(true);
    when(dao.codeEffective("silv_milestone_type_code", "FG")).thenReturn(true);
    when(dao.declaredDates(anyLong(), anyString(), anyString())).thenReturn(List.of());
  }

  private List<String> run(List<MilestoneRow> rows, Map<String, Long> sus, String status, String action) {
    return validator.validate(rows, sus, status, action).stream()
        .map(e -> e.number() + "|" + (e.suffix() == null ? "" : e.suffix())).toList();
  }

  @Test
  void validDeclaration() {
    assertThat(run(List.of(new MilestoneRow("A", "FG", OPENING, DAY)), Map.of(), "APP", "U")).isEmpty();
  }

  @Test
  void eachRule() {
    when(dao.ssuExists(OPENING, "B")).thenReturn(false);
    when(dao.declaredDates(OPENING, "B", "XX")).thenReturn(Arrays.asList(DAY, null, DAY));
    List<String> out = run(List.of(new MilestoneRow("B", "XX", OPENING, LocalDate.of(2050, 1, 1))), Map.of(),
        "DFT", "U");
    String ms = " (Standards Unit: B  Milestone Type: XX)";
    assertThat(out).containsExactly("74| Value: " + ms, "169| Value: " + ms, "170| Value: 2050-01-01" + ms,
        "170| Value: 2050-01-01" + ms, "171| Value: 2050-01-01" + ms, "238| Value: " + ms);
  }

  @Test
  void submittedStandardsSatisfy74AndANewOpeningDoesNotGet238() {
    when(dao.ssuExists(OPENING, "N")).thenReturn(false);
    assertThat(run(List.of(new MilestoneRow("N", "FG", OPENING, DAY)), Map.of("N", 5L), null, "I")).isEmpty();
  }

  @Test
  void sitePlanAmendment239Once() {
    when(dao.isSitePlan(OPENING)).thenReturn(true);
    List<MilestoneRow> two = List.of(new MilestoneRow("A", "FG", OPENING, DAY), new MilestoneRow("A", "FG", OPENING,
        DAY));
    assertThat(run(two, Map.of(), "APP", "A")).containsExactly("239|");
    assertThat(run(two, Map.of(), "APP", "U")).isEmpty();
    assertThat(run(List.of(), Map.of(), "APP", "A")).isEmpty();
  }
}
