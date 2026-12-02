package ca.bc.gov.nrs.results.api.opening.relief;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** RESULTS108 role gates (webade-action-grants.csv, RESULTS108FRPAAPPACTION[/button]). */
// Permission-gate tests send one generic body to every endpoint, so unknown fields are
// expected here; everywhere else the API refuses them (application.properties).
@org.springframework.test.context.TestPropertySource(properties = "spring.jackson.deserialization.fail-on-unknown-properties=false")
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class Frpa108ControllerTest {

  static final String BASE = "/api/v1/results/frpa-108/openings/42";
  static final String APP = BASE + "/applications/7";

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Frpa108Service service;

  @MockitoBean
  Frpa108AttachmentService attachments;

  @MockitoBean
  UserContextService users;

  static final Frpa108Views.View VIEW = new Frpa108Views.View(null, null, 0, null, null, null, List.of(), List.of(),
      List.of(), null, new Frpa108Views.Buttons(false, false, false, false, false, false, false), List.of());

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", ""));
    when(service.get(anyLong(), any(), any(), any())).thenReturn(VIEW);
    when(service.save(anyLong(), any(), any())).thenReturn(VIEW);
    when(service.submit(anyLong(), any(), any())).thenReturn(VIEW);
    when(service.delete(anyLong(), anyLong(), any(), any())).thenReturn(VIEW);
    when(service.saveRegime(anyLong(), anyLong(), any(), any())).thenReturn(VIEW);
    when(service.deleteRegime(anyLong(), anyLong(), anyLong(), any(), any())).thenReturn(VIEW);
    when(service.approve(anyLong(), anyLong(), any(), any())).thenReturn(VIEW);
    when(service.notApprove(anyLong(), anyLong(), any(), any())).thenReturn(VIEW);
    when(service.preApprove(anyLong(), anyLong(), any(), any())).thenReturn(VIEW);
    when(attachments.save(anyLong(), anyLong(), any(), any(), any(), any())).thenReturn(VIEW);
  }

  static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b) {
    return b.contentType(MediaType.APPLICATION_JSON).content("{\"revisionCount\":1,\"rejectComment\":\"x\"}");
  }

  void expect(MockHttpServletRequestBuilder req, ResultMatcher m, String... roleList) throws Exception {
    for (String r : roleList) mvc.perform(req.with(roles(r))).andExpect(m);
  }

  @Test
  void everyMainRoleButPreviewMayOpenTheScreen() throws Exception {
    expect(get(BASE).param("applicationId", "7"), status().isOk(), "RESULTS_VIEW_ONLY", "RESULTS_REPORTING",
        "RESULTS_UPDATE", "RESULTS_DECLARATION", "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN");
    expect(get(BASE), status().isForbidden(), "RESULTS_PREVIEW", "RESULTS_PROJECT_VIEW");
    verify(service, atLeastOnce()).get(eq(42L), eq(7L), isNull(), any());
  }

  @Test
  void saveSubmitDeleteAndActivitiesNeedAnUpdateRole() throws Exception {
    for (MockHttpServletRequestBuilder b : List.of(json(post(BASE + "/applications")),
        json(post(BASE + "/applications/submit")), json(delete(APP)), json(post(APP + "/regimes")),
        json(delete(APP + "/regimes/3")))) {
      expect(b, status().isForbidden(), "RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_PREVIEW");
      expect(b, status().isOk(), "RESULTS_UPDATE", "RESULTS_DECLARATION", "RESULTS_APPROVAL",
          "RESULTS_SYSTEM_ADMIN");
    }
  }

  @Test
  void approveIsForApprovalAndAdmin() throws Exception {
    expect(json(post(APP + "/approve")), status().isOk(), "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN");
    expect(json(post(APP + "/approve")), status().isForbidden(), "RESULTS_PREVIEW", "RESULTS_DECLARATION",
        "RESULTS_UPDATE");
  }

  @Test
  void notApproveIsForPreviewApprovalAndAdmin() throws Exception {
    expect(json(post(APP + "/not-approve")), status().isOk(), "RESULTS_PREVIEW", "RESULTS_APPROVAL",
        "RESULTS_SYSTEM_ADMIN");
    expect(json(post(APP + "/not-approve")), status().isForbidden(), "RESULTS_DECLARATION", "RESULTS_UPDATE");
  }

  @Test
  void preApproveIsForPreviewOnly() throws Exception {
    expect(json(post(APP + "/pre-approve")), status().isOk(), "RESULTS_PREVIEW");
    expect(json(post(APP + "/pre-approve")), status().isForbidden(), "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN");
  }

  @Test
  void selectDisturbanceAndGoFollowTheirActions() throws Exception {
    expect(get(BASE + "/disturbances/900"), status().isOk(), "RESULTS_UPDATE");
    expect(get(BASE + "/disturbances/900"), status().isForbidden(), "RESULTS_VIEW_ONLY");
    expect(json(post("/api/v1/results/frpa-108/tombstone-search")), status().isForbidden(), "RESULTS_PREVIEW");
  }

  @Test
  void attachmentsUploadWithTheScreenActionAndViewWithView() throws Exception {
    MockMultipartFile request = new MockMultipartFile("request", "", "application/json",
        "{\"description\":\"Plan\"}".getBytes(StandardCharsets.UTF_8));
    MockMultipartFile file = new MockMultipartFile("file", "plan.pdf", "application/pdf", new byte[] {1});
    mvc.perform(multipart(APP + "/attachments").file(request).file(file).with(roles("RESULTS_DECLARATION")))
        .andExpect(status().isOk());
    mvc.perform(multipart(APP + "/attachments").file(request).file(file).with(roles("RESULTS_PREVIEW")))
        .andExpect(status().isForbidden());
    when(attachments.open(eq(42L), eq(7L), eq(5L), any())).thenReturn(
        new Frpa108Views.AttachmentContent("plan.pdf", "application/pdf", new ByteArrayInputStream(new byte[] {1})));
    mvc.perform(get(APP + "/attachments/5/content").with(roles("RESULTS_VIEW_ONLY"))).andExpect(status().isOk());
  }

  @Test
  void ruleFailuresAreTheLegacyText() throws Exception {
    when(service.save(anyLong(), any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.error("results.web.usr.database.record.SilvReliefApp")));
    mvc.perform(json(post(BASE + "/applications")).with(roles("RESULTS_UPDATE")))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message")
            .value("The Disturbance Activity entered already exists in another FRPA Application for this Opening."));
  }
}
