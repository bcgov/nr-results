package ca.bc.gov.nrs.results.api.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

/** Sil30ValidatingClientDisplayField rules, in legacy order (docs/legacy/screens.md 0.6). */
class ClientFieldTest {

  private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);

  @Test
  void validationOrder() {
    assertThat(ClientField.validate(jdbc, "", "")).isNull();
    assertThat(ClientField.validate(jdbc, "-1", "").key()).isEqualTo("sil.web.error.field.client.invalid2");
    assertThat(ClientField.validate(jdbc, "", "00").key())
        .isEqualTo("sil.web.error.client_number_mandatory_when_location");
    when(jdbc.queryForObject(any(String.class), any(SqlParameterSource.class), eq(Integer.class))).thenReturn(0);
    assertThat(ClientField.validate(jdbc, "00012345", "99").key()).isEqualTo("sil.web.error.field.code.invalid");
    when(jdbc.queryForObject(any(String.class), any(SqlParameterSource.class), eq(Integer.class))).thenReturn(1);
    assertThat(ClientField.validate(jdbc, "00012345", "00")).isNull();
  }
}
