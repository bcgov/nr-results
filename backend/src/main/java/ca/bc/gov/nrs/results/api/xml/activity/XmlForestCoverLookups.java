package ca.bc.gov.nrs.results.api.xml.activity;

import ca.bc.gov.nrs.results.api.opening.forestcover.FcLookups;
import ca.bc.gov.nrs.results.api.xml.activity.XmlActivityRows.SilvicRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The forest cover validation's table reads for an XML submission: the shared {@link FcLookups} with
 * {@code RESULTS_DIST_RECORD_COUNT(opening, TRUE)} (rule 274) counting the submitted disturbances too
 * ({@code UNION} of ids: the opening's DN activities and the temp rows with {@code silv_ind = 'N'} and base DN).
 * The third branch (DN activities of the amalgamated openings when the true action is 'O') is not read: an
 * amalgamation creates a new opening, which has no {@code OPENING} row at validation time, so 274's category test
 * ({@code LIKE 'FT%'} on the stored category) can never pass for it.
 */
final class XmlForestCoverLookups implements FcLookups {

  private final FcLookups delegate;
  private final XmlActivityDao dao;
  private final List<SilvicRow> silvic;

  XmlForestCoverLookups(FcLookups delegate, XmlActivityDao dao, List<SilvicRow> silvic) {
    this.delegate = delegate;
    this.dao = dao;
    this.silvic = silvic;
  }

  @Override
  public long disturbanceCount(long openingId) {
    Set<Long> ids = new HashSet<>(dao.disturbanceIds(openingId));
    List<Long> submitted = new ArrayList<>();
    for (SilvicRow r : silvic) {
      if (r.openingId() == openingId && !r.silviculture() && "DN".equals(r.silvBaseCode())) {
        submitted.add(r.activityTreatmentUnitId());
      }
    }
    ids.addAll(submitted); // a NULL id counts once (UNION)
    return ids.size();
  }

  @Override
  public boolean codeEffective(CodeTable table, String code) {
    return delegate.codeEffective(table, code);
  }

  @Override
  public boolean statusTypeXref(String stockingStatusCode, String stockingTypeCode) {
    return delegate.statusTypeXref(stockingStatusCode, stockingTypeCode);
  }

  @Override
  public long existingPolygonCount(long openingId, String polygonNo) {
    return delegate.existingPolygonCount(openingId, polygonNo);
  }

  @Override
  public List<Integer> existingReferenceYears(long openingId, String polygonNo) {
    return delegate.existingReferenceYears(openingId, polygonNo);
  }

  @Override
  public Optional<String> openingCategory(long openingId) {
    return delegate.openingCategory(openingId);
  }

  @Override
  public boolean isCategoryPlan(String openCategoryCode) {
    return delegate.isCategoryPlan(openCategoryCode);
  }

  @Override
  public LocalDate spatialRequiredDate(String openCategoryCode, String businessAreaDescription) {
    return delegate.spatialRequiredDate(openCategoryCode, businessAreaDescription);
  }

  @Override
  public BigDecimal primeOpeningGrossArea(long openingId) {
    return delegate.primeOpeningGrossArea(openingId);
  }

  @Override
  public List<Long> ssuIds(long openingId, String standardsUnitId) {
    return delegate.ssuIds(openingId, standardsUnitId);
  }

  @Override
  public LocalDate today() {
    return delegate.today();
  }
}
