package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.GEOM;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.definition;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.opening;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.texts;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.stocking.common.ValidateBgc;
import ca.bc.gov.nrs.results.api.search.bgc.BecFields;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.ExistingSu;
import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.SuRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS_XML_SUBMISSION ACCUMULATE_STANDARDS / _LAYER / _LAYER_SPP / ACCUMULATE_MILESTONE (PROD). */
class XmlStandardsAccumulatorTest {

  private final XmlStandardsDao dao = mock(XmlStandardsDao.class);
  private final XmlStandardsRules rules = mock(XmlStandardsRules.class);
  private final ValidateBgc bgc = mock(ValidateBgc.class);
  private final XmlGeometryReader geometry = mock(XmlGeometryReader.class);
  private final XmlStandardsAccumulator acc = new XmlStandardsAccumulator(dao, rules, bgc, geometry);
  private final XmlStandardsState s = new XmlStandardsState();
  private long seq = 100;

  @BeforeEach
  void setUp() {
    when(dao.nextSsuId()).thenAnswer(i -> ++seq);
    when(dao.nextEcologyId()).thenAnswer(i -> ++seq);
    when(dao.nextLayerId()).thenAnswer(i -> ++seq);
    when(geometry.read(any(), any(), any())).thenReturn(Optional.empty());
  }

  private static String standards(String su, String extra) {
    return "<standardsProperty><Standards><standardsUnitID>" + su + "</standardsUnitID>" + extra
        + "</Standards></standardsProperty>";
  }

  private static String amendment(String rationale, String objective, String layers) {
    return "<standardsAmendmentProperty><StandardsAmendment><standardsAmendmentRationale>" + rationale
        + "</standardsAmendmentRationale><regenObjectivesProperty><RegenObjective>" + objective
        + "</RegenObjective></regenObjectivesProperty>" + layers + "</StandardsAmendment></standardsAmendmentProperty>";
  }

  @Test
  void newSuGetsSequenceIdsAndFormattedBec() {
    XmlOpeningWork w = work(definition("I", standards("a1", "<netArea>12.5</netArea><bgcZone> cwh </bgcZone>"
        + "<bgcSubzone>VM</bgcSubzone><bgcSeral>x</bgcSeral><bgcSiteType>01</bgcSiteType>"
        + "<maximumAllowableSoilDisturbancePercentage>5</maximumAllowableSoilDisturbancePercentage>"
        + "<standardsRegimeID>123</standardsRegimeID><mof:spatialMetaData><mof:captureMethodCode>GPS"
        + "</mof:captureMethodCode><mof:observationDate>2020-05-06Z</mof:observationDate></mof:spatialMetaData>")),
        "I");
    when(bgc.validate(any())).thenReturn(new BecFields("CWH", "vm", "", "", "", "01", "X"));
    when(rules.standardSpatialOnly(OPENING, s)).thenReturn(false);
    assertThat(acc.accumulateStandards(w, s)).isTrue();
    SuRow r = s.sus.get(0);
    assertThat(r.ssuId()).isEqualTo(101L);
    assertThat(r.ecologyId()).isEqualTo(102L);
    assertThat(r.standardsUnitId()).isEqualTo("A1");
    assertThat(r.bgcZone()).isEqualTo("CWH");
    assertThat(r.bgcSubzone()).isEqualTo("vm");
    assertThat(r.bgcVariant()).isNull();
    assertThat(r.becSiteType()).isEqualTo("01");
    assertThat(r.becSeral()).isEqualTo("X");
    assertThat(r.regimeId()).isEqualTo(123L);
    assertThat(r.netArea()).isEqualByComparingTo("12.5");
    assertThat(r.revisionCount()).isEqualTo(1L);
    assertThat(r.spatialPresentInd()).isEqualTo("N");
    assertThat(r.captureMethodCode()).isEqualTo("GPS");
    assertThat(r.observationDate()).isEqualTo(LocalDate.of(2020, 5, 6));
    assertThat(w.ssuIdsByLabel).containsEntry("A1", 101L);
    verify(bgc).validate(new BecFields("cwh", "VM", null, null, null, "01", "x"));
  }

  @Test
  void invalidBecIsStoredTrimmedNotUppercased() {
    XmlOpeningWork w = work(definition("U", standards("A", "<bgcZone> zz </bgcZone>")), "U");
    acc.accumulateStandards(w, s);
    assertThat(s.sus.get(0).bgcZone()).isEqualTo("zz");
  }

  @Test
  void existingLiveSuKeepsItsIdsAndRevisions() {
    XmlOpeningWork w = work(definition("U", standards("A", "") + standards("B", "")), "U");
    when(dao.existingSu(OPENING, "A", false)).thenReturn(Optional.of(new ExistingSu(7L, 8L, 3L, 4L)));
    when(geometry.read(any(), eq("Standards Unit B"), any())).thenReturn(Optional.of(GEOM));
    acc.accumulateStandards(w, s);
    assertThat(s.sus).extracting(SuRow::ssuId).containsExactly(7L, 101L);
    assertThat(s.sus.get(0).revisionCount()).isEqualTo(3L);
    assertThat(s.sus.get(0).ecoRevisionCount()).isEqualTo(4L);
    assertThat(s.sus.get(1).spatialPresentInd()).isEqualTo("Y");
    assertThat(s.sus.get(1).geometry()).isEqualTo(GEOM);
    verify(dao, never()).existingSu(anyLong(), anyString(), eq(true));
  }

  @Test
  void prescriptionAmendmentLooksAtTheAmendmentFirstAndDerivesTheObligation() {
    XmlOpeningWork w = work(definition("A", standards("A", amendment("why",
        "<regenObligationInd>junk</regenObligationInd><lateOffset>18</lateOffset>", ""))
        + standards("B", amendment("why", "<regenOffset>3</regenOffset><lateOffset>18</lateOffset>", ""))), "A");
    when(rules.isPrescriptionAmendment(OPENING, "A")).thenReturn(true);
    when(dao.existingSu(OPENING, "A", true)).thenReturn(Optional.of(new ExistingSu(7L, 8L, 5L, 6L)));
    acc.accumulateStandards(w, s);
    // A non-blank unrecognised boolean is false ('N'); B has none but a regen offset: derived 'Y'.
    assertThat(s.sus).extracting(SuRow::regenObligationInd).containsExactly("N", "Y");
    assertThat(s.sus.get(0).ssuId()).isEqualTo(7L);
    verify(dao).existingSu(OPENING, "B", true);
    verify(dao).existingSu(OPENING, "B", false);
  }

  @Test
  void obligationNotDerivedOutsideAnAmendment() {
    XmlOpeningWork w = work(definition("U", standards("A", amendment("why",
        "<regenOffset>3</regenOffset><lateOffset>18</lateOffset>", ""))), "U");
    acc.accumulateStandards(w, s);
    assertThat(s.sus.get(0).regenObligationInd()).isNull();
    assertThat(s.sus.get(0).regenDelay()).isEqualTo(3);
    assertThat(s.sus.get(0).lateOffset()).isEqualTo(18);
    assertThat(s.sus.get(0).rationale()).isEqualTo("why");
  }

  @Test
  void rationaleOver2000Is303AndStops() {
    XmlOpeningWork w = work(definition("U", standards("A", amendment("x".repeat(2001),
        "<lateOffset>18</lateOffset>", "")) + standards("B", "")), "U");
    assertThat(acc.accumulateStandards(w, s)).isFalse();
    assertThat(texts(w.messages())).containsExactly("key:results.web.error.rationalCommentsOverlimit");
    assertThat(s.sus).isEmpty();
    verify(dao, never()).nextSsuId();
  }

  @Test
  void tempColumnOverflowIsTheOthersText() {
    XmlOpeningWork w = work(definition("U", standards("A", "<mof:spatialMetaData><mof:dataQualityComment>"
        + "y".repeat(256) + "</mof:dataQualityComment></mof:spatialMetaData>")), "U");
    assertThat(acc.accumulateStandards(w, s)).isFalse();
    assertThat(texts(w.messages())).containsExactly("An -12899,ORA-12899: value too large for column \"THE\"."
        + "\"RESULTS_ACCUMU_STANDARDS_TEMP\".\"DATA_QUALITY_COMMENT\" (actual: 256, maximum: 255) error has"
        + " occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_STANDARDS procedure");
  }

  @Test
  void layersAndSpeciesOnlyWithAnAmendment() {
    String layer = "<standardLayerList><StandardLayer><stockingLayerCode>i</stockingLayerCode><wellSpaced>1200"
        + "</wellSpaced><maxConifer>9</maxConifer><heightRelativeToCompCode>pct</heightRelativeToCompCode>"
        + "<standardLayerSpeciesList><StandardLayerSpecies><speciesCode>fdc</speciesCode><minHeight>1.5</minHeight>"
        + "<preferredSpeciesInd>true</preferredSpeciesInd></StandardLayerSpecies><StandardLayerSpecies>"
        + "<speciesCode>cw</speciesCode></StandardLayerSpecies></standardLayerSpeciesList></StandardLayer>"
        + "</standardLayerList>";
    XmlOpeningWork w = work(definition("U", standards("a", amendment("r", "<lateOffset>1</lateOffset>", layer))),
        "U");
    when(dao.existingLayer(101L, "I", false)).thenReturn(Optional.of(new long[] {50L, 6L}));
    when(dao.existingSpeciesRevision(50L, "FDC", "Y", false)).thenReturn(Optional.of(9L));
    acc.accumulateStandards(w, s);
    assertThat(s.layers).hasSize(1);
    assertThat(s.layers.get(0).stockingLayerId()).isEqualTo(50L);
    assertThat(s.layers.get(0).revisionCount()).isEqualTo(6L);
    assertThat(s.layers.get(0).targetStocking()).isEqualByComparingTo("1200");
    assertThat(s.layers.get(0).treeSizeUnitCode()).isEqualTo("PCT");
    assertThat(s.layers.get(0).standardsUnitId()).isEqualTo("A");
    assertThat(s.species).extracting(XmlStandardsState.SppRow::speciesCode).containsExactly("FDC", "CW");
    assertThat(s.species).extracting(XmlStandardsState.SppRow::preferredInd).containsExactly("Y", "N");
    assertThat(s.species).extracting(XmlStandardsState.SppRow::revisionCount).containsExactly(9L, 1L);
    verify(dao, never()).existingLayer(anyLong(), any(), eq(true));
  }

  @Test
  void layerFailureUsesTheCopyPastedSppText() {
    String layer = "<standardLayerList><StandardLayer><stockingLayerCode>I</stockingLayerCode></StandardLayer>"
        + "</standardLayerList>";
    XmlOpeningWork w = work(definition("U", standards("A", amendment("r", "<lateOffset>1</lateOffset>", layer))),
        "U");
    when(dao.existingLayer(anyLong(), any(), anyBoolean())).thenThrow(new org.springframework.jdbc
        .UncategorizedSQLException("x", "s", new java.sql.SQLException("ORA-01722: invalid number", "x", 1722)));
    assertThat(acc.accumulateStandards(w, s)).isFalse();
    assertThat(texts(w.messages())).containsExactly("An ORA-01722: invalid number error has occurred in"
        + " RESULTS_XML_SUBMISSION.ACCUMULATE_STANDARDS_LAYER_SPP procedure");
  }

  @Test
  void noDefinitionNoStandards() {
    XmlOpeningWork w = work(opening(""), null);
    assertThat(acc.accumulateStandards(w, s)).isTrue();
    assertThat(s.sus).isEmpty();
  }

  @Test
  void milestonesAreUppercasedWithTheExtentIndicator() {
    XmlOpeningWork w = work(opening("<openingItem><MilestoneDeclaration><standardsUnitID>a</standardsUnitID>"
        + "<milestoneType>fg</milestoneType><declarationDate>2023-06-01</declarationDate><comment>c</comment>"
        + "<extentFeasibleDeclaredInd>1</extentFeasibleDeclaredInd></MilestoneDeclaration></openingItem>"), "U");
    assertThat(acc.accumulateMilestones(w, s)).isTrue();
    assertThat(s.milestones).containsExactly(new XmlStandardsState.MilestoneRow("A", "FG", OPENING,
        LocalDate.of(2023, 6, 1), "c", "Y", 77L, "BCEID\\LICENSEE"));
  }

  @Test
  void spatialOnlyFlagIsSetAfterAccumulation() {
    XmlOpeningWork w = work(definition("U", standards("A", "")), "U");
    when(rules.standardSpatialOnly(OPENING, s)).thenReturn(true);
    acc.accumulateStandards(w, s);
    assertThat(w.standardsSpatialOnly).isTrue();
    assertThat(s.sus.get(0).netArea()).isNull();
    assertThat(s.sus.get(0).maxSoil()).isEqualTo((BigDecimal) null);
  }
}
