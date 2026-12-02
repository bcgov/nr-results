package ca.bc.gov.nrs.results.api.opening.inquiry;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.add.AddOpeningResult;
import ca.bc.gov.nrs.results.api.opening.add.AddOpeningService;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** 301/302 endpoints are gated by the legacy WebADE button actions. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class OpeningInquiryControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  OpeningInquiryService service;

  @MockitoBean
  AddOpeningService addService;

  @MockitoBean
  UserContextService users;

  @MockitoBean
  ca.bc.gov.nrs.results.api.report.ReportService reports;

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", ""));
    when(service.get(anyLong(), any())).thenReturn(null);
    when(addService.save(any(), any())).thenReturn(new AddOpeningResult(77L, List.of()));
    when(reports.run(any(), any(), any(), any())).thenReturn(
        new ca.bc.gov.nrs.results.api.report.ReportFile(new byte[] {1}, "opening_summary_4.pdf", "application/pdf", 1));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void viewOnlyMayReadButNotSaveRetireOrAdd() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/inquiry").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk());
    mvc.perform(get("/api/v1/results/openings/42/summary-report").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk());
    mvc.perform(put("/api/v1/results/openings/42/inquiry").with(roles("RESULTS_VIEW_ONLY"))
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/results/openings/42/retire").with(roles("RESULTS_VIEW_ONLY"))
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/results/openings").with(roles("RESULTS_VIEW_ONLY"))
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
  }

  @Test
  void updateMaySaveAndAddButNotRetire() throws Exception {
    mvc.perform(put("/api/v1/results/openings/42/inquiry").with(roles("RESULTS_UPDATE"))
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
    mvc.perform(post("/api/v1/results/openings").with(roles("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.openingId").value(77));
    mvc.perform(post("/api/v1/results/openings/42/retire").with(roles("RESULTS_UPDATE"))
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
  }

  @Test
  void approvalMayRetire() throws Exception {
    mvc.perform(post("/api/v1/results/openings/42/retire").with(roles("RESULTS_APPROVAL"))
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
  }

  @Test
  void projectRolesCannotEnter301() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/inquiry").with(roles("RESULTS_PROJECT_VIEW")))
        .andExpect(status().isForbidden());
  }

  @Test
  void ruleFailuresAre422WithTheLegacyText() throws Exception {
    when(service.save(anyLong(), any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.usr.database.gross.area.tolerance")));
    mvc.perform(put("/api/v1/results/openings/42/inquiry").with(roles("RESULTS_UPDATE"))
            .contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.message").value("Opening Gross Area is not within the allowed range."));
  }
}
