package ca.bc.gov.nrs.results.api.opening.attachment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.results.api.controller.v1.OpeningAttachmentController;
import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.security.UserContextService;
import ca.bc.gov.nrs.results.api.storage.StorageException;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.multipart.MultipartFile;

/** RESULTS401 role gates, multipart save, and the View download headers. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.messages.basename=messages/legacy,messages/results")
class OpeningAttachmentControllerTest {

  @Autowired
  MockMvc mvc;

  @MockitoBean
  AttachmentService service;

  @MockitoBean
  UserContextService users;

  private static final AttachmentViews.ListView LIST = new AttachmentViews.ListView(42L,
      List.of(new AttachmentViews.Row(5L, "Site plan", "plan.pdf", "2.00", "PDF", "IDIR\\X", 2L)));

  private static final MockMultipartFile REQUEST = new MockMultipartFile("request", "", "application/json",
      "{\"description\":\"Site plan\",\"keyCheck\":{\"openingId\":42}}".getBytes(StandardCharsets.UTF_8));
  private static final MockMultipartFile FILE =
      new MockMultipartFile("file", "plan.pdf", "application/pdf", new byte[] {1, 2, 3});

  @BeforeEach
  void setUp() {
    when(users.current()).thenReturn(new UserContext("IDIR\\X", "RESULTS_UPDATE", true, 1L, "D", "", ""));
    when(service.list(anyLong(), any())).thenReturn(LIST);
    when(service.save(anyLong(), any(), any(), any(), any())).thenReturn(LIST);
    when(service.delete(anyLong(), anyLong(), any(), any())).thenReturn(LIST);
  }

  private static RequestPostProcessor roles(String... r) {
    return jwt().jwt(j -> j.claim("client_roles", List.of(r)));
  }

  @Test
  void viewRolesMayListAndView() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(get("/api/v1/results/openings/42/attachments").with(roles(role)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.rows[0].fileSizeKb").value("2.00"));
    }
  }

  @Test
  void viewRolesMayNotSaveOrDelete() throws Exception {
    for (String role : List.of("RESULTS_VIEW_ONLY", "RESULTS_REPORTING")) {
      mvc.perform(multipart("/api/v1/results/openings/42/attachments").file(REQUEST).file(FILE).with(roles(role)))
          .andExpect(status().isForbidden());
      mvc.perform(delete("/api/v1/results/openings/42/attachments/5").with(roles(role))
              .contentType(MediaType.APPLICATION_JSON).content("{\"revisionCount\":2}"))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void updateMayUploadANewAttachment() throws Exception {
    mvc.perform(multipart("/api/v1/results/openings/42/attachments").file(REQUEST).file(FILE)
            .with(roles("RESULTS_UPDATE")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rows[0].fileName").value("plan.pdf"));
    ArgumentCaptor<AttachmentViews.SaveRequest> req = ArgumentCaptor.forClass(AttachmentViews.SaveRequest.class);
    ArgumentCaptor<MultipartFile> file = ArgumentCaptor.forClass(MultipartFile.class);
    verify(service).save(eq(42L), isNull(), req.capture(), file.capture(), any());
    assertThat(req.getValue().description()).isEqualTo("Site plan");
    assertThat(req.getValue().keyCheck().openingId()).isEqualTo(42L);
    assertThat(file.getValue().getOriginalFilename()).isEqualTo("plan.pdf");
  }

  @Test
  void anUpdateMayComeWithoutAFile() throws Exception {
    mvc.perform(multipart("/api/v1/results/openings/42/attachments/5").file(REQUEST).with(roles("RESULTS_APPROVAL")))
        .andExpect(status().isOk());
    verify(service).save(eq(42L), eq(5L), any(), isNull(), any());
  }

  @Test
  void deleteForDeclaration() throws Exception {
    mvc.perform(delete("/api/v1/results/openings/42/attachments/5").with(roles("RESULTS_DECLARATION"))
            .contentType(MediaType.APPLICATION_JSON).content("{\"revisionCount\":2}"))
        .andExpect(status().isOk());
  }

  @Test
  void uploadRuleFailuresAreTheLegacyText() throws Exception {
    when(service.save(anyLong(), any(), any(), any(), any())).thenThrow(new BusinessRuleException(List.of(
        RuleViolation.fieldError("file", "results.web.error.fileSize", "4"),
        RuleViolation.fieldError("file", "results.error.badFile"))));
    mvc.perform(multipart("/api/v1/results/openings/42/attachments").file(REQUEST).file(FILE)
            .with(roles("RESULTS_UPDATE")))
        .andExpect(status().isUnprocessableEntity())
        .andExpect(jsonPath("$.subErrors[0].message").value("Uploaded attachments cannot be larger than 4 MB."))
        .andExpect(jsonPath("$.subErrors[1].message")
            .value("Cannot upload attachment, file is corrupt or has a virus."));
  }

  @Test
  void viewStreamsInlineUnderTheAttachmentName() throws Exception {
    when(service.open(eq(42L), eq(5L), any())).thenReturn(new AttachmentViews.Content("site plan.pdf",
        "application/pdf", new ByteArrayInputStream("PDF".getBytes(StandardCharsets.UTF_8))));
    mvc.perform(get("/api/v1/results/openings/42/attachments/5/content").with(roles("RESULTS_VIEW_ONLY")))
        .andExpect(status().isOk())
        .andExpect(header().string("Content-Disposition", "inline; filename=\"site plan.pdf\""))
        .andExpect(header().string("Content-Type", "application/pdf"))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(content().string("PDF"));
  }

  @Test
  void aNonAsciiNameUsesTheRfc5987Form() {
    assertThat(OpeningAttachmentController.contentDisposition("plan é.pdf"))
        .startsWith("inline; ").endsWith("filename*=UTF-8''plan%20%C3%A9.pdf");
  }

  @Test
  void aMissingObjectIs404() throws Exception {
    when(service.open(eq(42L), eq(5L), any())).thenThrow(new StorageException.NotFound("X"));
    mvc.perform(get("/api/v1/results/openings/42/attachments/5/content").with(roles("RESULTS_UPDATE")))
        .andExpect(status().isNotFound());
  }

  @Test
  void previewMayNotEvenList() throws Exception {
    mvc.perform(get("/api/v1/results/openings/42/attachments").with(roles("RESULTS_PREVIEW")))
        .andExpect(status().isForbidden());
  }
}
