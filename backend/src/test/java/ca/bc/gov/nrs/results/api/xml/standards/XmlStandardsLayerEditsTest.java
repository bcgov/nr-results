package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.layer;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.spp;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.texts;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsState.LayerRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** RESULTS_STOCKING_LAYER(_AMD) / _LAYER_SPECIES / _LAYER_SPP_AMD.validate_submission. */
class XmlStandardsLayerEditsTest {

  private static final LocalDate APPROVED = LocalDate.of(2020, 1, 1);

  private final XmlStandardsDao dao = mock(XmlStandardsDao.class);
  private final XmlStandardsLayerEdits edits = new XmlStandardsLayerEdits(dao);
  private final XmlStandardsState s = new XmlStandardsState();

  @BeforeEach
  void setUp() {
    when(dao.isStockingLayerCode(any())).thenAnswer(i -> java.util.Arrays.asList("I", "1", "2", "3", "4", "S").contains(
        i.<String>getArgument(0)));
    when(dao.isTreeSizeUnitCode(any())).thenAnswer(i -> "PCT".equals(i.getArgument(0)));
    when(dao.isSilvTreeSpecies(any())).thenAnswer(i -> java.util.Arrays.asList("FDC", "CW", "HW").contains(i.<String>getArgument(0)));
  }

  private List<String> run(boolean amendment, LocalDate approved) {
    return texts(edits.validateLayers(s, OPENING, 1L, approved, amendment));
  }

  @Test
  void invalidCodeSkipsTheDuplicateAndMixChecks() {
    s.layers.add(layer(1L, "a", "X", 9L));
    s.layers.add(layer(1L, "a", null, 10L));
    assertThat(run(false, APPROVED)).containsExactly("218| SU: A Layer: X", "218| SU: A Layer: ");
  }

  @Test
  void duplicatesAndMixRepeatPerLayer() {
    s.layers.add(layer(1L, "A", "I", 9L));
    s.layers.add(layer(1L, "A", "I", 10L));
    s.layers.add(layer(1L, "A", "1", 11L));
    s.layers.add(layer(1L, "A", "S", 12L));
    s.layers.add(layer(1L, "A", "S", 13L));
    assertThat(run(false, APPROVED)).containsExactly("222| SU: A Layer: I", "223| SU: A Layer: 1",
        "223| SU: A Layer: S", "223| SU: A Layer: S");
  }

  @Test
  void heightRelativeToCompetitionAndSpacing() {
    LayerRow l = new LayerRow(OPENING, "A", "I", 9L, 1L, null, null, null, null, new BigDecimal("3"), null,
        new BigDecimal("2"), null, new BigDecimal("150"), null, 1L);
    s.layers.add(l);
    s.layers.add(new LayerRow(OPENING, "A", "1", 10L, 1L, null, null, null, null, null, null, null, null, null,
        "XYZ", 1L));
    assertThat(run(false, APPROVED)).containsExactly(
        "219| SU: A Layer: I Height Relative to Comp 150 Height Relative to Comp Code ",
        "221| SU: A Layer: I Max Post Spacing 2",
        "223| SU: A Layer: 1",
        "219| SU: A Layer: 1 Height Relative to Comp  Height Relative to Comp Code XYZ",
        "220| SU: A Layer: 1 Height Relative to Comp Code XYZ");
  }

  @Test
  void speciesRulesInPreferredThenCodeOrder() {
    s.layers.add(layer(1L, "A", "4", 9L));
    s.species.add(spp(1L, "A", "4", 9L, "HW", "N", "1"));
    s.species.add(spp(1L, "A", "4", 9L, "FDC", "Y", "1.5"));
    s.species.add(spp(1L, "A", "4", 9L, "FDC", "N", "2"));
    s.species.add(spp(1L, "A", "4", 9L, "CW", "Y", null));
    s.species.add(spp(1L, "A", "4", 9L, "CW", "Y", "0"));
    s.species.add(spp(1L, "A", "4", 9L, "ZZ", "N", "1"));
    assertThat(run(false, APPROVED)).containsExactly(
        "214|Value: Standard A Preferred Species CW",
        "259|Value: Standard A Preferred Species CW Min. Height N/A",
        "214|Value: Standard A Preferred Species CW",
        "259|Value: Standard A Preferred Species CW Min. Height 0",
        "216|Value: Standard A Preferred Species FDC",
        "217|Value: Standard A Acceptable Species FDC",
        "154|Value: Standard A Acceptable Species ZZ");
  }

  @Test
  void minHeightDateTestDiffersForAmendments() {
    s.layers.add(layer(1L, "A", "I", 9L));
    s.species.add(spp(1L, "A", "I", 9L, "FDC", "Y", null));
    assertThat(run(false, LocalDate.of(1994, 4, 1)))
        .containsExactly("260|Value: Standard A Preferred Species FDC Min. Height N/A");
    assertThat(run(true, LocalDate.of(1994, 4, 1))).isEmpty();
    assertThat(run(false, null)).isEmpty();
  }

  @Test
  void otherSusAndOpeningsAreIgnored() {
    s.layers.add(layer(2L, "B", "X", 9L));
    assertThat(run(false, APPROVED)).isEmpty();
  }
}
