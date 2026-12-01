package ca.bc.gov.nrs.results.api.opening.tombstone;

/**
 * The opening header ("tombstone") shown above every opening tab, as
 * {@code RESULTS_TOMBSTONE.GET} returned it, plus the UI flags the opening
 * screens need. Texts are exactly legacy's ({@code ""} for NULL).
 *
 * @param keys                 the key fields after the search ({@code P_NEW_*} = {@code P_*} on success):
 *                             org unit = {@code OPENING.ADMIN_DISTRICT_NO}, the display client, the
 *                             formatted opening number, the matched CBOA row's licence/CP/block/mark.
 *                             Send these back as {@code current} on the next search and as
 *                             {@code loaded} in a {@code TombstoneKeyCheck}.
 * @param openingStatusCode    OPENING.OPENING_STATUS_CODE
 * @param openingStatusDesc    its description
 * @param clientName           display client name (SIL_GET_CLIENT_NAME; V_CLIENT_PUBLIC.CLIENT_NAME on a client search)
 * @param exhibitAArea         {@code TO_CHAR(x,'fm9999990.0999')}
 * @param disturbanceGrossArea {@code TO_CHAR(x,'fm9999990.0999')}
 * @param narArea              {@code TO_CHAR(x,'fm99999999990.0')}
 * @param forestCoverArea      {@code TO_CHAR(x,'fm99999999990.0')}
 * @param openingGrossArea     RESULTS_GET_OPENING_GROSS_AREA (prime CBOA, implicit TO_CHAR; "0" with no prime row)
 * @param openCategoryCode     OPENING.OPEN_CATEGORY_CODE
 * @param openingRevisionCount OPENING.REVISION_COUNT when read (for screens that update OPENING)
 * @param editEnabled          legacy {@code ResultsForm.getSaveEnabled} steps 2-3: SYSTEM_ADMIN, or
 *                             {@code BaseButtonManager.getOpeningSecurity} with the tombstone's licence.
 *                             A button is enabled when {@code can('<SCREEN>/<Button>') && editEnabled}
 *                             (step 1 is the per-button WebADE action) and the screen's status rules allow.
 * @param canUpdate            {@code RESULTS_OPENING.USER_CAN_UPDATE_OPENING}: the server-side write fence
 */
public record Tombstone(
    TombstoneKeys keys,
    String openingStatusCode,
    String openingStatusDesc,
    String clientName,
    String exhibitAArea,
    String disturbanceGrossArea,
    String narArea,
    String forestCoverArea,
    String openingGrossArea,
    String openCategoryCode,
    Long openingRevisionCount,
    boolean editEnabled,
    boolean canUpdate) {

  /** The opening id (always set on a loaded tombstone). */
  public long openingId() {
    return Long.parseLong(keys.openingId());
  }
}
