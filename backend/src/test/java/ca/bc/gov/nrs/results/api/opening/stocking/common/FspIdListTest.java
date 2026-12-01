package ca.bc.gov.nrs.results.api.opening.stocking.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** RESULTS_GET_FSP_ID_LIST: ROWNUM &lt; 5 before the ORDER BY. */
class FspIdListTest {

  @Test
  void firstFourInAccessOrderThenSortedByFspId() {
    assertThat(FspIdList.firstFourSorted(List.of(9L, 3L, 7L, 5L, 1L), Long::longValue)).containsExactly(3L, 5L, 7L, 9L);
    assertThat(FspIdList.firstFourSorted(List.of(), Long::longValue)).isEmpty();
  }

  @Test
  void repeatsAreKeptAndTheSortIsStable() {
    record X(long id, String amd) {}
    assertThat(FspIdList.firstFourSorted(List.of(new X(7, "b"), new X(3, "a"), new X(7, "a")), X::id))
        .containsExactly(new X(3, "a"), new X(7, "b"), new X(7, "a"));
  }
}
