package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.GEOM;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.definition;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.opening;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.su;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.texts;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.ExistingSuRow;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.jdbc.UncategorizedSQLException;

/** RESULTS_OPENING_VALIDATION.VALIDATE_STANDARDS orchestration (D.7). */
class XmlStandardsValidatorTest {

  private final XmlStandardsDao dao = mock(XmlStandardsDao.class);
  private final XmlStandardsRules rules = mock(XmlStandardsRules.class);
  private final XmlStandardsEdits edits = mock(XmlStandardsEdits.class);
  private final XmlStandardsLayerEdits layerEdits = mock(XmlStandardsLayerEdits.class);
  private final XmlGeometryReader geometry = mock(XmlGeometryReader.class);
  private final XmlStandardsValidator validator = new XmlStandardsValidator(dao, rules, edits, layerEdits, geometry);
  private final XmlStandardsState s = new XmlStandardsState();

  @BeforeEach
  void setUp() {
    when(rules.trueActionCode(any(), any(), any())).thenAnswer(i -> i.getArgument(1));
    when(dao.openingApproveDate(anyLong())).thenReturn(Optional.of(Optional.of(LocalDate.of(2020, 2, 2))));
    when(geometry.read(any(), any(), any())).thenReturn(Optional.empty());
  }

  private XmlOpeningWork run(String action) {
    XmlOpeningWork w = work(definition(action, "<sitePlanExemption>y</sitePlanExemption>"), action);
    validator.validate(w, s);
    return w;
  }

  @Test
  void nothingWithoutAnOpeningDefinition() {
    XmlOpeningWork w = work(opening(""), null);
    validator.validate(w, s);
    assertThat(w.messages()).isEmpty();
    Mockito.verifyNoInteractions(edits);
  }

  @Test
  void minorAmendmentMayNotAddAnSu() {
    s.sus.add(su(1L, "A"));
    s.sus.add(su(2L, "B"));
    when(dao.existingSus(OPENING)).thenReturn(List.of(new ExistingSuRow(1L, "A", null, null, 1L)));
    assertThat(texts(run("M").messages())).containsExactly("261|");
    // Under M the obligation / regen / layer edits are skipped.
    verify(edits, never()).editStandardObligation(any());
  }

  @Test
  void nonAmendmentCallsTheEditsInOrderWithTheLiveSsuId() {
    s.sus.add(su(2L, "B"));
    s.sus.add(su(1L, "A"));
    when(dao.liveSuExists(1L)).thenReturn(true);
    when(dao.hasMilestone(1L, "RG")).thenReturn(true);
    when(edits.editStandard(any(), any(), any())).thenReturn(List.of(XmlStandardsMessages.val(76, " x")));
    XmlOpeningWork w = run("U");
    InOrder o = Mockito.inOrder(edits, layerEdits);
    o.verify(edits).editStandard(any(), eq(s.sus.get(1)), eq(1L));
    o.verify(edits).editStandardObligation(s.sus.get(1));
    o.verify(edits).regenNoRegenEdit(s.sus.get(1), "Y");
    o.verify(layerEdits).validateLayers(s, OPENING, 1L, LocalDate.of(2020, 2, 2), false);
    o.verify(edits).editStandard(any(), eq(s.sus.get(0)), eq(null));
    o.verify(edits).regenNoRegenEdit(s.sus.get(0), null);
    assertThat(w.messages()).hasSize(2);
  }

  @Test
  void prescriptionAmendmentUsesTheAmendmentEdits() {
    s.sus.add(su(1L, "A"));
    when(rules.isPrescriptionAmendment(OPENING, "A")).thenReturn(true);
    when(dao.amdSuExists(1L)).thenReturn(true);
    when(dao.openingApproveDate(anyLong())).thenReturn(Optional.empty());
    run("A");
    verify(edits).editStandardAmd(any(), eq(s.sus.get(0)), eq(OPENING), eq(1L));
    // No opening row: TRUNC(submission timestamp).
    verify(layerEdits).validateLayers(s, OPENING, 1L, LocalDate.of(2024, 3, 5), true);
    verify(edits, never()).editStandard(any(), any(), any());
  }

  @Test
  void spatialOnlyAmendmentIs237() {
    s.sus.add(su(1L, "A"));
    when(rules.standardSpatialOnly(OPENING, s)).thenReturn(true);
    when(rules.isPrescriptionAmendment(OPENING, "A")).thenReturn(true);
    assertThat(texts(run("A").messages())).containsExactly("237| Value: Spatial-only Stocking Standard Submission");
    Mockito.verifyNoInteractions(edits);
  }

  @Test
  void formAWithoutStandardsIs236UnlessOpeningSpatialOnly() {
    assertThat(texts(run("I").messages())).containsExactly("236|");
    XmlOpeningWork w = work(definition("U", ""), "U");
    w.openingSpatialOnly = true;
    validator.validate(w, s);
    assertThat(w.messages()).isEmpty();
  }

  @Test
  void unexpectedDatabaseErrorEndsTheProcedure() {
    s.sus.add(su(1L, "A"));
    s.sus.add(su(2L, "B"));
    when(edits.editStandard(any(), any(), any()))
        .thenThrow(new UncategorizedSQLException("x", "sql", new SQLException("ORA-01722: invalid number\nmore",
            "42000", 1722)));
    assertThat(texts(run("U").messages())).containsExactly("An ORA-01722: invalid number error has occurred in"
        + " RESULTS_OPENING_VALIDATION.VALIDATE_STANDARDS package/procedure");
    verify(edits, Mockito.times(1)).editStandard(any(), any(), any());
  }

  @Test
  void contextTakesTheTempOpeningValues() {
    XmlOpeningWork w = work(definition("U", "<openingGrossArea>12.5</openingGrossArea>"), "U");
    w.openCategoryCode = "FTML";
    XmlStandardsEdits.Context c = validator.context(w, s, XmlStandardsDom.definition(w.opening()));
    assertThat(c.tempGrossArea()).isEqualByComparingTo("12.5");
    assertThat(c.tempSpExemptInd()).isEqualTo("N");
    assertThat(c.tempOpenCategoryCode()).isEqualTo("FTML");
    assertThat(c.tempAdminDistrictNo()).isEqualTo(44L);
    assertThat(c.clientNumber()).isEqualTo("00012345");
  }

  @Test
  void grossAreaFallsBackToTheOpeningGeometryWithoutLeakingItsMessages() {
    XmlOpeningWork w = work(definition("U", "<sitePlanExemption>y</sitePlanExemption>"), "U");
    doAnswer(i -> {
      i.<XmlOpeningWork>getArgument(2).add(XmlMessage.literal(XmlMessage.Kind.GML, "bad"));
      return Optional.of(GEOM);
    }).when(geometry).read(any(), eq("Opening"), any());
    when(dao.featureArea1(GEOM)).thenReturn(new BigDecimal("3.4"));
    XmlStandardsEdits.Context c = validator.context(w, s, XmlStandardsDom.definition(w.opening()));
    assertThat(c.tempGrossArea()).isEqualByComparingTo("3.4");
    assertThat(c.tempSpExemptInd()).isEqualTo("Y");
    assertThat(w.messages()).isEmpty();
  }

  @Test
  void infrastructureErrorsPropagate() {
    s.sus.add(su(1L, "A"));
    when(edits.editStandard(any(), any(), any()))
        .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("down"));
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> run("U"))
        .isInstanceOf(org.springframework.dao.DataAccessResourceFailureException.class);
    verify(layerEdits, never()).validateLayers(any(), anyLong(), anyLong(), any(), anyBoolean());
  }
}
