package ca.bc.gov.nrs.results.api.opening.delete;

import ca.bc.gov.nrs.results.api.audit.AuditEventRequest;
import ca.bc.gov.nrs.results.api.audit.AuditService;
import ca.bc.gov.nrs.results.api.opening.tombstone.TombstoneKeys;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport;
import ca.bc.gov.nrs.results.api.opening.write.OpeningWriteSupport.OpeningWriteContext;
import ca.bc.gov.nrs.results.api.opening.write.TombstoneKeyCheck;
import ca.bc.gov.nrs.results.api.storage.ObjectKeys;
import ca.bc.gov.nrs.results.api.storage.StoredObjects;
import java.util.LinkedHashSet;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RESULTS301 Delete: {@code Results301OpeningInquiryAction.handleDelete} ({@code performKeyChangedTest},
 * {@code MAINLINE('REMOVE')}, commit or roll back) with {@code RESULTS_301_OPENING_INQUIRY.MAINLINE('REMOVE')}
 * (nr-mof-db {@code PACKAGE_BODIES/V9.00797__RESULTS_301_OPENING_INQUIRY.sql:1153-1185}) and
 * {@code RESULTS_DELETE_OPENING} ({@link OpeningDeleteCascade}).
 *
 * <p>Order: key-changed test and {@code USER_CAN_UPDATE_OPENING} ({@link OpeningWriteSupport#begin}); the
 * button's enable rules; {@code VERIFY_DELETE} unless system admin; the DEL audit event (its row has no FK
 * to OPENING and is kept, so SIL56 can still find the deleted opening); the cascade. Stored objects of the
 * deleted attachment and map-image rows are removed only after commit (T5, R4).
 */
@Service
public class OpeningDeleteService {

  private static final Logger LOG = LoggerFactory.getLogger(OpeningDeleteService.class);

  private final OpeningWriteSupport writes;
  private final OpeningDeleteRules rules;
  private final OpeningDeleteCascade cascade;
  private final AuditService audit;
  private final StoredObjects objects;

  public OpeningDeleteService(OpeningWriteSupport writes, OpeningDeleteRules rules, OpeningDeleteCascade cascade,
      AuditService audit, StoredObjects objects) {
    this.writes = writes;
    this.rules = rules;
    this.cascade = cascade;
    this.audit = audit;
    this.objects = objects;
  }

  @Transactional
  public void delete(long openingId, OpeningDeleteRequest request, OpeningDeleteRules.Caller caller) {
    TombstoneKeyCheck keyCheck = request == null ? null : request.keyCheck();
    OpeningWriteContext op = writes.begin(openingId, keyCheck, caller.user());
    rules.assertDeleteEnabled(openingId, op.openingStatusCode(), caller);
    if (!caller.systemAdmin()) {
      rules.verifyDelete(openingId);
    }
    audit.startEvent(AuditEventRequest.forOpening(openingId, "DEL", deletedDescription(keyCheck.loaded()),
        caller.user().userId()).withOpeningStatus(op.openingStatusCode()));
    List<String> keys = cascade.delete(openingId, request.revisionCount(), caller.user());
    for (String key : new LinkedHashSet<>(keys)) {
      if (ObjectKeys.isLegacyGuid(key)) {
        objects.deleteAfterCommit(key);
      } else {
        LOG.warn("Opening {} delete: not removing object with unexpected key {}", openingId, key);
      }
    }
  }

  /**
   * The DEL event text, exactly as MAINLINE('REMOVE') built it from the form's tombstone values (note
   * legacy's spacing and the missing space before "Licence #"). Empty values concatenate as nothing,
   * as Oracle NULLs did.
   */
  static String deletedDescription(TombstoneKeys k) {
    TombstoneKeys t = k == null ? TombstoneKeys.EMPTY : k;
    return "Opening is deleted : Opening # = " + t.openingNumber1() + " " + t.openingNumber2()
        + " " + t.openingNumber3() + " " + t.openingNumber4() + " ,Admin District # = " + t.orgUnitNo()
        + " ,  Licensee = " + t.clientNumber() + " " + t.clientLocnCode() + "Licence # = " + t.forestFileId()
        + ",  Cutting permit = " + t.cuttingPermitId() + ", Timber Mark = " + t.timberMark()
        + " , Cut Block = " + t.cutBlockId();
  }
}
