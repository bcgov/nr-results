package ca.bc.gov.nrs.results.api.opening.add;

import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.List;

/**
 * The new opening ({@code P_OPENING_ID} from {@code O_SEQ}); legacy then forwarded to
 * RESULTS301, which loaded it. {@code messages}: "Save successful." and, with Exhibit A,
 * "No map rendered until standard unit map has been generated.".
 */
public record AddOpeningResult(long openingId, List<UiMessage> messages) {}
