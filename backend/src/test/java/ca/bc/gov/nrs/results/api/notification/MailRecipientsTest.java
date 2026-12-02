package ca.bc.gov.nrs.results.api.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

class MailRecipientsTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
  private final MailRecipients recipients = new MailRecipients(jdbc);

  private static Map<String, Object> row(String code, String name, String email) {
    Map<String, Object> r = new HashMap<>();
    r.put("ORG_UNIT_CODE", code);
    r.put("ORG_UNIT_NAME", name);
    r.put("INBOX_EMAIL", email);
    return r;
  }

  @Test
  void hqAndFprAreTheHardCodedOrgUnits() {
    when(jdbc.queryForList(anyString(), any(SqlParameterSource.class)))
        .thenReturn(List.of(row("HFPSP", "Silviculture Practices Section", " hq@gov.bc.ca ")));
    assertThat(recipients.hq()).isEqualTo(new MailRecipient("hq@gov.bc.ca", "HFPSP - Silviculture Practices Section"));
    recipients.fpr();
    ArgumentCaptor<SqlParameterSource> p = ArgumentCaptor.forClass(SqlParameterSource.class);
    verify(jdbc, org.mockito.Mockito.times(2)).queryForList(anyString(), p.capture());
    assertThat(p.getAllValues()).extracting(s -> s.getValue("no")).containsExactly(1617L, 1610L);
  }

  @Test
  void aDistrictWithoutAProfileHasNoAddress() {
    when(jdbc.queryForList(anyString(), any(SqlParameterSource.class)))
        .thenReturn(List.of(row("DMK", "Mackenzie", null)));
    MailRecipient r = recipients.district(1817L);
    assertThat(r.hasEmail()).isFalse();
    assertThat(r.name()).isEqualTo("DMK - Mackenzie");
  }

  @Test
  void anUnknownOrExpiredOrgUnitHasNeither() {
    when(jdbc.queryForList(anyString(), any(SqlParameterSource.class))).thenReturn(List.of());
    assertThat(recipients.district(1L)).isEqualTo(new MailRecipient("", " - "));
    assertThat(recipients.district(null)).isEqualTo(new MailRecipient("", " - "));
  }

  @Test
  void regionEmailIsTheRollupRegionsInbox() {
    when(jdbc.queryForList(anyString(), any(MapSqlParameterSource.class), eq(String.class)))
        .thenReturn(List.of("rni@gov.bc.ca"));
    assertThat(recipients.regionEmail(1817L)).isEqualTo("rni@gov.bc.ca");
    assertThat(recipients.regionEmail(null)).isEmpty();
  }
}
