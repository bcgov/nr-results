package ca.bc.gov.nrs.results.api.xml.opening;

import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.definition;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.rendered;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.state;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

/** RESULTS_XML_SUBMISSION.VALID_OPENING (§5): rules 1-7 with their error numbers, the ladder and the keys. */
class XmlOpeningResolverTest {

  private static final String TENURE_KEY = "<rst:tenureKey><rst:licenceNumber>a12345</rst:licenceNumber>"
      + "<rst:cuttingPermitID>1</rst:cuttingPermitID><rst:cutblock>b1</rst:cutblock></rst:tenureKey>";

  private XmlOpeningJdbc db;
  private XmlOpeningTombstone tombstone;
  private XmlOpeningResolver resolver;

  @BeforeEach
  void setUp() {
    db = new XmlOpeningJdbc();
    tombstone = mock(XmlOpeningTombstone.class);
    resolver = new XmlOpeningResolver(db.jdbc, tombstone);
    db.objects.put(XmlOpeningResolver.NEXT_OPENING_ID, 5000L);
  }

  private XmlOpeningWork run(String body, XmlOpeningTombstone.Result result) {
    when(tombstone.lookup(any(), any(), any())).thenReturn(result);
    XmlOpeningWork w = work(body);
    resolver.resolve(w, state(w));
    return w;
  }

  private static String action(String code) {
    return definition("<rst:openingCategoryCode>FTML</rst:openingCategoryCode><rst:actionCode>" + code
        + "</rst:actionCode>");
  }

  @Test
  void insertNotFoundGetsANewOpeningId() {
    XmlOpeningWork w = run(TENURE_KEY + action("I"),
        new XmlOpeningTombstone.Result(XmlOpeningTombstone.NOT_FOUND, null, null));
    assertThat(w.messages()).isEmpty();
    assertThat(w.openingId).isEqualTo(5000L);
    assertThat(w.existingOpeningStatusCode).isNull();
  }

  @Test
  void updateWithATombstoneErrorReportsItsNumber() {
    XmlOpeningWork w = run(TENURE_KEY + action("U"),
        new XmlOpeningTombstone.Result(XmlOpeningTombstone.NOT_FOUND, null, null));
    assertThat(rendered(w)).containsExactly("19:");
    assertThat(run(TENURE_KEY + action("U"), new XmlOpeningTombstone.Result(XmlOpeningTombstone.TOO_MANY, null,
        null)).messages().get(0).number()).isEqualTo(180);
    assertThat(run(TENURE_KEY + action("U"), new XmlOpeningTombstone.Result(XmlOpeningTombstone.WRONG_LICENSEE, null,
        null)).messages().get(0).number()).isEqualTo(179);
    assertThat(run(TENURE_KEY + action("U"), new XmlOpeningTombstone.Result(XmlOpeningTombstone.MINIMUM_CRITERIA,
        null, null)).messages().get(0).number()).isEqualTo(178);
  }

  @Test
  void retiredAndAmalgamatingOpeningsAreRefused() {
    db.scalars.put(XmlOpeningResolver.OPENING_STATUS, List.of("RET"));
    assertThat(rendered(run(TENURE_KEY + action("U"), new XmlOpeningTombstone.Result(null, 10L, XmlOpeningFixtures.DISTRICT))))
        .containsExactly("330:");
    db.scalars.put(XmlOpeningResolver.OPENING_STATUS, List.of("AMG"));
    assertThat(rendered(run(TENURE_KEY + action("U"), new XmlOpeningTombstone.Result(null, 10L, XmlOpeningFixtures.DISTRICT))))
        .containsExactly("331:");
  }

  @Test
  void insertOfAnExistingOpeningIs42() {
    db.scalars.put(XmlOpeningResolver.OPENING_STATUS, List.of("APP"));
    assertThat(rendered(run(TENURE_KEY + action("I"), new XmlOpeningTombstone.Result(null, 10L, XmlOpeningFixtures.DISTRICT))))
        .containsExactly("42:");
  }

  @Test
  void insertWithAnUnknownOpeningIdIs42BecauseTheIdIsNotCleared() {
    XmlOpeningWork w = run("<rst:openingID>999</rst:openingID>" + action("I"),
        new XmlOpeningTombstone.Result(XmlOpeningTombstone.NOT_FOUND, 999L, null));
    assertThat(rendered(w)).containsExactly("42:");
  }

  @Test
  void amalgamationLocatedByBlockGetsANewId() {
    db.scalars.put(XmlOpeningResolver.OPENING_STATUS, List.of("APP"));
    XmlOpeningWork w = run(TENURE_KEY + action("O"), new XmlOpeningTombstone.Result(null, 10L, XmlOpeningFixtures.DISTRICT));
    assertThat(w.messages()).isEmpty();
    assertThat(w.openingId).isEqualTo(5000L);
    assertThat(w.existingOpeningStatusCode).isNull();
  }

  @Test
  void updateFoundKeepsTheIdAndStatus() {
    db.scalars.put(XmlOpeningResolver.OPENING_STATUS, List.of("APP"));
    XmlOpeningWork w = run(TENURE_KEY + action("U"), new XmlOpeningTombstone.Result(null, 10L, XmlOpeningFixtures.DISTRICT));
    assertThat(w.messages()).isEmpty();
    assertThat(w.openingId).isEqualTo(10L);
    assertThat(w.existingOpeningStatusCode).isEqualTo("APP");
    assertThat(XmlOpeningState.of(w).openingExists).isTrue();
  }

  @Test
  void anotherDistrictIs245WithTheOrgCodes() {
    db.scalars.put(XmlOpeningResolver.OPENING_STATUS, List.of("APP"));
    db.answers.put(XmlOpeningResolver.ORG_UNIT_CODE, p -> List.of(((Long) p.get("no")) == 9L ? "DCK" : "DMH"));
    XmlOpeningWork w = run(TENURE_KEY + action("U"), new XmlOpeningTombstone.Result(null, 10L, 9L));
    assertThat(rendered(w)).containsExactly("245: Value: Opening Org: DCK Submitted Org: DMH");
  }

  @Test
  void planningStatusIs313AndProcessingContinues() {
    db.objects.put(XmlOpeningResolver.PLANNING_STATUS_CP, 1);
    XmlOpeningWork w = run(TENURE_KEY + action("I"),
        new XmlOpeningTombstone.Result(XmlOpeningTombstone.NOT_FOUND, null, null));
    assertThat(rendered(w)).containsExactly("313:");
    assertThat(db.callsOf(XmlOpeningResolver.PLANNING_STATUS_CP).get(0).params())
        .containsEntry("licence", "a12345").containsEntry("block", "b1"); // raw, case-sensitive
  }

  @Test
  void planningStatusWithoutCpUsesTheBlankPermitQuery() {
    run("<rst:tenureKey><rst:licenceNumber>A1</rst:licenceNumber><rst:cutblock>B</rst:cutblock></rst:tenureKey>"
        + action("I"), new XmlOpeningTombstone.Result(XmlOpeningTombstone.NOT_FOUND, null, null));
    assertThat(db.callsOf(XmlOpeningResolver.PLANNING_STATUS_NO_CP)).hasSize(1);
  }

  @Test
  void bothKeysShareOneCutBlockSo177CannotFireAndTheBlockIsDropped() {
    ArgumentCaptor<TombstoneKeys> keys = ArgumentCaptor.forClass(TombstoneKeys.class);
    when(tombstone.lookup(keys.capture(), any(), any()))
        .thenReturn(new XmlOpeningTombstone.Result(XmlOpeningTombstone.NOT_FOUND, null, null));
    XmlOpeningWork w = work("<rst:timberMarkKey><rst:timberMark>tm1</rst:timberMark><rst:cutblock>X</rst:cutblock>"
        + "</rst:timberMarkKey>" + TENURE_KEY + action("I"));
    resolver.resolve(w, state(w));
    assertThat(w.messages()).isEmpty();
    assertThat(keys.getValue().cutBlockId()).isEmpty();
    assertThat(keys.getValue().timberMark()).isEqualTo("TM1");
    assertThat(keys.getValue().forestFileId()).isEqualTo("A12345");
  }

  @Test
  void tombstoneKeysFollowValidOpening() {
    XmlOpeningInput.Keys k = new XmlOpeningInput.Keys(
        new XmlOpeningInput.NumberKey("092", "p", "39", "1", "2", "007"), null, null, "a1", null, "b", 77L);
    TombstoneKeys t = XmlOpeningResolver.tombstoneKeys(k, "00012345");
    assertThat(t.openingNumber1()).isEqualTo("092P"); // leading zero not stripped (kept)
    assertThat(t.openingNumber2()).isEqualTo("39");
    assertThat(t.openingNumber3()).isEqualTo("1.2");
    assertThat(t.openingNumber4()).isEqualTo("   7");
    assertThat(t.cuttingPermitId()).isEqualTo(" ");
    assertThat(t.cutBlockId()).isEqualTo("B");
    assertThat(t.openingId()).isEqualTo("77");
    assertThat(t.clientNumber()).isEqualTo("00012345");
    assertThat(t.orgUnitNo()).isEmpty();
  }

  @Test
  void anExceptionIsTheValidOpeningLiteral() {
    db.failures.put(XmlOpeningResolver.PLANNING_STATUS_CP,
        new DataIntegrityViolationException("x", new SQLException("ORA-00904: invalid identifier\n", "42000", 904)));
    XmlOpeningWork w = run(TENURE_KEY + action("I"),
        new XmlOpeningTombstone.Result(XmlOpeningTombstone.NOT_FOUND, null, null));
    assertThat(rendered(w)).containsExactly(
        "An -904,ORA-00904: invalid identifier error has occurred in RESULTS_XML_SUBMISSION.VALID_OPENING procedure");
  }

  @Test
  void tombstoneLookupMapsGetOutcomes() {
    var dao = mock(ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneDao.class);
    XmlOpeningTombstone t = new XmlOpeningTombstone(dao);
    TombstoneKeys none = new TombstoneKeys(null, "1", null, null, null, null, null, null, null, null, null, null, null);
    assertThat(t.lookup(none, "1", null).errorKey()).isEqualTo(XmlOpeningTombstone.MINIMUM_CRITERIA);

    TombstoneKeys byId = new TombstoneKeys(null, "1", null, null, null, null, null, "55", null, null, null, null, null);
    when(dao.find(any())).thenReturn(List.of());
    assertThat(t.lookup(byId, "1", null)).isEqualTo(new XmlOpeningTombstone.Result(XmlOpeningTombstone.NOT_FOUND, 55L, null));

    var row = new ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneDao.Row(1817L, "APP", "Approved", null, null,
        null, null, null, null, null, 55L, null, "A1", " ", "TM", "B", null, null, null, null);
    when(dao.find(any())).thenReturn(List.of(row, row));
    assertThat(t.lookup(byId, "1", null).errorKey()).isEqualTo(XmlOpeningTombstone.TOO_MANY);

    when(dao.find(any())).thenReturn(List.of(row));
    when(dao.firstTenure(55L)).thenReturn(new ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneDao.Tenure(
        "FTML", "B", " ", "A1"));
    when(dao.primeBlockClients(eq(55L), any())).thenReturn(List.of());
    when(dao.primeFileClientsA(55L)).thenReturn(List.of("2"));
    assertThat(t.lookup(byId, "1", null)).isEqualTo(new XmlOpeningTombstone.Result(XmlOpeningTombstone.WRONG_LICENSEE,
        null, null));
    when(dao.primeFileClientsA(55L)).thenReturn(List.of("1"));
    assertThat(t.lookup(byId, "1", null)).isEqualTo(new XmlOpeningTombstone.Result(null, 55L, 1817L));
    // A ministry user (default org unit, no client) sees everything.
    when(dao.primeFileClientsA(55L)).thenReturn(List.of("2"));
    assertThat(t.lookup(byId, null, 1817L).errorKey()).isNull();
  }
}
