package ca.bc.gov.nrs.results.api.opening.tombstone;

/**
 * The tombstone Go: what the user typed ({@code P_NEW_*}) and the tombstone
 * currently shown ({@code P_*}; null or empty on a fresh screen). Legacy
 * compared the two per criterion group, so both are needed to search exactly
 * as it did.
 */
public record TombstoneSearchRequest(TombstoneKeys criteria, TombstoneKeys current) {

  public TombstoneSearchRequest {
    criteria = criteria == null ? TombstoneKeys.EMPTY : criteria;
    current = current == null ? TombstoneKeys.EMPTY : current;
  }
}
