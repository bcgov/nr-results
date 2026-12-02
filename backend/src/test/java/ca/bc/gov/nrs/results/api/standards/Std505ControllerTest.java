package ca.bc.gov.nrs.results.api.standards;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import java.io.ByteArrayInputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * RESULTS505 / RESULTS205-from-501 gates: the legacy screen or button action and, for StandardsDataManager calls, the
 * DB action of the package (real webade-action-grants.csv).
 */
// Permission-gate tests send one generic body to every endpoint, so unknown fields are
// expected here; everywhere else the API refuses them (application.properties).
@org.springframework.test.context.TestPropertySource(properties = "spring.jackson.deserialization.fail-on-unknown-properties=false")
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class Std505ControllerTest {

  static final String BASE = "/api/v1/results/standards-regimes";
  static final List<String> ALL_MAIN = List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING", "RESULTS_UPDATE",
      "RESULTS_DECLARATION", "RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN");
  static final List<String> EDITORS = List.of("RESULTS_UPDATE", "RESULTS_DECLARATION", "RESULTS_APPROVAL",
      "RESULTS_SYSTEM_ADMIN");

  @Autowired
  MockMvc mvc;

  @MockitoBean
  Std505Service service;

  @MockitoBean
  Std205ReviewService review;

  @MockitoBean
  Std205Service std205;

  @MockitoBean
  UserContextService users;

  static final UserContext USER = new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 10L, "D", "", "");

  @BeforeEach
  void setUp() {
    Std505Screen screen = new Std505Screen(null, "0", new Std505Screen.Buttons(true, false, false, false, false,
        false, false, false, false, false, false), List.of(), null);
    Std505Requests.Result result = new Std505Requests.Result(List.of("Save successful."), screen);
    when(users.current()).thenReturn(USER);
    when(service.newScreen(any())).thenReturn(screen);
    when(service.screen(anyLong(), any(), any())).thenReturn(screen);
    when(service.save(any(), any(), any())).thenReturn(result);
    when(service.copy(anyLong(), any())).thenReturn(new Std505Requests.CopyResult(9L, List.of(), screen));
    when(service.submit(anyLong(), any(), any())).thenReturn(result);
    when(service.delete(anyLong(), any(), any())).thenReturn(result);
    when(service.saveBgc(anyLong(), any(), any(), any())).thenReturn(result);
    when(service.deleteBgc(anyLong(), anyLong(), any(), any())).thenReturn(result);
    when(service.saveAttachment(anyLong(), any(), any(), any(), any())).thenReturn(result);
    when(service.deleteAttachment(anyLong(), anyLong(), any(), any())).thenReturn(result);
    when(service.saveLayer(anyLong(), anyString(), any(), any())).thenReturn(result);
    when(service.deleteLayer(anyLong(), anyString(), any(), any())).thenReturn(result);
    when(service.convertLayers(anyLong(), any(), any())).thenReturn(result);
    when(service.copyLayers(anyLong(), anyString(), any(), any())).thenReturn(result);
    when(service.saveSpecies(anyLong(), anyString(), anyBoolean(), any(), any())).thenReturn(result);
    when(service.deleteSpecies(anyLong(), anyString(), anyBoolean(), anyString(), any(), any())).thenReturn(result);
    when(std205.attachment(anyLong(), anyLong())).thenAnswer(i -> new Std205Service.Content("plan.pdf",
        "application/pdf", new ByteArrayInputStream(new byte[] {1})));
    Std205ReviewService.Screen rs = new Std205ReviewService.Screen(Std205ServiceTest.view("APP", ""),
        new Std205ReviewService.Buttons(true, true, false, true));
    when(review.screen(anyLong(), any(), any())).thenReturn(rs);
    when(review.save(anyLong(), any(), any())).thenReturn(new Std205ReviewService.Result(List.of(), rs));
    when(review.copy(anyLong(), any())).thenReturn(new Std505Requests.CopyResult(9L, List.of(), screen));
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  private ResultActions json(HttpMethod method, String path, String role) throws Exception {
    MockHttpServletRequestBuilder b = method == HttpMethod.PUT ? put(BASE + path) : post(BASE + path);
    return mvc.perform(b.with(roles(role)).contentType(MediaType.APPLICATION_JSON)
        .content("{\"revisionCount\":3,\"standardsRevisionCount\":3,\"copyToLayers\":[\"3\"]}"));
  }

  /** Allowed for exactly {@code allowed} among the main roles plus PREVIEW alone. */
  private void gate(HttpMethod method, String path, List<String> allowed) throws Exception {
    for (String role : ALL_MAIN) {
      json(method, path, role).andExpect(allowed.contains(role) ? status().isOk() : status().isForbidden());
    }
    json(method, path, "RESULTS_PREVIEW").andExpect(status().isForbidden());
  }

  @Test
  void everyMainRoleMayOpenTheEditorButNotPreviewOrProjectAlone() throws Exception {
    for (String role : ALL_MAIN) {
      mvc.perform(get(BASE + "/5/editor").with(roles(role))).andExpect(status().isOk())
          .andExpect(jsonPath("$.buttons.save").value(true));
      mvc.perform(get(BASE + "/editor/new").with(roles(role))).andExpect(status().isOk());
      mvc.perform(get(BASE + "/5/review").with(roles(role))).andExpect(status().isOk());
    }
    mvc.perform(get(BASE + "/5/editor").with(roles("RESULTS_PREVIEW"))).andExpect(status().isForbidden());
    mvc.perform(get(BASE + "/5/editor").with(roles("RESULTS_PROJECT_UPDATE"))).andExpect(status().isForbidden());
  }

  @Test
  void saveCopySubmitDeleteNeedTheButtonAndTheDbAction() throws Exception {
    gate(HttpMethod.POST, "/editor", EDITORS);
    gate(HttpMethod.PUT, "/5/editor", EDITORS);
    gate(HttpMethod.POST, "/5/editor/copy", EDITORS);
    gate(HttpMethod.POST, "/5/editor/submit", EDITORS);
    gate(HttpMethod.POST, "/5/editor/delete", EDITORS);
    // PREVIEW holds 505/Save but not RESULTS_505_STDS_PROPOSAL.SAVE (legacy DB refusal).
    json(HttpMethod.PUT, "/5/editor", "RESULTS_PREVIEW").andExpect(status().isForbidden());
  }

  @Test
  void childEditsNeedTheirButtons() throws Exception {
    gate(HttpMethod.POST, "/5/editor/bgc", EDITORS);
    gate(HttpMethod.PUT, "/5/editor/bgc/7", EDITORS);
    gate(HttpMethod.POST, "/5/editor/bgc/7/delete", EDITORS);
    gate(HttpMethod.POST, "/5/editor/attachments/7/delete", EDITORS);
    gate(HttpMethod.PUT, "/5/editor/layers/I", EDITORS);
    gate(HttpMethod.POST, "/5/editor/layers/I/delete", EDITORS);
    gate(HttpMethod.POST, "/5/editor/layers/4/copy", EDITORS);
    gate(HttpMethod.PUT, "/5/editor/layers/I/species/preferred", EDITORS);
    gate(HttpMethod.PUT, "/5/editor/layers/I/species/acceptable", EDITORS);
    gate(HttpMethod.POST, "/5/editor/layers/I/species/preferred/FD/delete", EDITORS);
    gate(HttpMethod.POST, "/5/editor/layers/I/species/acceptable/FD/delete", EDITORS);
  }

  @Test
  void convertIsAScreenLevelButton() throws Exception {
    // Convert To Multi / Single were granted VIEW..ADMIN; getEnableSave is enforced by the service.
    gate(HttpMethod.POST, "/5/editor/layers/convert", ALL_MAIN);
  }

  @Test
  void attachmentUploadAndView() throws Exception {
    MockMultipartFile file = new MockMultipartFile("file", "plan.pdf", "application/pdf", new byte[] {1});
    MockMultipartFile req = new MockMultipartFile("request", "", "application/json",
        "{\"attachmentDescription\":\"Plan\"}".getBytes());
    mvc.perform(multipart(BASE + "/5/editor/attachments").file(file).file(req).with(roles("RESULTS_UPDATE")))
        .andExpect(status().isOk());
    mvc.perform(multipart(BASE + "/5/editor/attachments").file(file).file(req).with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isForbidden());
    mvc.perform(get(BASE + "/5/editor/attachments/7/content").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", "attachment; filename=\"plan.pdf\""));
  }

  @Test
  void results205SaveIsForApproversAndCopyForEditors() throws Exception {
    gate(HttpMethod.PUT, "/5/review/dates", List.of("RESULTS_APPROVAL", "RESULTS_SYSTEM_ADMIN"));
    gate(HttpMethod.POST, "/5/review/copy", EDITORS);
  }
}
