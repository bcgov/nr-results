package ca.bc.gov.nrs.results.api.opening.stocking.common;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToLongFunction;

/**
 * The selection rule of {@code RESULTS_GET_FSP_ID_LIST} (and {@code RESULTS_GET_FSP_WITH_AMD_LIST}): its cursor
 * applied {@code ROWNUM < 5} before its ORDER BY, so it took the first four FSP_STANDARDS_REGIME_XREF rows of the
 * regime in access order (the FSPSRX_SR_FK_I index: ROWID within the regime) and then sorted them by FSP id. An
 * FSP can repeat (one XREF row per referencing FSP amendment). Callers read the XREF rows {@code ORDER BY ROWID}
 * and pass them here; the amendment number each screen shows differs and stays with the caller.
 */
public final class FspIdList {

  private FspIdList() {}

  /** The first four of {@code inAccessOrder}, sorted (stably) by FSP id. */
  public static <T> List<T> firstFourSorted(List<T> inAccessOrder, ToLongFunction<T> fspId) {
    List<T> first = new ArrayList<>(inAccessOrder.subList(0, Math.min(4, inAccessOrder.size())));
    first.sort(Comparator.comparingLong(fspId));
    return first;
  }
}
