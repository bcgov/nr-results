package ca.bc.gov.nrs.results.api.opening.forestcover;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.FcContext;
import ca.bc.gov.nrs.results.api.opening.forestcover.FcAccumulation.PolygonRow;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The forest cover save core: {@code ForestCoverStore.write} (nr-results {@code data/loader/ForestCoverStore.java})
 * without the temp tables (docs/forest-cover.md; docs/legacy/plsql-catalog.md §2.7 "Online forest cover save
 * orchestration"):
 * <ol>
 *   <li>{@code clearTempTables} / {@code USER_SUBMISSION_DATA}: {@link FcContext#online};</li>
 *   <li>{@code writePolygons}: {@link FcAccumulator} (stops at the first accumulate error);</li>
 *   <li>{@code validateSubmission}: {@link FcValidator} (every error, legacy order, as
 *       {@code results.web.usr.xml-submission.error});</li>
 *   <li>{@code processSubmission}: {@link FcProcessor};</li>
 *   <li>{@code processExhbitASpatial}: the Exhibit A geometry is written in step 4 (as the staged cut-block geometry
 *       was); the map render request ({@code ResultsMapImageHandler.processExhibitASpatial(openingId, 0, "FC")}:
 *       {@code RESULTS_MAP_IMAGE.InitializeFCImage} + the render queue message) is phase 10, so only
 *       {@link ForestCoverSaveResult#exhibitARequested()} is reported.</li>
 * </ol>
 * Joins the caller's transaction (the caller runs the opening write template first); any failure rolls it back.
 */
@Service
public class ForestCoverCoreWriter implements ForestCoverWriter {

  private final FcAccumulator accumulator;
  private final FcValidator validator;
  private final FcProcessor processor;
  private final FcErrorText errorText;

  public ForestCoverCoreWriter(FcAccumulator accumulator, FcValidator validator, FcProcessor processor,
      FcErrorText errorText) {
    this.accumulator = accumulator;
    this.validator = validator;
    this.processor = processor;
    this.errorText = errorText;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public ForestCoverSaveResult save(ForestCoverDraft draft, String userId) {
    FcAccumulation acc = accumulator.accumulate(draft, FcContext.online(userId));
    List<FcError> errors = validator.validate(acc);
    if (!errors.isEmpty()) {
      throw new BusinessRuleException(errors.stream().map(errorText::online).toList());
    }
    processor.process(acc);
    // TODO phase 10: map render request for Exhibit A polygons (one per polygon with the indicator, as legacy).
    List<Long> ids = acc.polygons().stream().sorted(Comparator.comparingInt(PolygonRow::draftIndex))
        .map(PolygonRow::forestCoverId).toList();
    boolean exhibitA = draft.polygons().stream().anyMatch(ForestCoverDraft.Polygon::includeExhibitA);
    return new ForestCoverSaveResult(ids, exhibitA);
  }
}
