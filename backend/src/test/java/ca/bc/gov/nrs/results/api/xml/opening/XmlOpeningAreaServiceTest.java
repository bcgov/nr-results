package ca.bc.gov.nrs.results.api.xml.opening;

import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.definition;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.tenure;
import static ca.bc.gov.nrs.results.api.xml.opening.XmlOpeningFixtures.work;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryReader;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlGeometryValue;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlMessage;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlOpeningWork;
import ca.bc.gov.nrs.results.api.xml.pipeline.XmlStandardsArea;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/** The area's legacy call order: accumulation stops, OPENING_VALIDATION order, process_opening -> process_standards. */
class XmlOpeningAreaServiceTest {

  private XmlOpeningResolver resolver;
  private XmlOpeningAccumulator accumulator;
  private XmlOpeningMapsheet mapsheet;
  private XmlOpeningValidator validator;
  private XmlOpeningWriter writer;
  private XmlGeometryReader geometry;
  private XmlStandardsArea standards;
  private XmlOpeningAreaService area;

  @BeforeEach
  void setUp() {
    resolver = mock(XmlOpeningResolver.class);
    accumulator = mock(XmlOpeningAccumulator.class);
    mapsheet = mock(XmlOpeningMapsheet.class);
    validator = mock(XmlOpeningValidator.class);
    writer = mock(XmlOpeningWriter.class);
    geometry = mock(XmlGeometryReader.class);
    standards = mock(XmlStandardsArea.class);
    area = new XmlOpeningAreaService(resolver, accumulator, mapsheet, validator, writer, geometry, standards);
    when(geometry.read(any(), any(), any())).thenReturn(Optional.empty());
    when(accumulator.accumulateOpening(any(), any())).thenReturn(true);
    when(accumulator.accumulateTenure(any(), any(), any())).thenReturn(true);
    when(accumulator.accumulateAmalg(any(), any(), any())).thenReturn(true);
  }

  private XmlOpeningWork resolved(String body) {
    XmlOpeningWork w = work(body);
    area.resolve(w);
    return w;
  }

  @Test
  void accumulationReadsTheOpeningGeometryThenStopsAtTheFirstFailingTenure() {
    XmlOpeningWork w = resolved(definition("<rst:actionCode>I</rst:actionCode>" + tenure("A", null, "1", true)
        + tenure("B", null, "2", false) + tenure("C", null, "3", false)));
    XmlGeometryValue g = new XmlGeometryValue("POINT (1 1)", 1000003005);
    when(geometry.read(any(), eq("Opening"), eq(w))).thenReturn(Optional.of(g));
    when(accumulator.accumulateTenure(any(), any(), any())).thenReturn(true, false);
    area.accumulateOpeningAndTenure(w);
    assertThat(XmlOpeningState.of(w).geometry).isEqualTo(g);
    verify(accumulator, times(2)).accumulateTenure(any(), any(), any());
  }

  @Test
  void aGeometryMessageStopsTheAccumulationButEarlierMessagesDoNot() {
    XmlOpeningWork w = resolved(definition("<rst:actionCode>I</rst:actionCode>"));
    w.add(XmlMessage.literal(XmlMessage.Kind.GML, "earlier GML error (validation-only keeps going)"));
    area.accumulateOpeningAndTenure(w);
    verify(accumulator).accumulateOpening(any(), any());

    XmlOpeningWork v = resolved(definition("<rst:actionCode>I</rst:actionCode>"));
    doAnswer(inv -> {
      v.add(XmlMessage.literal(XmlMessage.Kind.VALIDATION, "Opening geometry is invalid"));
      return Optional.empty();
    }).when(geometry).read(any(), any(), eq(v));
    area.accumulateOpeningAndTenure(v);
    verify(accumulator, times(1)).accumulateOpening(any(), any());
  }

  @Test
  void noOpeningDefinitionAccumulatesNothing() {
    XmlOpeningWork w = resolved("<rst:openingID>5</rst:openingID>");
    area.accumulateOpeningAndTenure(w);
    area.accumulateAmalgamationAndMapsheet(w);
    verify(accumulator, never()).accumulateOpening(any(), any());
    verify(mapsheet, never()).handle(any(), any());
    assertThat(w.openingSpatialOnly).isFalse();
  }

  @Test
  void amalgamationCandidatesThenTheMapsheet() {
    XmlOpeningWork w = resolved(definition("<rst:actionCode>O</rst:actionCode><rst:openingAmalgamationList>"
        + "<rst:OpeningAmalgamationCandidate><rst:openingID>1</rst:openingID><rst:primaryOpeningIndicator>true"
        + "</rst:primaryOpeningIndicator></rst:OpeningAmalgamationCandidate></rst:openingAmalgamationList>"));
    area.accumulateAmalgamationAndMapsheet(w);
    InOrder o = inOrder(accumulator, mapsheet);
    o.verify(accumulator).accumulateAmalg(any(), any(), any());
    o.verify(mapsheet).handle(any(), any());
  }

  @Test
  void openingValidationThenStandardsUnlessItEndedEarly() {
    XmlOpeningWork w = resolved(definition("<rst:actionCode>U</rst:actionCode>"));
    when(validator.validate(any(), any())).thenReturn(true);
    area.validate(w);
    InOrder o = inOrder(validator, standards);
    o.verify(validator).validate(eq(w), any());
    o.verify(standards).validate(w);

    when(validator.validate(any(), any())).thenReturn(false);
    area.validate(w);
    verify(standards, times(1)).validate(w);
  }

  @Test
  void processOpeningPostsTheStandardsInsideTheOpeningLoop() {
    XmlOpeningWork w = resolved(definition("<rst:actionCode>I</rst:actionCode>"));
    when(writer.preamble(any(), any())).thenReturn(true);
    doAnswer(inv -> {
      ((Runnable) inv.getArgument(2)).run();
      return null;
    }).when(writer).processOpening(any(), any(), any());
    area.processOpening(w);
    InOrder o = inOrder(writer, standards);
    o.verify(writer).preamble(eq(w), any());
    o.verify(writer).processOpening(eq(w), any(), any());
    o.verify(standards).processStandards(w);
  }

  @Test
  void stepSixStepsRunOnlyAfterASuccessfulPreamble() {
    XmlOpeningWork w = resolved(definition("<rst:actionCode>I</rst:actionCode>"));
    area.deriveOpeningGeometry(w);
    area.processCutBlocksAndMilestoneDates(w);
    area.processAmalgamation(w);
    verify(writer, never()).deriveOpeningGeometry(any(), any());
    verify(writer, never()).cutBlocksAndMilestoneDates(any(), any());
    verify(writer, never()).processAmalgamation(any(), any());

    XmlOpeningState.of(w).processOpeningId = 9;
    area.deriveOpeningGeometry(w);
    area.processCutBlocksAndMilestoneDates(w);
    area.processAmalgamation(w);
    area.finish(w);
    InOrder o = inOrder(writer);
    o.verify(writer).deriveOpeningGeometry(eq(w), any());
    o.verify(writer).cutBlocksAndMilestoneDates(eq(w), any());
    o.verify(writer).processAmalgamation(eq(w), any());
    o.verify(writer).finish(eq(w), any());

    XmlOpeningState.of(w).aborted = true;
    area.processAmalgamation(w);
    verify(writer, times(1)).processAmalgamation(any(), any());
  }
}
