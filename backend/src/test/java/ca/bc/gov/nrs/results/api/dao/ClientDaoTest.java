package ca.bc.gov.nrs.results.api.dao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** SIL_GET_CLIENT_NAME formatting, including Oracle's NULL-as-'' concatenation. */
class ClientDaoTest {

  @Test
  void companyNameUnchangedWhenNoLegalNames() {
    assertThat(ClientDao.formatClientName("ACME FOREST LTD.", null, " ")).isEqualTo("ACME FOREST LTD.");
  }

  @Test
  void individualGetsLegalNamesAppended() {
    assertThat(ClientDao.formatClientName("SMITH", "JOHN", "A")).isEqualTo("SMITH, JOHN A");
  }

  @Test
  void missingMiddleNameLeavesTrailingSpaceLikeOracle() {
    assertThat(ClientDao.formatClientName("SMITH", "JOHN", null)).isEqualTo("SMITH, JOHN ");
  }
}
