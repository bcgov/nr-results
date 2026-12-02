package ca.bc.gov.nrs.results.api.opening.attachment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.ObjectKeys;
import ca.bc.gov.nrs.results.api.storage.ObjectStore;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.upload.ScannedUpload;
import ca.bc.gov.nrs.results.api.upload.UploadGuard;
import ca.bc.gov.nrs.results.api.upload.UploadPolicy;
import java.io.ByteArrayInputStream;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.mock.web.MockMultipartFile;

class AttachmentServiceTest {

  private static final UserContext USER = new UserContext("IDIR\\JSMITH", "RESULTS_UPDATE", true, 1817L, "D", "", "");
  private static final TombstoneKeyCheck KEYS = new TombstoneKeyCheck(42L, null, null);
  private static final String OLD_GUID = "0123456789ABCDEF0123456789ABCDEF";

  private final AttachmentDao dao = mock(AttachmentDao.class);
  private final AttachmentFileSizes sizes = mock(AttachmentFileSizes.class);
  private final TombstoneService tombstone = mock(TombstoneService.class);
  private final OpeningWriteSupport writes = mock(OpeningWriteSupport.class);
  private final UploadGuard uploads = mock(UploadGuard.class);
  private final StoredObjects stored = mock(StoredObjects.class);
  private final ObjectStore store = mock(ObjectStore.class);
  private final AttachmentService service =
      new AttachmentService(dao, sizes, tombstone, writes, uploads, stored, store);

  private static final AttachmentDao.Row ROW =
      new AttachmentDao.Row(5L, 42L, "plan.pdf", "Site plan", "PDF", OLD_GUID, "IDIR\\X", 2L);

  private static List<String> keys(Throwable e) {
    return ((BusinessRuleException) e).getViolations().stream().map(RuleViolation::key).toList();
  }

  private void status(String code) {
    when(writes.begin(eq(42L), any(), eq(USER))).thenReturn(new OpeningWriteContext(42L, code, 3L, USER));
  }

  private static MockMultipartFile file(String name, int size) {
    return new MockMultipartFile("file", name, "application/pdf", new byte[size]);
  }

  @BeforeEach
  void setUp() {
    status("APP");
    when(dao.list(42L)).thenReturn(List.of(ROW));
    when(dao.find(42L, 5L)).thenReturn(List.of(ROW));
    when(dao.nextFileId()).thenReturn(77L);
    when(dao.mimeTypeCode("pdf")).thenReturn("PDF");
    when(dao.mimeTypeCode("PDF")).thenReturn("PDF");
    when(sizes.bytes(OLD_GUID)).thenReturn(2048L);
    when(uploads.check(any(), eq(UploadPolicy.OPENING_ATTACHMENT)))
        .thenAnswer(i -> new ScannedUpload(((MockMultipartFile) i.getArgument(0)).getOriginalFilename(),
            "application/pdf", ((MockMultipartFile) i.getArgument(0)).getBytes()));
  }

  @Test
  void listChecksViewSecurityAndShowsSizesInKb() {
    AttachmentViews.ListView l = service.list(42L, USER);
    verify(tombstone).requireViewable(42L, USER);
    assertThat(l.rows()).singleElement().satisfies(r -> {
      assertThat(r.fileSizeKb()).isEqualTo("2.00");
      assertThat(r.fileName()).isEqualTo("plan.pdf");
      assertThat(r.revisionCount()).isEqualTo(2L);
    });
  }

  // Results401AttachmentsForm descriptionRequired + fileSizeValidator, reported together.
  @Test
  void newAttachmentNeedsADescriptionAndANonEmptyFile() {
    var req = new AttachmentViews.SaveRequest("", null, KEYS);
    assertThatThrownBy(() -> service.save(42L, null, req, file("a.pdf", 0), USER))
        .satisfies(e -> assertThat(keys(e))
            .containsExactly("sil.error.usr.isrequired", "results.web.error.emptyFile"));
    verifyNoInteractions(writes, uploads, stored);
  }

  @Test
  void newAttachmentWithoutAnyFileIsEmpty() {
    var req = new AttachmentViews.SaveRequest("d", null, KEYS);
    assertThatThrownBy(() -> service.save(42L, null, req, null, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.error.emptyFile"));
  }

  @Test
  void newAttachmentOver4MbIsRefused() {
    var req = new AttachmentViews.SaveRequest("d", null, KEYS);
    assertThatThrownBy(() -> service.save(42L, null, req, file("a.pdf", 4 * 1024 * 1024 + 1), USER))
        .satisfies(e -> {
          RuleViolation v = ((BusinessRuleException) e).getViolations().get(0);
          assertThat(v.key()).isEqualTo("results.web.error.fileSize");
          assertThat(v.args()).containsExactly("4");
        });
  }

  @Test
  void anUpdateWithoutAFileSkipsTheFileChecks() {
    var req = new AttachmentViews.SaveRequest("New text", 2L, KEYS);
    service.save(42L, 5L, req, file("", 0), USER);
    verify(dao).update(42L, 5L, 2L, "plan.pdf", "New text", "PDF", null, USER);
    verifyNoInteractions(uploads, stored);
  }

  @Test
  void aVirusStopsTheSaveBeforeStorageOrRows() {
    when(uploads.check(any(), any())).thenThrow(new BusinessRuleException(
        RuleViolation.fieldError("file", "results.error.badFile")));
    var req = new AttachmentViews.SaveRequest("d", null, KEYS);
    assertThatThrownBy(() -> service.save(42L, null, req, file("a.pdf", 10), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.error.badFile"));
    verifyNoInteractions(stored);
    verify(dao, never()).insert(anyLong(), anyLong(), any(), any(), any(), any(), any());
  }

  @Test
  void newAttachmentStoresTheObjectBeforeInsertingTheRow() {
    var req = new AttachmentViews.SaveRequest("Site plan", null, KEYS);
    service.save(42L, null, req, file("plan.pdf", 10), USER);
    ArgumentCaptor<String> guid = ArgumentCaptor.forClass(String.class);
    InOrder o = inOrder(writes, uploads, stored, dao);
    o.verify(writes).begin(42L, KEYS, USER);
    o.verify(uploads).check(any(), eq(UploadPolicy.OPENING_ATTACHMENT));
    o.verify(stored).putForNewRow(guid.capture(), any(), eq("application/pdf"), eq("plan.pdf"));
    o.verify(dao).insert(eq(77L), eq(42L), eq("plan.pdf"), eq("Site plan"), eq("PDF"), eq(guid.getValue()),
        eq(USER));
    assertThat(ObjectKeys.isLegacyGuid(guid.getValue())).isTrue();
  }

  @Test
  void retiredAndAmalgamatedOpeningsCannotSave() {
    var req = new AttachmentViews.SaveRequest("d", null, KEYS);
    for (String s : List.of("RET", "AMG")) {
      status(s);
      assertThatThrownBy(() -> service.save(42L, null, req, file("a.pdf", 10), USER))
          .satisfies(e -> assertThat(keys(e)).containsExactly("results.error.forbidden"));
    }
    verifyNoInteractions(stored);
  }

  @Test
  void aReplacementFileGetsANewKeyAndTheOldObjectGoesAfterCommit() {
    var req = new AttachmentViews.SaveRequest("Site plan v2", 2L, KEYS);
    service.save(42L, 5L, req, file("plan-v2.pdf", 10), USER);
    ArgumentCaptor<String> guid = ArgumentCaptor.forClass(String.class);
    InOrder o = inOrder(stored, dao);
    o.verify(stored).putForNewRow(guid.capture(), any(), any(), eq("plan-v2.pdf"));
    // The row's MIME code is kept (legacy re-posted it from the list).
    o.verify(dao).update(eq(42L), eq(5L), eq(2L), eq("plan-v2.pdf"), eq("Site plan v2"), eq("PDF"),
        eq(guid.getValue()), eq(USER));
    o.verify(stored).deleteAfterCommit(OLD_GUID);
    assertThat(guid.getValue()).isNotEqualTo(OLD_GUID);
  }

  @Test
  void deleteRemovesTheRowThenTheObjectAfterCommit() {
    service.delete(42L, 5L, new AttachmentViews.DeleteRequest(2L, KEYS), USER);
    InOrder o = inOrder(writes, dao, stored);
    o.verify(writes).begin(42L, KEYS, USER);
    o.verify(dao).delete(42L, 5L, 2L);
    o.verify(stored).deleteAfterCommit(OLD_GUID);
  }

  @Test
  void anAmalgamatedOpeningMayDeleteButARetiredOneMayNot() {
    status("AMG");
    service.delete(42L, 5L, new AttachmentViews.DeleteRequest(2L, KEYS), USER);
    status("RET");
    assertThatThrownBy(() -> service.delete(42L, 5L, new AttachmentViews.DeleteRequest(2L, KEYS), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.error.forbidden"));
  }

  @Test
  void deletingAVanishedRowIsRecordModified() {
    when(dao.find(42L, 6L)).thenReturn(List.of());
    assertThatThrownBy(() -> service.delete(42L, 6L, new AttachmentViews.DeleteRequest(2L, KEYS), USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.usr.database.record.modified2"));
    verifyNoInteractions(stored);
  }

  @Test
  void viewStreamsTheObjectOfTheRow() {
    when(store.get(OLD_GUID)).thenReturn(new ByteArrayInputStream(new byte[] {1}));
    AttachmentViews.Content c = service.open(42L, 5L, USER);
    verify(tombstone).requireViewable(42L, USER);
    assertThat(c.fileName()).isEqualTo("plan.pdf");
    assertThat(c.contentType()).isEqualTo("application/pdf");
  }

  @Test
  void descriptionOver120BytesGetsTheLengthMessage() {
    var req = new AttachmentViews.SaveRequest("é".repeat(61), 2L, KEYS);
    assertThatThrownBy(() -> service.save(42L, 5L, req, null, USER))
        .satisfies(e -> assertThat(keys(e)).containsExactly("results.web.error.invalid.length"));
    verify(dao, never()).update(anyLong(), anyLong(), anyLong(), anyString(), anyString(), any(), isNull(), any());
  }
}
