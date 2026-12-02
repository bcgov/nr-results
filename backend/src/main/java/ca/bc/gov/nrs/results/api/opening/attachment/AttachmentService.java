package ca.bc.gov.nrs.results.api.opening.attachment;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.ObjectKeys;
import ca.bc.gov.nrs.results.api.storage.ObjectStore;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.upload.ScannedUpload;
import ca.bc.gov.nrs.results.api.upload.UploadGuard;
import ca.bc.gov.nrs.results.api.upload.UploadPolicy;
import ca.bc.gov.nrs.results.api.validation.Violations;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * RESULTS401 Attachments: list, save (new or update, with an optional
 * replacement file), delete, view. Ports {@code Results401AttachmentsForm} /
 * {@code Results401AttachmentsAction} and {@code RESULTS_401_ATTACHMENTS}
 * (S3-key version) following docs/opening-writes.md.
 *
 * <p>Object/row order (register T5 fixed): a new object is stored before its
 * row is inserted and removed again if the transaction rolls back
 * ({@link StoredObjects#putForNewRow}); a deleted row's object is removed only
 * after the commit ({@link StoredObjects#deleteAfterCommit}). Legacy committed
 * the row inside the package and ignored a failed upload.
 */
@Service
public class AttachmentService {

  static final String RET = "RET";
  static final String AMG = "AMG";
  /** ATTACHMENT_DESCRIPTION is VARCHAR2(120 BYTE); the JSP field had maxlength 120. */
  static final int MAX_DESCRIPTION_BYTES = 120;

  static final RuleViolation FORBIDDEN = RuleViolation.error("results.error.forbidden");

  private final AttachmentDao dao;
  private final AttachmentFileSizes sizes;
  private final TombstoneService tombstone;
  private final OpeningWriteSupport writes;
  private final UploadGuard uploads;
  private final StoredObjects stored;
  private final ObjectStore store;

  public AttachmentService(AttachmentDao dao, AttachmentFileSizes sizes, TombstoneService tombstone,
      OpeningWriteSupport writes, UploadGuard uploads, StoredObjects stored, ObjectStore store) {
    this.dao = dao;
    this.sizes = sizes;
    this.tombstone = tombstone;
    this.writes = writes;
    this.uploads = uploads;
    this.stored = stored;
    this.store = store;
  }

  /** MAINLINE('GET'): the tombstone (view security) then the list, with each object's size. */
  @Transactional(readOnly = true)
  public AttachmentViews.ListView list(long openingId, UserContext user) {
    tombstone.requireViewable(openingId, user);
    return load(openingId);
  }

  AttachmentViews.ListView load(long openingId) {
    List<AttachmentViews.Row> rows = dao.list(openingId).stream()
        .map(r -> new AttachmentViews.Row(r.fileId(), nz(r.description()), nz(r.name()),
            AttachmentFileSizes.kb(sizes.bytes(r.guid())), nz(r.mimeTypeCode()), nz(r.updateUserid()),
            r.revisionCount()))
        .toList();
    return new AttachmentViews.ListView(openingId, rows);
  }

  /**
   * Save. {@code fileId} null = a new attachment, otherwise an update of that
   * row ({@code req.revisionCount()} required). In legacy order: the form's
   * validators, the key-changed test, the write fence, the status lock, the
   * virus check, then the package's SAVE.
   */
  @Transactional
  public AttachmentViews.ListView save(long openingId, Long fileId, AttachmentViews.SaveRequest req,
      MultipartFile file, UserContext user) {
    boolean isNew = fileId == null;
    validate(req.description(), isNew, file);
    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    // isSaveEnabled: not RET / AMG (legacy disabled Save; refused here).
    if (statusIs(op, RET) || statusIs(op, AMG)) throw new BusinessRuleException(FORBIDDEN);
    boolean hasNewFile = file != null && file.getSize() > 0;
    ScannedUpload upload = hasNewFile ? uploads.check(file, UploadPolicy.OPENING_ATTACHMENT) : null;
    if (isNew) {
      insert(openingId, req.description(), upload, user);
    } else {
      if (req.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
      update(openingId, fileId, req.revisionCount(), req.description(), upload, user);
    }
    return load(openingId);
  }

  /**
   * The form validators for "Save", all reported together:
   * {@code descriptionRequired} ("Description is required.") and
   * {@code fileSizeValidator} for a new attachment ("The uploaded file was
   * empty." / "Uploaded attachments cannot be larger than 4 MB.";
   * {@code Results401AttachmentsForm.java:45-85}). The description over 120
   * bytes failed on the column (ORA-12899) in legacy; it gets the legacy
   * length message here.
   */
  static void validate(String description, boolean isNew, MultipartFile file) {
    Violations v = new Violations();
    if (description == null || description.isEmpty()) {
      v.add(RuleViolation.fieldError("description", "sil.error.usr.isrequired", "Description"));
    } else if (description.getBytes(StandardCharsets.UTF_8).length > MAX_DESCRIPTION_BYTES) {
      v.add(RuleViolation.fieldError("description", "results.web.error.invalid.length", "Description",
          String.valueOf(MAX_DESCRIPTION_BYTES)));
    }
    if (isNew) {
      long max = UploadPolicy.OPENING_ATTACHMENT.maxBytes();
      if (file == null || file.getSize() == 0) {
        v.add(RuleViolation.fieldError("file", "results.web.error.emptyFile"));
      } else if (file.getSize() > max) {
        v.add(RuleViolation.fieldError("file", "results.web.error.fileSize", String.valueOf(max / 1024 / 1024)));
      }
    }
    v.throwIfAny();
  }

  /**
   * New attachment: name cut to 50 keeping the extension, MIME code from the
   * extension, a new legacy GUID; object first, then {@code oa_seq} and the
   * row (GET_BLOB_FOR_UPDATE's insert).
   */
  void insert(long openingId, String description, ScannedUpload upload, UserContext user) {
    String name = AttachmentNames.legacy401Name(upload.fileName());
    String mime = dao.mimeTypeCode(AttachmentNames.extension(upload.fileName()));
    String guid = ObjectKeys.newLegacyGuid();
    stored.putForNewRow(guid, upload.content(), upload.contentType(), name);
    dao.insert(dao.nextFileId(), openingId, name, description, mime, guid, user);
  }

  /**
   * Update: the description, and with a new file its name. The MIME code is
   * the row's (legacy re-posted it from the list), or the new file's extension
   * when the row had none. A replacement file is stored under a new GUID that
   * the row then points to, and the old object is removed after the commit
   * (legacy overwrote the object in place, so a failed save could leave the
   * row describing a file it no longer had).
   */
  void update(long openingId, long fileId, long revisionCount, String description, ScannedUpload upload,
      UserContext user) {
    AttachmentDao.Row row = dao.find(openingId, fileId).stream().findFirst()
        .orElseThrow(() -> new BusinessRuleException(RevisionCheck.modified2()));
    String name = row.name();
    String code = row.mimeTypeCode();
    String newGuid = null;
    if (upload != null) {
      name = AttachmentNames.legacy401Name(upload.fileName());
      if (code == null || code.isEmpty()) code = AttachmentNames.extension(upload.fileName());
      newGuid = ObjectKeys.newLegacyGuid();
      stored.putForNewRow(newGuid, upload.content(), upload.contentType(), name);
    }
    dao.update(openingId, fileId, revisionCount, name, description, dao.mimeTypeCode(code), newGuid, user);
    if (newGuid != null && row.guid() != null) stored.deleteAfterCommit(row.guid());
  }

  /**
   * Delete (REMOVE): key-changed test, write fence, status lock (isDeleteEnabled:
   * not RET; AMG may delete), the locked delete, then the object after commit.
   */
  @Transactional
  public AttachmentViews.ListView delete(long openingId, long fileId, AttachmentViews.DeleteRequest req,
      UserContext user) {
    OpeningWriteContext op = writes.begin(openingId, req.keyCheck(), user);
    if (statusIs(op, RET)) throw new BusinessRuleException(FORBIDDEN);
    if (req.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
    AttachmentDao.Row row = dao.find(openingId, fileId).stream().findFirst()
        .orElseThrow(() -> new BusinessRuleException(RevisionCheck.modified2()));
    dao.delete(openingId, fileId, req.revisionCount());
    if (row.guid() != null) stored.deleteAfterCommit(row.guid());
    return load(openingId);
  }

  /**
   * View: the opening's view security, then the object under the row's GUID
   * with its name. The type is derived from the name (legacy used the stored
   * object's type, which it had set from the browser's).
   */
  @Transactional(readOnly = true)
  public AttachmentViews.Content open(long openingId, long fileId, UserContext user) {
    tombstone.requireViewable(openingId, user);
    AttachmentDao.Row row = dao.find(openingId, fileId).stream().findFirst()
        .orElseThrow(() -> new EntityNotFoundException(AttachmentViews.Row.class, "fileId", Long.toString(fileId)));
    String type = MediaTypeFactory.getMediaType(nz(row.name())).map(MediaType::toString)
        .orElse(MediaType.APPLICATION_OCTET_STREAM_VALUE);
    return new AttachmentViews.Content(nz(row.name()), type, store.get(row.guid()));
  }

  /** Legacy {@code isStringEqual(status, code, true, false, true)}: trimmed, case-sensitive. */
  static boolean statusIs(OpeningWriteContext op, String code) {
    return code.equals(op.openingStatusCode() == null ? "" : op.openingStatusCode().trim());
  }

  private static String nz(String s) {
    return s == null ? "" : s;
  }
}
