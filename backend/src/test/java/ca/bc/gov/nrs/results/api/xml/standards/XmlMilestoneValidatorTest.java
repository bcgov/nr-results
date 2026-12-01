package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.opening;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.su;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.texts;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.milestone.DeclareEdit;
import ca.bc.gov.nrs.results.api.opening.milestone.MilestoneDeclaration;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.MilestoneRow;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.UncategorizedSQLException;

/** RESULTS_OPENING_VALIDATION.VALIDATE_MILESTONES (D.8) with milestones_can_be_declared / declare_edits. */
class XmlMilestoneValidatorTest {

  private final XmlStandardsDao dao = mock(XmlStandardsDao.class);
  private final MilestoneDeclaration declarations = mock(MilestoneDeclaration.class);
  private final XmlMilestoneValidator validator = new XmlMilestoneValidator(dao, declarations);
  private final XmlStandardsState s = new XmlStandardsState();

  private static MilestoneRow m(String su, String type, LocalDate date) {
    return new MilestoneRow(su, type, OPENING, date, null, "N", 77L, "X");
  }

  private List<String> run(String inner) {
    XmlOpeningWork w = work(opening(inner), null);
    validator.validate(w, s);
    return texts(w.messages());
  }

  @Test
  void onlyApprovedOrFreeGrowingOpeningsMayDeclare() {
    s.milestones.add(m("A", "FG", LocalDate.of(2020, 1, 1)));
    when(dao.openingStatusRows(OPENING)).thenReturn(List.of("AMD"));
    assertThat(run("")).containsExactly("238|");
  }

  @Test
  void aNullStatusIsNotRejected() {
    s.milestones.add(m("A", "RG", null));
    when(dao.openingStatusRows(OPENING)).thenReturn(Arrays.asList((String) null));
    when(dao.ssuIdsForLabel(OPENING, "A")).thenReturn(List.of(5L));
    assertThat(run("")).isEmpty();
    verify(declarations, never()).declareEdits(anyLong(), anyLong(), anyString(), any(), anyBoolean());
  }

  @Test
  void unknownSuIs211() {
    s.milestones.add(m("Z", "FG", LocalDate.of(2020, 1, 2)));
    when(dao.openingStatusRows(OPENING)).thenReturn(List.of("APP"));
    assertThat(run("")).containsExactly(
        "211| Value: Standards Unit ID Z Milestone Type: FG Declared Date: 2020-01-02");
  }

  @Test
  void declareEditsUseTheLowestSsuIdAndTheSubmittedLabel() {
    s.sus.add(su(3L, "A"));
    s.milestones.add(m("A", "FG", LocalDate.of(2020, 1, 2)));
    when(dao.openingStatusRows(OPENING)).thenReturn(List.of("APP"));
    when(dao.ssuIdsForLabel(OPENING, "A")).thenReturn(List.of(7L));
    LocalDateTime d = LocalDate.of(2020, 1, 2).atStartOfDay();
    when(declarations.declareEdits(OPENING, 3L, "FG", LocalDate.of(2020, 1, 2), true)).thenReturn(List.of(
        new DeclareEdit(DeclareEdit.Kind.FG_BEFORE_DUE, null, "FG", d, LocalDate.of(2021, 5, 1).atStartOfDay()),
        new DeclareEdit(DeclareEdit.Kind.NO_FOREST_COVER, null, "FG", d, null)));
    assertThat(run("<openingItem><ForestCoverPolygon/></openingItem>")).containsExactly(
        "246| Value: SU A FG Declared Date=2020-01-02 Due date=2021-05-01",
        "273| Value: SU A Milestone Type FG");
  }

  @Test
  void unexpectedErrorIsTheGenericRow() {
    s.milestones.add(m("A", "FG", null));
    when(dao.openingStatusRows(OPENING)).thenThrow(new UncategorizedSQLException("x", "s",
        new SQLException("ORA-00942: table or view does not exist", "42000", 942)));
    assertThat(run("")).containsExactly("An -942,ORA-00942: table or view does not exist error has occurred in"
        + " RESULTS_OPENING_VALIDATION.VALIDATE_MILESTONES package/procedure.");
  }
}
