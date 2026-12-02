package ca.bc.gov.nrs.results.api.opening.forestcover.edit;

import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Dao.SuOption;
import ca.bc.gov.nrs.results.api.opening.forestcover.edit.Fc328Form.Polygon;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/** RESULTS328 request / response shapes. */
public final class Fc328Views {

  private Fc328Views() {}

  /**
   * The edit screen (legacy {@code handleGet} / {@code handleNew}).
   *
   * @param newForestCover    legacy {@code ForestCover.isNew} ("New Forest Cover"): polygon number and gross area
   *                          editable, Add / Delete Polygon shown; an existing forest cover keeps them read-only
   * @param openingStatusCode the opening's status
   * @param openCategoryCode  OPENING.OPEN_CATEGORY_CODE
   * @param exhibitAApplies   the category ends with "WL" (displayExhibitASpatial): Include Exhibit A Spatial shown
   * @param locked            the status locks of the way in (321 Edit link / 320 New Forest Cover), so Save is off
   * @param suOptions         the SU select ({@code GET_SU}); the blank option is the client's
   * @param polygons          every polygon of the forest cover (a new one starts with one blank polygon)
   * @param polygonIndex      the polygon shown first ({@code setForestCoverId}: the one asked for, else 0)
   */
  public record Screen(
      long openingId,
      boolean newForestCover,
      String openingStatusCode,
      String openCategoryCode,
      boolean exhibitAApplies,
      boolean locked,
      List<SuOption> suOptions,
      List<Polygon> polygons,
      int polygonIndex) {}

  /**
   * Save Forest Cover: the whole forest cover.
   *
   * @param polygonIndex the polygon on screen (legacy re-shows it after the save)
   */
  public record SaveRequest(TombstoneKeyCheck keyCheck, boolean newForestCover, List<Polygon> polygons,
      int polygonIndex) {

    public SaveRequest {
      polygons = polygons == null ? List.of() : List.copyOf(polygons);
    }
  }

  /** A successful save: the re-read screen (legacy stays on RESULTS328) and its confirmations. */
  public record SaveResult(Screen screen, List<UiMessage> messages) {}
}
