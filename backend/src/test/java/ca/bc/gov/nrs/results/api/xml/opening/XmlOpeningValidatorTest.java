package ca.bc.gov.nrs.results.api.xml.opening;

import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.definition;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.rendered;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.state;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.work;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningJdbc.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.security.OpeningAccessDao;
import ca.bc.gov.nrs.results.api.security.OpeningAccessRules;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.AmalgTemp;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.OpeningTemp;
import ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningState.TenureTemp;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/** RESULTS_OPENING_VALIDATION D.1-D.6: one test per rule, with its error number and suffix. */
class XmlOpeningValidatorTest {

  private static final long ID = 10L;

  private XmlOpeningJdbc db;
  private OpeningAccessDao access;
  private XmlOpeningValidator v;
  private XmlOpeningWork w;
  private XmlOpeningState s;

  @BeforeEach
  void setUp() {
    db = new XmlOpeningJdbc();
    access = mock(OpeningAccessDao.class);
    when(access.updateFacts(anyLong(), any())).thenReturn(new OpeningAccessRules.UpdateFacts(1L, false, true, null, false));
    v = new XmlOpeningValidator(db.jdbc, access);
    w = work(definition("<rst:actionCode>U</rst:actionCode>"));
    s = state(w);
    s.opening = temp("U");
    // Every code is valid unless a test says otherwise.
    for (String t : List.of("OPEN_CATEGORY_CODE", "STOCKING_STATUS_CODE", "TREE_SPECIES_CODE", "AGE_CLASS_CODE",
        "HEIGHT_CLASS_CODE", "STOCKING_CLASS_CODE", "SITE_INDEX_SOURCE_CODE")) {
      db.objects.put(String.format(XmlOpeningValidator.ACTIVE_CODE, t), 1);
    }
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of("APP"));
  }

  private static OpeningTemp temp(String action) {
    OpeningTemp t = new OpeningTemp();
    t.openingId = ID;
    t.adminDistrictNo = XmlOpeningFixtures.DISTRICT;
    t.actionCode = action;
    t.spExemptInd = "N";
    t.spatialPresentInd = "N";
    t.revisionCount = 1;
    return t;
  }

  private void invalid(String table, String... codes) {
    Set<String> bad = Set.of(codes);
    db.answers.put(String.format(XmlOpeningValidator.ACTIVE_CODE, table), p -> bad.contains(p.get("code")) ? 0 : 1);
  }

  private void sitePlan(boolean yes) {
    db.rows.put(XmlOpeningValidator.SITE_PLAN, List.of(row("SU_COUNT", yes ? 2 : 0, "REGIME_COUNT", yes ? 1 : 0)));
  }

  private List<String> opening() {
    v.validateOpening(w, s);
    return rendered(w);
  }

  private static TenureTemp tenure(String f, String cp, String mark, String block, String prime) {
    return new TenureTemp(ID, f, cp, mark, block, prime, XmlOpeningFixtures.SUBMITTER, 1);
  }

  // ------------------------------------------------------------------ D.1

  @Test
  void spatialOnlyNeedsAnAttributeFreeUpdateWithGeometryOfAnExistingOpening() {
    s.opening.spatialPresentInd = "Y";
    s.openingExists = true;
    assertThat(XmlOpeningValidator.openingSpatialOnly(w, s)).isTrue();
    s.opening.openingLocnName = "X";
    assertThat(XmlOpeningValidator.openingSpatialOnly(w, s)).isFalse();
    s.opening.openingLocnName = null;
    s.tenures.add(tenure("A", " ", null, "B", "Y"));
    assertThat(XmlOpeningValidator.openingSpatialOnly(w, s)).isFalse();
    s.tenures.clear();
    s.openingExists = false;
    assertThat(XmlOpeningValidator.openingSpatialOnly(w, s)).isFalse();
  }

  @Test
  void spatialOnlyWithStandardsRequiresTheStandardsToBeSpatialOnly() {
    w = work(definition("<rst:actionCode>U</rst:actionCode><rst:standardsProperty><rst:Standards>"
        + "<rst:standardsUnitID>A</rst:standardsUnitID></rst:Standards></rst:standardsProperty>"));
    s = state(w);
    s.opening = temp("U");
    s.opening.spatialPresentInd = "Y";
    s.openingExists = true;
    assertThat(XmlOpeningValidator.openingSpatialOnly(w, s)).isFalse();
    w.standardsSpatialOnly = true;
    assertThat(XmlOpeningValidator.openingSpatialOnly(w, s)).isTrue();
  }

  @Test
  void spatialOnlySkipsEveryOpeningRule() {
    s.opening.spatialPresentInd = "Y";
    s.openingExists = true;
    s.opening.mapsheetGrid = "999";
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of("DFT"));
    assertThat(opening()).isEmpty();
  }

  // ------------------------------------------------------------------ D.3

  @Test
  void o1InvalidCategoryIs57AndSkipsThePreviousStandRules() {
    s.opening.openCategoryCode = "BAD";
    invalid("OPEN_CATEGORY_CODE", "BAD");
    s.opening.actionCode = "I";
    assertThat(opening()).containsExactly("57: Value: BAD");
  }

  @Test
  void o3VariationOnANonSitePlanIs263() {
    s.opening.actionCode = "V";
    sitePlan(false);
    assertThat(opening()).containsExactly("263:");
  }

  @Test
  void o4MinorAmendmentOnASitePlanIs328() {
    s.opening.actionCode = "M";
    sitePlan(true);
    assertThat(opening()).containsExactly("328:");
  }

  @Test
  void o5UnauthorisedLicenseeIs41WithTheOpeningId() {
    s.opening.actionCode = "I";
    s.tenures.add(tenure("A1", " ", "TM", "B1", "Y"));
    db.objects.put(XmlOpeningValidator.LICENSEE_COUNT, 0);
    db.scalars.put(XmlOpeningValidator.SB_FUND, List.of("N"));
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of());
    assertThat(opening()).containsExactly("41: Value: 10");
    assertThat(db.callsOf(XmlOpeningValidator.LICENSEE_COUNT).get(0).params())
        .containsEntry("client", "00012345").containsEntry("cp", " ").containsEntry("block", "B1");
  }

  @Test
  void checkLicenseeShortCuts() {
    s.tenures.add(tenure("A1", " ", "TM", "B1", "Y"));
    assertThat(v.checkLicensee(w, s, ID, "U")).isEqualTo("T");
    db.objects.put(XmlOpeningValidator.LICENSEE_COUNT, 0);
    db.scalars.put(XmlOpeningValidator.SB_FUND, List.of("Y"));
    assertThat(v.checkLicensee(w, s, ID, "I")).as("small business fund").isEqualTo("T");
    db.scalars.put(XmlOpeningValidator.SB_FUND, List.of());
    assertThat(v.checkLicensee(w, s, ID, null)).as("a NULL action falls through").isEqualTo("F");
    // Private mark: the mark becomes the file and the CP NULL.
    db.objects.put(XmlOpeningValidator.PRIVATE_MARK, 1);
    v.checkLicensee(w, s, ID, "O");
    assertThat(db.callsOf(XmlOpeningValidator.LICENSEE_COUNT).get(2).params()).containsEntry("cp", null);
    s.tenures.clear();
    assertThat(v.checkLicensee(w, s, ID, "I")).as("no tenure").isEqualTo("T");
  }

  @Test
  void checkLicenseeExceptionWritesItsLiteralAndNo41() {
    s.opening.actionCode = "I";
    s.tenures.add(tenure("A1", " ", "TM", "B1", "Y"));
    db.failures.put(XmlOpeningValidator.LICENSEE_COUNT,
        new DataIntegrityViolationException("x", new SQLException("ORA-01476: divisor is equal to zero", "22012", 1476)));
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of());
    assertThat(opening()).containsExactly("An -1476,ORA-01476: divisor is equal to zero error has occurred in"
        + " RESULTS_ACTIVITY_VALIDATION.CHECK_LICENSEE function.");
  }

  @Test
  void o6UpdateNeedsApprovedOrFreeGrowing() {
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of("DFT"));
    assertThat(opening()).containsExactly("43: Value: DFT");
  }

  @Test
  void o7PrescriptionAmendmentNeedsApprovedOrAmended() {
    s.opening.actionCode = "A";
    sitePlan(false);
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of("SUB"));
    assertThat(opening()).containsExactly("233: Value: SUB");
  }

  @Test
  void o8OpeningKeysMustExistOnUpdateAndNotOnInsert() {
    s.opening.mapsheetGrid = " 92";
    s.opening.mapsheetLetter = "P";
    s.opening.mapsheetSquare = "039";
    s.opening.mapsheetQuad = "0";
    s.opening.mapsheetSubQuad = "0";
    s.opening.openingNumber = "  12";
    assertThat(opening()).containsExactly("44: Value:  92P 039 0.0   12");
    w.messages().clear();
    s.opening.actionCode = "I";
    db.scalars.put(XmlOpeningValidator.OPENING_BY_MAPSHEET, List.of(4L));
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of());
    assertThat(opening()).containsExactly("142: Value:  92P 039 0.0   12");
  }

  @Test
  void o8MapsheetFormats() {
    s.opening.mapsheetGrid = " 91";
    s.opening.mapsheetLetter = "p";
    s.opening.mapsheetQuad = "5";
    s.opening.mapsheetSubQuad = "9";
    assertThat(opening()).containsExactly("45: Value:  91", "46: Value: p", "187: Value: 5", "188: Value: 9");
  }

  @Test
  void previousStandRulesForANonViewableCategoryOnInsert() {
    s.opening.actionCode = "I";
    s.opening.openCategoryCode = "FTML";
    db.objects.put(XmlOpeningValidator.CATEGORY_VIEWABLE, 0);
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of());
    assertThat(opening()).containsExactly("279: Not submitted: Stand Type", "279: Not submitted: First Species",
        "51: Value: ", "52: Value: ", "53: Value: ", "279: Not submitted: Site Index");
  }

  @Test
  void previousStandCodesMustBeValid() {
    s.opening.openCategoryCode = "FTML";
    db.objects.put(XmlOpeningValidator.CATEGORY_VIEWABLE, 0);
    s.opening.prevStockingStatusCode = "XX";
    s.opening.prevTreeSpp1Code = "S1";
    s.opening.prevTreeSpp2Code = "S2";
    s.opening.prevAgeClassCode = "9";
    s.opening.prevHeightClassCode = "8";
    s.opening.prevStockingClassCode = "7";
    s.opening.prevSiteIndexSourceCode = "Q";
    s.opening.prevSiteIndex = new BigDecimal("18");
    invalid("STOCKING_STATUS_CODE", "XX");
    invalid("TREE_SPECIES_CODE", "S1", "S2");
    invalid("AGE_CLASS_CODE", "9");
    invalid("HEIGHT_CLASS_CODE", "8");
    invalid("STOCKING_CLASS_CODE", "7");
    invalid("SITE_INDEX_SOURCE_CODE", "Q");
    assertThat(opening()).containsExactly("48: Value: XX", "49: Value: S1", "50: Value: S2", "51: Value: 9",
        "52: Value: 8", "53: Value: 7", "54: Value: Q");
  }

  @Test
  void siteIndexAndSourceGoTogether() {
    s.opening.openCategoryCode = "FTML";
    db.objects.put(XmlOpeningValidator.CATEGORY_VIEWABLE, 0);
    s.opening.prevSiteIndex = new BigDecimal("18");
    assertThat(opening()).containsExactly("55: Value: 18");
    w.messages().clear();
    s.opening.prevSiteIndex = null;
    s.opening.prevSiteIndexSourceCode = "A";
    assertThat(opening()).containsExactly("56: Value: A");
  }

  @Test
  void viewableCategorySkipsThePreviousStand() {
    s.opening.actionCode = "I";
    s.opening.openCategoryCode = "P87";
    db.objects.put(XmlOpeningValidator.CATEGORY_VIEWABLE, 1);
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of());
    assertThat(opening()).isEmpty();
  }

  @Test
  void o20SitePlanCategoryInsertNeedsTenure() {
    s.opening.actionCode = "I";
    s.opening.openCategoryCode = "FTFSM";
    db.objects.put(XmlOpeningValidator.CATEGORY_VIEWABLE, 1);
    db.objects.put(XmlOpeningValidator.SITE_PLAN_CATEGORY, 1);
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of());
    assertThat(opening()).containsExactly("181: Value: FTFSM");
  }

  @Test
  void o21GrossAreaTolerance() {
    s.opening.openingGrossArea = new BigDecimal("1250.5");
    db.objects.put(String.format(XmlOpeningValidator.EXHIBIT_A, ""), new BigDecimal("1000"));
    assertThat(opening()).containsExactly("251: Value: Opening Gross Area 1250.5 Exhibit A Area: 1000");
    assertThat(XmlOpeningValidator.grossAreaInTolerance(new BigDecimal("999"), new BigDecimal("1"))).isTrue();
    assertThat(XmlOpeningValidator.grossAreaInTolerance(new BigDecimal("1249"), new BigDecimal("1000"))).isTrue();
    assertThat(XmlOpeningValidator.grossAreaInTolerance(new BigDecimal("5000"), null)).isTrue();
    assertThat(XmlOpeningValidator.grossAreaInTolerance(null, BigDecimal.ONE)).isTrue();
  }

  @Test
  void exhibitAUnionsTheSubmittedTenure() {
    s.tenures.add(tenure("A1", " ", "TM", "B1", "Y"));
    v.exhibitA(ID, s.tenures);
    XmlOpeningJdbc.Call c = db.calls.get(db.calls.size() - 1);
    assertThat(c.sql()).contains("UNION SELECT :f0, :c0, :b0 FROM dual");
    assertThat(c.params()).containsEntry("f0", "A1").containsEntry("c0", " ").containsEntry("b0", "B1");
  }

  // ------------------------------------------------------------------ D.4

  @Test
  void t1SitePlanCategoryTenureNeedsABlock() {
    s.opening.openCategoryCode = "FTFSM";
    db.objects.put(XmlOpeningValidator.CATEGORY_VIEWABLE, 1);
    db.objects.put(XmlOpeningValidator.SITE_PLAN_CATEGORY, 1);
    s.tenures.add(tenure("A1", " ", "TM", null, "Y"));
    assertThat(opening()).containsExactly("58: Value: FTFSM");
  }

  @Test
  void t4NoDerivableLicenceIs61() {
    s.opening.openCategoryCode = "FTFSM";
    db.objects.put(XmlOpeningValidator.CATEGORY_VIEWABLE, 1);
    db.objects.put(XmlOpeningValidator.SITE_PLAN_CATEGORY, 1);
    s.tenures.add(tenure(null, " ", null, "B1", "Y"));
    assertThat(opening()).containsExactly("61: Value: FTFSM");
  }

  @Test
  void validateOpeningExceptionQuotesTheLastErrorNumber() {
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of("DFT"));
    s.opening.mapsheetGrid = " 92";
    s.opening.mapsheetLetter = "P";
    s.opening.mapsheetSquare = "039";
    s.opening.mapsheetQuad = "0";
    s.opening.mapsheetSubQuad = "0";
    s.opening.openingNumber = "  12";
    db.failures.put(XmlOpeningValidator.OPENING_BY_MAPSHEET,
        new DataIntegrityViolationException("x", new SQLException("ORA-01722: invalid number", "42000", 1722)));
    assertThat(opening()).containsExactly("43: Value: DFT", "An -1722,ORA-01722: invalid number error has occurred"
        + " in RESULTS_OPENING_VALIDATION.VALIDATE_OPENING package/procedure at error number 43");
  }

  // ------------------------------------------------------------------ D.5

  private void amalg(long id, String status, long district, String primary) {
    s.amalgs.add(new AmalgTemp(id, "F" + id, " ", "B" + id, primary, XmlOpeningFixtures.SUBMITTER, 1L));
    db.answers.put(XmlOpeningValidator.AMALG_OPENING, p -> List.of(row("OPENING_STATUS_CODE",
        ((Long) p.get("id")) == 31L ? "FG" : "APP", "ADMIN_DISTRICT_NO", ((Long) p.get("id")) == 32L ? 2L : 1L)));
  }

  @Test
  void amalgRules() {
    s.opening.actionCode = "O";
    amalg(30, "APP", 1, "Y");
    amalg(31, "FG", 1, "Y");
    amalg(32, "APP", 2, "N");
    v.validateAmalg(w, s);
    assertThat(rendered(w)).containsExactly(
        "228: Value: Opening ID 31 Licence/CP/Block F31/ /B31",
        "231: Value: Opening ID 32 Licence/CP/Block F32/ /B32",
        "242: Value: Submitted Primary Openings=2");
  }

  @Test
  void amalgNeedsTwoOpeningsAndUpdateAuthority() {
    s.opening.actionCode = "O";
    amalg(30, "APP", 1, "Y");
    s.amalgs.add(new AmalgTemp(null, "X", " ", "Y", "N", XmlOpeningFixtures.SUBMITTER, null)); // not found: dropped
    when(access.updateFacts(anyLong(), any())).thenReturn(new OpeningAccessRules.UpdateFacts(1L, false, false, null,
        false));
    v.validateAmalg(w, s);
    assertThat(rendered(w)).containsExactly("227: Value: Opening ID 30 Licence/CP/Block F30/ /B30",
        "230: Value: Submitted Openings=1");
  }

  @Test
  void amalgRowsWithAnotherActionAre229OnceAndDuplicatesAre243() {
    s.opening.actionCode = "I";
    amalg(30, "APP", 1, "N");
    amalg(30, "APP", 1, "N");
    v.validateAmalg(w, s);
    assertThat(rendered(w)).containsExactly("229: Value: Action I");
    w.messages().clear();
    s.opening.actionCode = "O";
    s.amalgs.add(new AmalgTemp(33L, "F33", " ", "B33", "Y", XmlOpeningFixtures.SUBMITTER, 1L));
    v.validateAmalg(w, s);
    assertThat(rendered(w)).containsExactly("243: Value: Amalg Licence/CP/Block: F30/ /B30");
  }

  @Test
  void anAmalgExceptionEndsOpeningValidation() {
    s.opening.actionCode = "O";
    amalg(30, "APP", 1, "Y");
    db.answers.remove(XmlOpeningValidator.AMALG_OPENING);
    db.failures.put(XmlOpeningValidator.AMALG_OPENING,
        new DataIntegrityViolationException("x", new SQLException("ORA-00942: table or view does not exist", "42000", 942)));
    db.scalars.put(XmlOpeningValidator.OPENING_STATUS, List.of());
    assertThat(v.validate(w, s)).isFalse();
    assertThat(rendered(w)).last().isEqualTo("An -942,ORA-00942: table or view does not exist error has occurred in"
        + " RESULTS_OPENING_VALIDATION.OPENING_VALIDATION package/procedure.");
    assertThat(db.callsOf(XmlOpeningValidator.TENURE_USED)).isEmpty();
  }

  // ------------------------------------------------------------------ D.6

  @Test
  void n1TenureWithAnAmalgamationIs244Once() {
    s.opening.actionCode = "O";
    s.tenures.add(tenure("A1", " ", "TM", "B1", "Y"));
    s.tenures.add(tenure("A2", " ", "TM", "B2", "N"));
    v.validateTenure(w, s);
    assertThat(rendered(w)).containsExactly("244:");
  }

  @Test
  void tenureExistenceRules() {
    s.tenures.add(tenure("BAD", " ", null, "B1", "Y"));
    db.objects.put(XmlOpeningValidator.ADMIN_BY_LICENCE, 0);
    v.validateTenure(w, s);
    assertThat(rendered(w)).containsExactly("64: Value: BAD",
        "67: Value: Licence No. BAD Cutting Permit   Cut Block B1",
        "68: Value: Licence No. BAD Cutting Permit   Cut Block B1");
  }

  @Test
  void n2FoundLicenceIsNotResetSoALaterBadOneIsMissed() {
    db.answers.put(XmlOpeningValidator.LICENCE_EXISTS, p -> "GOOD".equals(p.get("licence")) ? List.of("GOOD") : List.of());
    db.objects.put(XmlOpeningValidator.BLOCK_BY_ALL, 1);
    db.objects.put(XmlOpeningValidator.ADMIN_BY_ALL, 1);
    s.tenures.add(tenure("GOOD", " ", null, "B1", "Y"));
    s.tenures.add(tenure("BAD", " ", null, "B2", "N"));
    v.validateTenure(w, s);
    assertThat(rendered(w)).isEmpty();
  }

  @Test
  void n3AndN4MarkLookups() {
    db.scalars.put(XmlOpeningValidator.LICENCE_EXISTS, List.of("A1"));
    db.scalars.put(XmlOpeningValidator.CBOA_MARKS, java.util.Arrays.asList("M1", null));
    db.objects.put(XmlOpeningValidator.ADMIN_BY_ALL, 1);
    db.objects.put(XmlOpeningValidator.BLOCK_BY_ALL, 1);
    s.tenures.add(tenure("A1", " ", "TM", "B1", "Y"));
    v.validateTenure(w, s);
    assertThat(rendered(w)).containsExactly("65: Value: Licence No. A1 Cutting Permit ");
    w.messages().clear();
    db.scalars.put(XmlOpeningValidator.CBOA_MARKS, List.of("M1"));
    db.scalars.put(XmlOpeningValidator.MARK_DISTRICTS, List.of(9L));
    v.validateTenure(w, s);
    assertThat(rendered(w)).containsExactly("66: Value: M1");
  }

  @Test
  void n7TenureOfAnotherOpeningIs13AndN8DuplicatesAre309() {
    db.scalars.put(XmlOpeningValidator.LICENCE_EXISTS, List.of("A1"));
    db.objects.put(XmlOpeningValidator.BLOCK_BY_ALL, 1);
    db.objects.put(XmlOpeningValidator.ADMIN_BY_ALL, 1);
    db.objects.put(XmlOpeningValidator.TENURE_USED, 1);
    s.tenures.add(tenure("A1", " ", "TM", "B1", "Y"));
    s.tenures.add(tenure("A1", " ", "TM", "B1", "Y"));
    v.validateTenure(w, s);
    assertThat(rendered(w)).containsExactly("13: Value: Licence No. A1 Cutting Permit   Cut Block B1",
        "13: Value: Licence No. A1 Cutting Permit   Cut Block B1", "309:");
  }

  @Test
  void n9N10PrimeLicences() {
    db.scalars.put(XmlOpeningValidator.LICENCE_EXISTS, List.of("A1"));
    db.objects.put(XmlOpeningValidator.BLOCK_BY_ALL, 1);
    db.objects.put(XmlOpeningValidator.ADMIN_BY_ALL, 1);
    s.tenures.add(tenure("A1", " ", "TM", "B1", "Y"));
    db.rows.put(XmlOpeningValidator.CBOA_OF_OPENING, List.of(row("FOREST_FILE_ID", "A2", "CUTTING_PERMIT_ID", " ",
        "CUT_BLOCK_ID", "B2", "OPENING_PRIME_LICENCE_IND", "Y")));
    v.validateTenure(w, s);
    assertThat(rendered(w)).containsExactly("69:");

    w.messages().clear();
    s.tenures.clear();
    db.rows.put(XmlOpeningValidator.CBOA_OF_OPENING, List.of(row("FOREST_FILE_ID", "A2", "CUTTING_PERMIT_ID", " ",
        "CUT_BLOCK_ID", "B2", "OPENING_PRIME_LICENCE_IND", "N")));
    v.validateTenure(w, s);
    assertThat(rendered(w)).as("an update without tenure and no existing prime").containsExactly("70:");

    // The submitted indicator replaces the existing one for the same tenure.
    w.messages().clear();
    s.tenures.add(tenure("A2", " ", "TM", "B2", "Y"));
    v.validateTenure(w, s);
    assertThat(rendered(w)).isEmpty();
  }

  @Test
  void validationMessagesAreTheValidationKind() {
    s.opening.actionCode = "O";
    s.tenures.add(tenure("A1", " ", "TM", "B1", "Y"));
    v.validateTenure(w, s);
    assertThat(w.messages().get(0).kind()).isEqualTo(XmlMessage.Kind.VALIDATION);
  }
}
