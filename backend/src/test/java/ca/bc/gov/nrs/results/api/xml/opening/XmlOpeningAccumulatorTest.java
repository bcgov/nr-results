package ca.bc.gov.nrs.results.api.xml.opening;

import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.definition;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.rendered;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.state;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.tenure;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.work;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;

import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.OpeningTemp;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.TenureTemp;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/** ACCUMULATE_OPENING / _TENURE / _AMALG (§5): the temp rows as legacy wrote them. */
class XmlOpeningAccumulatorTest {

  private static final String KEY = "<rst:openingNumberKey><rst:mapsheetGrid>092</rst:mapsheetGrid>"
      + "<rst:mapsheetLetter>p</rst:mapsheetLetter><rst:mapsheetSquare>39</rst:mapsheetSquare>"
      + "<rst:mapsheetQuad>1</rst:mapsheetQuad><rst:mapsheetSubQuad>2</rst:mapsheetSubQuad>"
      + "<rst:openingNumber>007a</rst:openingNumber></rst:openingNumberKey>";

  private XmlOpeningJdbc db;
  private XmlOpeningAccumulator acc;

  @BeforeEach
  void setUp() {
    db = new XmlOpeningJdbc();
    acc = new XmlOpeningAccumulator(db.jdbc);
  }

  @Test
  void openingRowIsNormalisedAsLegacy() {
    XmlOpeningWork w = work(KEY + definition("<rst:previousStandType>nsr</rst:previousStandType>"
        + "<rst:previousSpecies2Code>fd</rst:previousSpecies2Code><rst:previousSiteIndex>18</rst:previousSiteIndex>"
        + "<rst:openingCategoryCode>FTFSM</rst:openingCategoryCode><rst:openingLocationName>Creek</rst:openingLocationName>"
        + "<rst:licenseeID>lic-1</rst:licenseeID><rst:actionCode>I</rst:actionCode>"));
    w.openingId = 5000L;
    XmlOpeningState s = state(w);
    assertThat(acc.accumulateOpening(w, s)).isTrue();
    OpeningTemp t = s.opening;
    assertThat(t.mapsheetGrid).isEqualTo(" 92");
    assertThat(t.mapsheetLetter).isEqualTo("P");
    assertThat(t.mapsheetSquare).isEqualTo("39");
    assertThat(t.openingNumber).isEqualTo("  7A");
    assertThat(t.openCategoryCode).as("R1: PROD discards the submitted category").isNull();
    assertThat(t.prevStockingStatusCode).isEqualTo("NSR");
    assertThat(t.prevTreeSpp2Code).isEqualTo("FD");
    assertThat(t.prevSiteIndex).isEqualByComparingTo("18");
    assertThat(t.openingLocnName).isEqualTo("CREEK");
    assertThat(t.licenseeOpeningId).isEqualTo("lic-1"); // not upper-cased
    assertThat(t.spExemptInd).isEqualTo("N");
    assertThat(t.revisionCount).isEqualTo(1);
    assertThat(t.spatialPresentInd).isEqualTo("N");
    assertThat(t.resultsSubmissionId).isEqualTo(XmlOpeningFixtures.SUBMISSION);
    assertThat(w.actionCode).isEqualTo("I");
    assertThat(w.openCategoryCode).isNull();
    assertThat(w.adminDistrictNo).isEqualTo(XmlOpeningFixtures.DISTRICT);
  }

  @Test
  void openingRevisionIsTheExistingOne() {
    XmlOpeningWork w = work(definition("<rst:openingCategoryCode>FTML</rst:openingCategoryCode>"
        + "<rst:actionCode>U</rst:actionCode>"));
    w.openingId = 10L;
    db.scalars.put(XmlOpeningAccumulator.OPENING_REVISION, List.of(4L));
    XmlOpeningState s = state(w);
    acc.accumulateOpening(w, s);
    assertThat(s.opening.revisionCount).isEqualTo(4);
  }

  @Test
  void tenureGetsBlankCpLastMarkAndDefaultRevision() {
    XmlOpeningWork w = work(definition(tenure("a1", null, "b1", true)));
    w.openingId = 10L;
    XmlOpeningState s = state(w);
    db.scalars.put(XmlOpeningAccumulator.TENURE_TIMBER_MARKS, Arrays.asList("m1", "m2"));
    assertThat(acc.accumulateTenure(w, s, s.input.definition().tenures().get(0))).isTrue();
    TenureTemp t = s.tenures.get(0);
    assertThat(t).isEqualTo(new TenureTemp(10L, "A1", " ", "M2", "B1", "Y", XmlOpeningFixtures.SUBMITTER, 1));
    assertThat(db.callsOf(XmlOpeningAccumulator.TENURE_TIMBER_MARKS).get(0).params()).containsEntry("cp", " ");
  }

  @Test
  void tenureFailureIsTheAccumulateLiteral() {
    XmlOpeningWork w = work(definition(tenure("a1", "1", "b1", false)));
    XmlOpeningState s = state(w);
    db.failures.put(XmlOpeningAccumulator.TENURE_TIMBER_MARKS,
        new DataIntegrityViolationException("x", new SQLException("ORA-01722: invalid number", "42000", 1722)));
    assertThat(acc.accumulateTenure(w, s, s.input.definition().tenures().get(0))).isFalse();
    assertThat(rendered(w)).containsExactly(
        "An -1722,ORA-01722: invalid number error has occurred in RESULTS_XML_SUBMISSION.ACCUMULATE_TENURE procedure");
  }

  @Test
  void amalgByTenureResolvesTheOpeningAndByIdTakesThePrimeLicence() {
    XmlOpeningWork w = work(definition("<rst:openingAmalgamationList><rst:OpeningAmalgamationCandidate>"
        + "<rst:tenureKey><rst:licenceNumber>a1</rst:licenceNumber><rst:cutblock>b</rst:cutblock></rst:tenureKey>"
        + "<rst:primaryOpeningIndicator>true</rst:primaryOpeningIndicator></rst:OpeningAmalgamationCandidate>"
        + "<rst:OpeningAmalgamationCandidate><rst:openingID>22</rst:openingID>"
        + "<rst:primaryOpeningIndicator>0</rst:primaryOpeningIndicator></rst:OpeningAmalgamationCandidate>"
        + "</rst:openingAmalgamationList>"));
    XmlOpeningState s = state(w);
    db.rows.put(XmlOpeningAccumulator.AMALG_BY_TENURE, List.of(row("OPENING_ID", new BigDecimal(21),
        "REVISION_COUNT", new BigDecimal(3))));
    db.rows.put(XmlOpeningAccumulator.AMALG_BY_OPENING, List.of(row("FOREST_FILE_ID", "F22", "CUTTING_PERMIT_ID",
        "C", "CUT_BLOCK_ID", "K", "REVISION_COUNT", new BigDecimal(7))));
    for (XmlOpeningInput.CandidateIn c : s.input.definition().candidates()) acc.accumulateAmalg(w, s, c);
    assertThat(s.amalgs).containsExactly(
        new XmlOpeningState.AmalgTemp(21L, "A1", " ", "B", "Y", XmlOpeningFixtures.SUBMITTER, 3L),
        new XmlOpeningState.AmalgTemp(22L, "F22", "C", "K", "N", XmlOpeningFixtures.SUBMITTER, 7L));
    assertThat(w.messages()).isEmpty(); // a candidate without a tenure key no longer fails (legacy NPE)
  }

  @Test
  void amalgNotFoundKeepsTheSubmittedKeysAndNoRevision() {
    XmlOpeningWork w = work(definition("<rst:openingAmalgamationList><rst:OpeningAmalgamationCandidate>"
        + "<rst:tenureKey><rst:licenceNumber>a1</rst:licenceNumber><rst:cuttingPermitID>x</rst:cuttingPermitID>"
        + "<rst:cutblock>b</rst:cutblock></rst:tenureKey><rst:primaryOpeningIndicator>false</rst:primaryOpeningIndicator>"
        + "</rst:OpeningAmalgamationCandidate></rst:openingAmalgamationList>"));
    XmlOpeningState s = state(w);
    acc.accumulateAmalg(w, s, s.input.definition().candidates().get(0));
    assertThat(s.amalgs.get(0)).isEqualTo(new XmlOpeningState.AmalgTemp(null, "A1", "X", "B", "N",
        XmlOpeningFixtures.SUBMITTER, null));
  }
}
