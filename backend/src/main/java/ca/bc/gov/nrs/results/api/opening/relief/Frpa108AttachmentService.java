package ca.bc.gov.nrs.results.api.opening.relief;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.EntityNotFoundException;
import ca.bc.gov.nrs.results.api.opening.attachment.AttachmentNames;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.AppRow;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Dao.AttachmentRow;
import ca.bc.gov.nrs.results.api.opening.relief.Frpa108Views.View;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneService;
import ca.bc.gov.nrs.results.api.opening.write.RevisionCheck;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.storage.ObjectKeys;
import ca.bc.gov.nrs.results.api.storage.ObjectStore;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import ca.bc.gov.nrs.results.api.upload.ScannedUpload;
import ca.bc.gov.nrs.results.api.upload.UploadGuard;
import ca.bc.gov.nrs.results.api.upload.UploadPolicy;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * RESULTS108 attachments ({@code RESULTS_FRPA_ATTACHMENT}; content in object storage under the row's GUID, the
 * S3-key package version V202610091457.22; {@code Results108FRPAAppAction.handleSaveAttachment /
 * handleDeleteAttachment / handleViewAttachment}). Same object/row ordering as RESULTS401 (register T5): a new object
 * is stored before its row and removed on rollback; a replaced or deleted row's object goes after the commit.
 */
@Service
public class Frpa108AttachmentService {

  private final Frpa108Service screen;
  private final Frpa108Dao dao;
  private final TombstoneService tombstones;
  private final UploadGuard uploads;
  private final StoredObjects stored;
  private final ObjectStore store;

  public Frpa108AttachmentService(Frpa108Service screen, Frpa108Dao dao, TombstoneService tombstones,
      UploadGuard uploads, StoredObjects stored, ObjectStore store) {
    this.screen = screen;
    this.dao = dao;
    this.tombstones = tombstones;
    this.uploads = uploads;
    this.stored = stored;
    this.store = store;
  }

  /**
   * Save Attachment ({@code attachmentId} null = new): the form validators (empty file, 5 at most, invalid
   * characters; description required and 120 bytes, S-items), key test, write fence, {@code
   * getSaveActivityIsEnabled} (application in DFT, roles), the virus check, then the row and the object. The name is
   * legacy's (cut to 50 keeping the extension) and the MIME code the extension looked up in MIME_TYPE_CODE.
   */
  @Transactional
  public View save(long openingId, long applicationId, Long attachmentId, Frpa108Views.AttachmentRequest req,
      MultipartFile file, UserContext user) {
    boolean isNew = attachmentId == null;
    AppRow app = screen.application(openingId, applicationId);
    long size = file == null ? 0 : file.getSize();
    Frpa108Rules.attachment(req.description(), isNew, size, dao.attachments(applicationId).size()).throwIfAny();
    Frpa108Service.Ctx ctx = screen.maintain(openingId, req.keyCheck(), user);
    if (!Frpa108Service.DFT.equals(app.statusCode())) throw Frpa108Service.forbidden();
    ScannedUpload upload = size > 0 ? uploads.check(file, UploadPolicy.FRPA_ATTACHMENT) : null;
    if (isNew) {
      String name = AttachmentNames.legacy401Name(upload.fileName());
      String guid = ObjectKeys.newLegacyGuid();
      stored.putForNewRow(guid, upload.content(), upload.contentType(), name);
      dao.insertAttachment(applicationId, name, req.description(),
          dao.mimeTypeCode(AttachmentNames.extension(upload.fileName())), guid, user);
    } else {
      AttachmentRow row = row(applicationId, attachmentId);
      if (req.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
      String name = row.name();
      String mime = row.mimeTypeCode();
      String newGuid = null;
      if (upload != null) {
        name = AttachmentNames.legacy401Name(upload.fileName());
        mime = AttachmentNames.extension(upload.fileName());
        newGuid = ObjectKeys.newLegacyGuid();
        stored.putForNewRow(newGuid, upload.content(), upload.contentType(), name);
      }
      dao.updateAttachment(applicationId, attachmentId, req.revisionCount(), name, req.description(),
          dao.mimeTypeCode(mime), newGuid, user);
      if (newGuid != null && row.guid() != null && !row.guid().isEmpty()) stored.deleteAfterCommit(row.guid());
    }
    return screen.load(ctx.tombstone(), applicationId, List.of(screen.info(Frpa108Service.SAVE_SUCCESS)));
  }

  /** Delete Attachment ({@code REMOVE_ATTACHMENT}): {@code getSaveIsEnabled}, revision-checked; object after commit. */
  @Transactional
  public View delete(long openingId, long applicationId, long attachmentId, Frpa108Views.DeleteRequest req,
      UserContext user) {
    Frpa108Service.Ctx ctx = screen.maintain(openingId, req.keyCheck(), user);
    AppRow app = screen.application(openingId, applicationId);
    if (!Frpa108Service.DFT.equals(app.statusCode()) && !app.statusCode().isEmpty()) {
      throw Frpa108Service.forbidden();
    }
    AttachmentRow row = row(applicationId, attachmentId);
    if (req.revisionCount() == null) throw new BusinessRuleException(RevisionCheck.modified2());
    dao.deleteAttachment(applicationId, attachmentId, req.revisionCount());
    if (row.guid() != null && !row.guid().isEmpty()) stored.deleteAfterCommit(row.guid());
    return screen.load(ctx.tombstone(), applicationId, List.of(screen.info(Frpa108Service.DELETE_SUCCESS)));
  }

  /** View: the opening's view security, then the object under the row's GUID (none: not found, legacy 404.jsp). */
  @Transactional(readOnly = true)
  public Frpa108Views.AttachmentContent open(long openingId, long applicationId, long attachmentId, UserContext user) {
    tombstones.requireViewable(openingId, user);
    screen.application(openingId, applicationId);
    AttachmentRow row = dao.attachment(applicationId, attachmentId);
    if (row == null || row.guid() == null || row.guid().isEmpty()) {
      throw new EntityNotFoundException(Frpa108Views.Attachment.class, "attachmentId", Long.toString(attachmentId));
    }
    String type = MediaTypeFactory.getMediaType(row.name()).map(MediaType::toString)
        .orElse(MediaType.APPLICATION_OCTET_STREAM_VALUE);
    return new Frpa108Views.AttachmentContent(row.name(), type, store.get(row.guid()));
  }

  private AttachmentRow row(long applicationId, long attachmentId) {
    AttachmentRow row = dao.attachment(applicationId, attachmentId);
    if (row == null) {
      throw new BusinessRuleException(RevisionCheck.modified("RESULTS_108_FRPA_APP", "CHANGE_ATTACHMENT",
          "RESULTS_FRPA_ATTACHMENT"));
    }
    return row;
  }
}
