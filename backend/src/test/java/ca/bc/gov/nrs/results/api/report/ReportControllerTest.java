package ca.bc.gov.nrs.results.api.report;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.ReportNotFoundException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.ResultsAuthoritiesConverter;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** /reports endpoints: any main RESULTS role; file download; prompt errors as 400 rule errors. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class ReportControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  ReportService service;

  private static RequestPostProcessor roles(String... r) {
    return as("idir", r);
  }

  private static RequestPostProcessor as(String provider, String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)).claim("identity_provider", provider))
        .authorities(new ResultsAuthoritiesConverter());
  }

  @Test
  void licenseesAreRefusedTheReportsPage() throws Exception {
    mvc.perform(get("/api/v1/results/reports").with(as("bceidbusiness", "RESULTS_VIEW_ONLY")))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/results/reports/SAMPLE/prompts/P_ROWS/options")
        .with(as("bceidbusiness", "RESULTS_UPDATE")))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/results/reports/SAMPLE").with(as("bceidbusiness", "RESULTS_UPDATE"))
        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"format\":\"PDF\"}"))
        .andExpect(status().isForbidden());
  }

  private static final ReportDefinition SAMPLE = new ReportDefinition("SAMPLE", "Sample", "Test",
      List.of(ReportFormat.PDF, ReportFormat.CSV), "SAMPLE.jrxml", List.of(), "JCRS/x",
      List.of(new ReportPrompt("P_ROWS", "Rows", PromptType.LIST, true, true,
          new ReportPrompt.Options("SELECT secret FROM dual", null), "1")),
      new ClassPathResource("reports/results-sample/SAMPLE/"));

  @Test
  void catalogForAnyMainRoleWithoutOptionSql() throws Exception {
    when(service.reports()).thenReturn(List.of(SAMPLE));
    mvc.perform(get("/api/v1/results/reports").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value("SAMPLE"))
        .andExpect(jsonPath("$[0].formats[1]").value("CSV"))
        .andExpect(jsonPath("$[0].prompts[0].type").value("LIST"))
        .andExpect(jsonPath("$[0].prompts[0].multi").value(true))
        .andExpect(jsonPath("$[0].prompts[0].defaultValue").value("1"))
        .andExpect(jsonPath("$[0].prompts[0].options").doesNotExist())
        .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))));
  }

  @Test
  void projectOnlyRolesAndNoRolesAreRefused() throws Exception {
    mvc.perform(get("/api/v1/results/reports").with(roles("RESULTS_PROJECT_VIEW")))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/results/reports/SAMPLE").with(roles())
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
  }

  @Test
  void runDownloadsTheFile() throws Exception {
    when(service.run(eq("SAMPLE"), eq("CSV"), any(), any()))
        .thenReturn(new ReportFile("a,b\n".getBytes(), "SAMPLE.csv", "text/csv", 1));
    mvc.perform(post("/api/v1/results/reports/SAMPLE").with(roles("RESULTS_REPORTING"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"format\":\"CSV\",\"parameters\":{\"P_ROWS\":[\"1\",\"2\"]}}"))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", "attachment; filename=\"SAMPLE.csv\""))
        .andExpect(content().contentType("text/csv"))
        .andExpect(content().string("a,b\n"));
  }

  @Test
  void promptErrorsAre400WithLegacyMessages() throws Exception {
    when(service.run(any(), any(), any(), any())).thenThrow(new ReportPromptException(
        List.of(RuleViolation.fieldError("P_ROWS", "sil.error.usr.isrequired", "Rows"))));
    mvc.perform(post("/api/v1/results/reports/SAMPLE").with(roles("RESULTS_VIEW_ONLY"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"parameters\":{}}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value("Rows is required."))
        .andExpect(jsonPath("$.subErrors[0].field").value("P_ROWS"))
        .andExpect(jsonPath("$.subErrors[0].key").value("sil.error.usr.isrequired"));
  }

  @Test
  void unknownReportIs404AndOptionsAreServed() throws Exception {
    when(service.run(eq("NOPE"), any(), any(), any())).thenThrow(new ReportNotFoundException("NOPE"));
    mvc.perform(post("/api/v1/results/reports/NOPE").with(roles("RESULTS_VIEW_ONLY"))
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
    when(service.options("SAMPLE", "P_ROWS")).thenReturn(List.of(new PromptOption("1", "Row 1")));
    mvc.perform(get("/api/v1/results/reports/SAMPLE/prompts/P_ROWS/options").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].value").value("1"))
        .andExpect(jsonPath("$[0].label").value("Row 1"));
  }
}
