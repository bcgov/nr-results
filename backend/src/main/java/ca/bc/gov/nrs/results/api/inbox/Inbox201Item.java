package ca.bc.gov.nrs.results.api.inbox;

/**
 * The inbox row an action applies to (legacy {@code selectedIndex} into the session result): its type, keys
 * and the opening revision count the search returned. Everything else is re-read on the server.
 *
 * @param inboxType          Opening, Amendment, Amalgamate, Standards or Relief
 * @param openingId          OPEN_ID (all but Standards)
 * @param amendmentNumber    OPENING_AMENDMENT_NUMBER (Amendment)
 * @param standardsId        STANDARDS_ID (Standards)
 * @param reliefApplicationId SILV_RELIEF_APPLICATION_ID (Relief)
 * @param amalgamationId     OPENING_AMALGAMATION_ID (Amalgamate)
 * @param opRevisionCount    OP_REVISION_COUNT as searched
 */
public record Inbox201Item(String inboxType, Long openingId, Long amendmentNumber, Long standardsId,
    Long reliefApplicationId, Long amalgamationId, Long opRevisionCount) {

  /** Short text for result lists ("Amendment 1234"). */
  public String label() {
    Long id = switch (inboxType == null ? "" : inboxType) {
      case Inbox201Row.STANDARDS -> standardsId;
      case Inbox201Row.RELIEF -> reliefApplicationId;
      default -> openingId;
    };
    return inboxType + " " + (id == null ? "" : id);
  }
}
