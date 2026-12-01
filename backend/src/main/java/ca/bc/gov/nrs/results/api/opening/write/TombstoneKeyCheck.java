package ca.bc.gov.nrs.results.api.opening.write;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;

/**
 * What every opening save/delete/status request carries for the key-changed
 * test (legacy {@code performKeyChangedTest}): the opening it was loaded for,
 * the tombstone keys of that load (legacy: the session {@code ResultsBucket})
 * and the tombstone criteria as they are on screen now (legacy: the form's
 * {@code p_new_*}). The frontend's {@code useOpening().keyCheck()} builds it.
 *
 * @param openingId the opening the screen data was loaded for
 * @param loaded    {@code Tombstone.keys} of that load
 * @param current   the tombstone criteria fields as currently typed
 */
public record TombstoneKeyCheck(Long openingId, TombstoneKeys loaded, TombstoneKeys current) {}
