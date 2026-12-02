package ca.bc.gov.nrs.results.api.opening.forestcover.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** RESULTS329: view check, row mapping, and the GET cursor shape. */
class Fc329ServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\U", "RESULTS_VIEW_ONLY", true, 1L, "D", "", "");

  private final Fc329Dao dao = mock(Fc329Dao.class);
  private final TombstoneService tombstones = mock(TombstoneService.class);
  private final Fc329Service service = new Fc329Service(dao, tombstones);

  @Test
  void historyChecksViewAccess() {
    when(dao.history(42L)).thenReturn(List.of());
    assertThat(service.history(42L, USER)).isEmpty();
    verify(tombstones).requireViewable(42L, USER);
  }

  @Test
  void rowFormatsTheDateAndNumbersAsLegacy() throws Exception {
    ResultSet rs = mock(ResultSet.class);
    when(rs.getTimestamp("opening_land_status_date"))
        .thenReturn(Timestamp.valueOf(LocalDateTime.of(2019, 1, 2, 13, 30, 5)));
    when(rs.getBigDecimal("np")).thenReturn(new BigDecimal("1.50"));
    when(rs.getBigDecimal("total")).thenReturn(null);
    when(rs.getBigDecimal("opening_map_image_id")).thenReturn(new BigDecimal("77"));
    when(rs.getString("map")).thenReturn("Y");
    when(rs.getString("history")).thenReturn(null);
    Fc329Row r = Fc329Dao.row(rs);
    assertThat(r.fcDate()).isEqualTo("2019-01-02 01:30:05 PM");
    assertThat(r.landStatusDate()).isEqualTo("2019-01-02");
    assertThat(r.np()).isEqualTo("1.5");
    assertThat(r.total()).isEmpty();
    assertThat(r.openingMapImageId()).isEqualTo("77");
    assertThat(r.history()).isEmpty();
  }

  @Test
  void cursorIsNewestFirstWithRenderedMapsAndTheForestCoverIndicator() {
    assertThat(Fc329Dao.HISTORY_SQL).endsWith("ORDER BY ols.opening_land_status_date DESC")
        .contains("fcmi.xml_render_complete_ind = 'Y'")
        .contains("fcmi.opening_land_status_date = ols.opening_land_status_date")
        .contains("(ols.sr_art_area + ols.sr_nat_area) imm")
        .contains("(ols.mat_area + ols.nc_br_area) other")
        .contains("THEN 'H'").contains("THEN 'C'");
  }
}
