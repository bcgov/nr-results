package ca.bc.gov.nrs.results.api.xml.activity;

import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.GEOM;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.d;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.item;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.texts;
import static ca.bc.gov.nrs.results.api.xml.activity.XmlActivityFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.AmendmentCopy;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.FcContext;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcCoreDao;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcProcessor;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** The area wiring: gating, ESF forest cover context, VALIDATE_MILESTONE after the forest cover rules, flags. */
class XmlActivityAreaImplTest {

  private final XmlActivityAccumulator accumulator = mock(XmlActivityAccumulator.class);
  private final XmlForestCoverAccumulator fcAccumulator = mock(XmlForestCoverAccumulator.class);
  private final XmlActivityValidator validator = mock(XmlActivityValidator.class);
  private final XmlForestCoverMilestoneValidator milestones = mock(XmlForestCoverMilestoneValidator.class);
  private final XmlActivityProcessor processor = mock(XmlActivityProcessor.class);
  private final XmlActivityDao dao = mock(XmlActivityDao.class);
  private final FcCoreDao fcDao = mock(FcCoreDao.class);
  private final FcProcessor fcProcessor = mock(FcProcessor.class);
  private final AmendmentCopy amendmentCopy = mock(AmendmentCopy.class);
  private final XmlGeometryReader reader = mock(XmlGeometryReader.class);
  private final XmlActivityAreaImpl area = new XmlActivityAreaImpl(accumulator, fcAccumulator, validator, milestones,
      processor, dao, fcDao, fcProcessor, amendmentCopy, reader);

  @BeforeEach
  void setUp() {
    when(fcDao.today()).thenReturn(LocalDate.of(2026, 11, 30));
    when(fcDao.codeEffective(any(), anyString())).thenReturn(true);
    when(fcDao.statusTypeXref(anyString(), anyString())).thenReturn(true);
    when(fcDao.openingCategory(anyLong())).thenReturn(Optional.empty());
    when(fcDao.ssuIds(anyLong(), anyString())).thenReturn(List.of());
    when(milestones.validate(any(), any(), any(), any())).thenReturn(List.of());
  }

  private static final String DEFINITION = "<rst:definedBy><rst:OpeningDefinition><rst:openingGrossArea>8"
      + "</rst:openingGrossArea><rst:openingCategoryCode>FTML</rst:openingCategoryCode><rst:actionCode>U"
      + "</rst:actionCode></rst:OpeningDefinition></rst:definedBy>";
  private static final String POLYGON = item("<rst:ForestCoverPolygon><rst:licenseeID>1</rst:licenseeID>"
      + "</rst:ForestCoverPolygon>");

  @Test
  void accumulateOrder() {
    XmlOpeningWork w = work("");
    area.accumulateDisturbances(w);
    area.accumulateActivitiesAndPolygons(w);
    InOrder o = inOrder(accumulator, fcAccumulator);
    o.verify(accumulator).disturbances(eq(w), any());
    o.verify(accumulator).activities(eq(w), any());
    o.verify(fcAccumulator).polygons(eq(w), any());
  }

  @Test
  void forestCoverValidationOnlyWithPolygons() {
    XmlOpeningWork w = work("");
    area.validateForestCover(w);
    verify(milestones, never()).validate(any(), any(), any(), any());
  }

  @Test
  void forestCoverValidationRunsTheSharedRulesThenTheMilestones() {
    XmlOpeningWork w = work(DEFINITION + POLYGON + item("<rst:MilestoneDeclaration><rst:standardsUnitID>a"
        + "</rst:standardsUnitID><rst:milestoneType>fg</rst:milestoneType><rst:declarationDate>2026-01-01"
        + "</rst:declarationDate></rst:MilestoneDeclaration>"));
    w.actionCode = "U";
    w.existingOpeningStatusCode = "APP";
    // no polygon accumulated (as if the accumulate failed): VALIDATE_FOREST_COVER finds no rows
    when(milestones.validate(any(), any(), eq("APP"), eq("U")))
        .thenReturn(List.of(ca.bc.gov.nrs.results.api.opening.forestcover.FcError.of(238, " Value: x")));
    area.validateForestCover(w);
    ArgumentCaptor<List<XmlActivityRows.MilestoneRow>> rows = ArgumentCaptor.forClass(List.class);
    verify(milestones).validate(rows.capture(), eq(w.ssuIdsByLabel), eq("APP"), eq("U"));
    assertThat(rows.getValue().get(0).standardsUnitId()).isEqualTo("A");
    assertThat(rows.getValue().get(0).silvMilestoneTypeCode()).isEqualTo("FG");
    assertThat(texts(w.messages())).containsExactly("238| Value: x");
  }

  @Test
  void forestCoverContextHasTheOpeningTempRowAndTheGrossAreaFallsBackToTheOpeningGeometry() {
    XmlOpeningWork w = work(DEFINITION);
    w.actionCode = "U";
    w.openCategoryCode = null;
    FcContext ctx = area.forestCoverContext(w, true);
    assertThat(ctx.submittedOpeningRow()).isTrue();
    assertThat(ctx.submittedOpeningGrossArea()).isEqualByComparingTo("8");
    assertThat(ctx.resultsSubmissionId()).isEqualTo(XmlActivityFixtures.SUBMISSION);
    assertThat(ctx.submissionDate()).isEqualTo(LocalDate.of(2026, 11, 2));
    assertThat(ctx.openingActionCode()).isEqualTo("U");

    XmlOpeningWork noArea = work("<rst:definedBy><rst:OpeningDefinition><rst:extentOf/><rst:actionCode>U"
        + "</rst:actionCode></rst:OpeningDefinition></rst:definedBy>");
    when(reader.read(any(), eq("Opening"), any())).thenReturn(Optional.of(GEOM));
    when(dao.featureArea1(GEOM)).thenReturn(d("6.5"));
    assertThat(area.forestCoverContext(noArea, true).submittedOpeningGrossArea()).isEqualByComparingTo("6.5");
    assertThat(noArea.messages()).isEmpty(); // the scratch read keeps the opening's GML messages out

    FcContext none = area.forestCoverContext(work(POLYGON), true);
    assertThat(none.submittedOpeningRow()).isFalse();
    assertThat(none.openingActionCode()).isNull();
  }

  @Test
  void activityValidationOnlyWithActivitiesOrDisturbances() {
    area.validateActivities(work(POLYGON));
    verify(validator, never()).validate(any(), any(), any());
    XmlOpeningWork w = work(DEFINITION + item("<rst:Disturbance><rst:actionCode>I</rst:actionCode></rst:Disturbance>"));
    w.openCategoryCode = "FTML";
    when(validator.validate(any(), any(), any())).thenReturn(List.of());
    area.validateActivities(w);
    ArgumentCaptor<XmlActivityValidator.Context> ctx = ArgumentCaptor.forClass(XmlActivityValidator.Context.class);
    verify(validator).validate(any(), any(), ctx.capture());
    assertThat(ctx.getValue().definitionPresent()).isTrue();
    assertThat(ctx.getValue().submittedCategory()).isEqualTo("FTML");
    assertThat(ctx.getValue().submittedGrossArea()).isEqualByComparingTo("8");
    assertThat(ctx.getValue().submissionOrgUnitNo()).isEqualTo(1801L);
  }

  @Test
  void processStepsNeedAnAccumulatedOpening() {
    XmlOpeningWork empty = work("");
    area.processDisturbances(empty);
    area.processSilviculture(empty);
    area.processForestCover(empty);
    verify(processor, never()).processDisturbances(any(), any(), any());
    verify(fcProcessor, never()).process(any());
    assertThat(empty.openingUpdateInd).isFalse();
  }

  @Test
  void processSetsTheOpeningUpdateFlagAndRecalcsStandards() {
    XmlOpeningWork w = work(DEFINITION);
    area.processDisturbances(w);
    area.processSilviculture(w);
    area.processForestCover(w);
    InOrder o = inOrder(processor, fcProcessor, amendmentCopy);
    o.verify(processor).processDisturbances(eq(w), any(), any());
    o.verify(processor).processSilviculture(eq(w), any(), any(), any());
    o.verify(fcProcessor).process(any(FcAccumulation.class));
    o.verify(amendmentCopy).recalcStandardsFromGeom(OPENING);
    assertThat(w.openingUpdateInd).isTrue();
    assertThat(w.processedForestCover).isFalse(); // no polygon
  }

  @Test
  void forestCoverFlagAndTheLandStatusError() {
    XmlOpeningWork w = work(DEFINITION + POLYGON);
    XmlActivityState s = XmlActivityAreaImpl.state(w);
    s.polygons.add(new FcAccumulation.PolygonRow(0, OPENING, 900, null, null, "1", d("5"), null, null, null, null,
        null, null, null, "NP", "UNN", 777L, "U", null, FcAccumulation.GeometrySource.NONE, null, null, false));
    doThrow(new BusinessRuleException(RuleViolation.error("results.web.usr.database.record.modified",
        "RESULTS_LAND_STATUS", "UPDATE_LAND_STATUS", "OPENING_LAND_STATUS"))).when(fcProcessor).process(any());
    area.processForestCover(w);
    assertThat(w.processedForestCover).isTrue();
    assertThat(texts(w.messages())).containsExactly("K|results.web.usr.database.record.modified:RESULTS_LAND_STATUS,"
        + "UPDATE_LAND_STATUS,OPENING_LAND_STATUS;|Called Package RESULTS_PROCESS_XML.PROCESS_FOREST_COVER.");
  }

  @Test
  void spatialOnlyForestCoverDoesNotSetTheFlag() {
    XmlOpeningWork w = work(DEFINITION + POLYGON);
    XmlActivityState s = XmlActivityAreaImpl.state(w);
    s.polygons.add(new FcAccumulation.PolygonRow(0, OPENING, 900, null, null, "1", null, null, null, null, null,
        null, null, null, null, null, 777L, "U", null, FcAccumulation.GeometrySource.SUBMITTED, null, d("2"), false));
    when(fcDao.existingPolygonCount(OPENING, "1")).thenReturn(1L);
    area.processForestCover(w);
    assertThat(w.processedForestCover).isFalse();
    verify(fcProcessor).process(any());
  }

  @Test
  void writesUseTheSubmitterAsTheUser() {
    assertThat(XmlActivityAreaImpl.user(work("")).userId()).isEqualTo(XmlActivityFixtures.USER);
  }
}
