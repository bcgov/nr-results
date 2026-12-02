package ca.bc.gov.nrs.results.api.controller.v1;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class MeControllerTest {

  @Autowired
  MockMvc mvc;

  @Test
  void anonymousIsRejected() throws Exception {
    mvc.perform(get("/api/v1/results/me")).andExpect(status().isUnauthorized());
  }

  @Test
  void licenseeContextComesFromTheToken() throws Exception {
    mvc.perform(get("/api/v1/results/me")
            .with(jwt().jwt(j -> j
                .claim("identity_provider", "bceidbusiness")
                .claim("bceid_username", "jdoe")
                .claim("client_roles", List.of(
                    "RESULTS_UPDATE_FOREST_CLIENT-00012345",
                    "RESULTS_VIEW_ONLY_FOREST_CLIENT-00099999")))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.userId").value("BCEID\\jdoe"))
        .andExpect(jsonPath("$.identityProvider").value("BCEID"))
        .andExpect(jsonPath("$.effectiveRole").value("RESULTS_UPDATE"))
        .andExpect(jsonPath("$.ministry").value(false))
        .andExpect(jsonPath("$.clientNumber").value("00012345"))
        .andExpect(jsonPath("$.clientNumbers.length()").value(2))
        .andExpect(jsonPath("$.actions[?(@ == 'RESULTS301OPENINGINQUIRYACTION/Save')]").exists())
        .andExpect(jsonPath("$.actions[?(@ == 'RESULTS301OPENINGINQUIRYACTION/Retire')]").doesNotExist());
  }

  @Test
  void activeOrgHeaderIsHonouredOnlyForOwnClients() throws Exception {
    var token = jwt().jwt(j -> j
        .claim("identity_provider", "bceidbusiness")
        .claim("bceid_username", "jdoe")
        .claim("client_roles", List.of(
            "RESULTS_UPDATE_FOREST_CLIENT-00012345",
            "RESULTS_VIEW_ONLY_FOREST_CLIENT-00099999")));
    mvc.perform(get("/api/v1/results/me").with(token)
            .header("X-RESULTS-Active-Org-Client-Number", "00099999"))
        .andExpect(jsonPath("$.clientNumber").value("00099999"));
    mvc.perform(get("/api/v1/results/me").with(token)
            .header("X-RESULTS-Active-Org-Client-Number", "11111111"))
        .andExpect(jsonPath("$.clientNumber").value("00012345"));
  }
}
