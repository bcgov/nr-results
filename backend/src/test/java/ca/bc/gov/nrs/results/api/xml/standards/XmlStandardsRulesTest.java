package ca.bc.gov.nrs.results.api.xml.standards;

import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.OPENING;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.layer;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.spatialOnly;
import static ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsFixtures.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.xml.standards.XmlStandardsDao.ExistingSuRow;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** intention_is_update_only, true_action_code, is_site_plan(_amendment), standard_spatial_only. */
class XmlStandardsRulesTest {

  private final XmlStandardsDao dao = mock(XmlStandardsDao.class);
  private final XmlStandardsRules rules = new XmlStandardsRules(dao);
  private final XmlStandardsState s = new XmlStandardsState();

  @Test
  void trueActionCode() {
    when(dao.existingSus(OPENING)).thenReturn(List.of(new ExistingSuRow(1L, "A", null, null, 1L)));
    s.sus.add(spatialOnly(1L, "A"));
    assertThat(rules.trueActionCode(OPENING, "U", s)).isEqualTo("M");
    s.layers.add(layer(1L, "A", "I", 9L));
    assertThat(rules.trueActionCode(OPENING, "U", s)).isEqualTo("C");
    when(dao.isSitePlan(OPENING)).thenReturn(true);
    assertThat(rules.trueActionCode(OPENING, "U", s)).isEqualTo("V");
    assertThat(rules.trueActionCode(OPENING, "A", s)).isEqualTo("A");
    assertThat(rules.trueActionCode(OPENING, "u", s)).isEqualTo("u");
  }

  @Test
  void updateOnlyNeedsNoAttributesNoLayersAndNoNewSu() {
    when(dao.existingSus(OPENING)).thenReturn(List.of(new ExistingSuRow(1L, "A", null, null, 1L)));
    s.sus.add(spatialOnly(1L, "A"));
    assertThat(rules.intentionIsUpdateOnly(OPENING, s)).isTrue();
    s.sus.add(spatialOnly(2L, "B"));
    assertThat(rules.intentionIsUpdateOnly(OPENING, s)).isFalse();
    s.sus.remove(1);
    s.sus.set(0, with(s.sus.get(0), null, null, null, null, null, null, 18));
    assertThat(rules.intentionIsUpdateOnly(OPENING, s)).isFalse();
  }

  @Test
  void amendmentTypes() {
    when(dao.isSitePlan(OPENING)).thenReturn(true);
    assertThat(rules.isSitePlanAmendment(OPENING, "A")).isTrue();
    assertThat(rules.isPrescriptionAmendment(OPENING, "A")).isFalse();
    assertThat(rules.isPrescriptionAmendment(null, "A")).isTrue();
    assertThat(rules.isSitePlanAmendment(OPENING, "U")).isFalse();
  }

  @Test
  void standardSpatialOnlyCoversEveryExistingSu() {
    when(dao.existingSus(OPENING)).thenReturn(List.of(new ExistingSuRow(1L, "A", null, null, 1L),
        new ExistingSuRow(2L, "B", null, null, 1L)));
    s.sus.add(spatialOnly(1L, "A"));
    assertThat(rules.standardSpatialOnly(OPENING, s)).isFalse();
    s.sus.add(spatialOnly(2L, "B"));
    assertThat(rules.standardSpatialOnly(OPENING, s)).isTrue();
    s.sus.set(1, with(s.sus.get(1), null, new BigDecimal("1"), null, null, null, null, null));
    assertThat(rules.standardSpatialOnly(OPENING, s)).isFalse();
  }

  @Test
  void editSsidAction() {
    assertThat(XmlStandardsRules.editSsidAction("U")).isEqualTo("U");
    assertThat(XmlStandardsRules.editSsidAction("O")).isEqualTo("I");
    assertThat(XmlStandardsRules.editSsidAction(null)).isEqualTo("I");
  }
}
