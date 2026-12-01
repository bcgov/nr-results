package ca.bc.gov.nrs.results.api.inbox;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.inbox.approval.AmalgamationApprover;
import ca.bc.gov.nrs.results.api.inbox.approval.ApprovalOutcome;
import ca.bc.gov.nrs.results.api.inbox.approval.InboxPreApproval;
import ca.bc.gov.nrs.results.api.inbox.approval.PreviewKey;
import ca.bc.gov.nrs.results.api.inbox.approval.ReliefApprover;
import ca.bc.gov.nrs.results.api.inbox.approval.StandardsApprover;
import ca.bc.gov.nrs.results.api.opening.relief.ReliefApproval;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeDecisions;
import ca.bc.gov.nrs.results.api.opening.amalgamation.Amg210Service;
import ca.bc.gov.nrs.results.api.security.UserContext;
import ca.bc.gov.nrs.results.api.struct.v1.UiMessage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The RESULTS201 row actions and Approve Selected ({@code Results201InboxSrchAction} handleChange, handleApprove,
 * handleReject, handleDelete, handlePreApprove, handleBatchApprove; docs/legacy/screens.md "RESULTS201 Inbox
 * Search", Buttons / actions). Each action is one transaction, as legacy committed each store call; Approve
 * Selected commits each item on its own and goes on after a failure, collecting each item's messages.
 *
 * <p>Fixed (register): Accept runs ACCEPT of the draft (legacy's popup posted "Approve", a no-op for an
 * Opening row); Pre-Approve works (legacy's popup raised a JavaScript ReferenceError).
 */
@Service
public class Inbox201ActionService {

  private static final Logger LOG = LoggerFactory.getLogger(Inbox201ActionService.class);

  static final Set<String> TYPES = Set.of(Inbox201Row.OPENING, Inbox201Row.AMENDMENT, Inbox201Row.AMALGAMATE,
      Inbox201Row.STANDARDS, Inbox201Row.RELIEF);
  /** New keys (results.properties) for the paths whose ports are not available here. */
  static final String NOT_AVAILABLE = "results.inbox.action.unavailable";
  static final String PREAPPROVE_NOT_ALLOWED = "results.inbox.preapprove.not.allowed";
  static final String WRONG_TYPE = "results.inbox.action.type";

  private final AmendmentWorkflow workflow;
  private final InboxPreApproval preApproval;
  private final Inbox201ActionDao dao;
  private final Inbox201SearchService search;
  private final ObjectProvider<AmalgamationApprover> amalgamations;
  private final ObjectProvider<StandardsApprover> standards;
  private final ObjectProvider<ReliefApprover> reliefs;
  private final ObjectProvider<Amg210Service> amalgamationRejects;
  private final ObjectProvider<StandardsRegimeDecisions> standardsRejects;
  private final ObjectProvider<ReliefApproval> reliefRejects;
  private final TransactionTemplate tx;
  private final MessageSource messages;

  public Inbox201ActionService(AmendmentWorkflow workflow, InboxPreApproval preApproval, Inbox201ActionDao dao,
      Inbox201SearchService search, ObjectProvider<AmalgamationApprover> amalgamations,
      ObjectProvider<StandardsApprover> standards, ObjectProvider<ReliefApprover> reliefs,
      ObjectProvider<Amg210Service> amalgamationRejects,
      ObjectProvider<StandardsRegimeDecisions> standardsRejects, ObjectProvider<ReliefApproval> reliefRejects,
      PlatformTransactionManager txManager,
      MessageSource messages) {
    this.workflow = workflow;
    this.preApproval = preApproval;
    this.dao = dao;
    this.search = search;
    this.amalgamations = amalgamations;
    this.standards = standards;
    this.reliefs = reliefs;
    this.amalgamationRejects = amalgamationRejects;
    this.standardsRejects = standardsRejects;
    this.reliefRejects = reliefRejects;
    this.tx = new TransactionTemplate(txManager);
    this.messages = messages;
  }

  /** Accept (Opening + DFT): ACCEPT, DFT → APP. */
  public Inbox201ActionResult accept(Inbox201Item item, UserContext user) {
    requireType(item, Inbox201Row.OPENING);
    boolean systemAdmin = search.caller(user, false).systemAdmin();
    return Inbox201ActionResult.of(inTx(() -> workflow.acceptDraft(item.openingId(), item.opRevisionCount(),
        systemAdmin, user)));
  }

  /**
   * Submit: Amendment + AMD (SUBMIT), or a DFT Standards row ({@code handleSubmitStandards}: the RESULTS505 port's
   * {@code RESULTS_505_STDS_PROPOSAL.SUBMIT} with the stored revision).
   */
  public Inbox201ActionResult submit(Inbox201Item item, UserContext user) {
    if (item != null && Inbox201Row.STANDARDS.equals(item.inboxType())) {
      StandardsRegimeDecisions std = approver(standardsRejects, "Standards");
      return Inbox201ActionResult.of(inTx(() -> outcome(std.submit(required(item.standardsId()), user))));
    }
    requireType(item, Inbox201Row.AMENDMENT);
    return Inbox201ActionResult.of(inTx(() -> workflow.submitAmendment(item.openingId(), item.opRevisionCount(),
        user)));
  }

  /** Delete (Opening + DFT): REMOVE. */
  public Inbox201ActionResult delete(Inbox201Item item, UserContext user) {
    requireType(item, Inbox201Row.OPENING);
    return Inbox201ActionResult.of(inTx(() -> workflow.removeDraft(item.openingId(), item.opRevisionCount(),
        user)));
  }

  /** Approve (row): by type, in its own transaction ({@code handleApprove}). */
  public Inbox201ActionResult approve(Inbox201Item item, UserContext user) {
    requireKnownType(item);
    return Inbox201ActionResult.of(inTx(() -> approveOne(item, user)));
  }

  /**
   * Approve Selected ({@code handleBatchApprove}): each item approved by type in its own transaction; a failure
   * rolls back that item only and the next one is tried; every item's messages are kept, in order.
   */
  public Inbox201ActionResult approveSelected(List<Inbox201Item> items, UserContext user) {
    List<UiMessage> all = new ArrayList<>();
    List<Inbox201ActionResult.ItemResult> results = new ArrayList<>();
    for (Inbox201Item item : items == null ? List.<Inbox201Item>of() : items) {
      List<UiMessage> msgs;
      boolean ok;
      try {
        requireKnownType(item);
        msgs = inTx(() -> approveOne(item, user));
        ok = true;
      } catch (BusinessRuleException e) {
        msgs = e.getViolations().stream().map(v -> UiMessage.error(item.label() + ": " + text(v))).toList();
        ok = false;
      } catch (RuntimeException e) {
        LOG.error("Approve Selected: {} failed", item.label(), e);
        msgs = List.of(UiMessage.error(item.label() + ": " + text(RuleViolation.error("sil.web.exception.trace",
            "", ""))));
        ok = false;
      }
      all.addAll(msgs);
      results.add(new Inbox201ActionResult.ItemResult(item, ok, msgs));
    }
    return new Inbox201ActionResult(all, results);
  }

  /**
   * Not Approve: validators, then REJECT of an Amendment, or the RESULTS210 port's reject of an Amalgamate row
   * ({@code handleAmalgamationReject}), or the RESULTS205 port's reject of a Standards row
   * ({@code handleStandardsReject}). or the RESULTS108 port's reject of a Relief row
   * ({@code handleReliefReject}).
   */
  public Inbox201ActionResult reject(Inbox201Item item, String rejectReason, UserContext user) {
    requireKnownType(item);
    if (Inbox201Row.AMALGAMATE.equals(item.inboxType())) {
      Amg210Service amg = approver(amalgamationRejects, "Amalgamate");
      return Inbox201ActionResult.of(inTx(() -> outcome(amg.reject(required(item.amalgamationId()),
          rejectReason, user))));
    }
    if (Inbox201Row.STANDARDS.equals(item.inboxType())) {
      StandardsRegimeDecisions std = approver(standardsRejects, "Standards");
      return Inbox201ActionResult.of(inTx(() -> outcome(std.reject(required(item.standardsId()),
          rejectReason, user))));
    }
    if (Inbox201Row.RELIEF.equals(item.inboxType())) {
      ReliefApproval relief = approver(reliefRejects, "Relief");
      return Inbox201ActionResult.of(inTx(() -> outcome(relief.reject(required(item.reliefApplicationId()),
          rejectReason, user))));
    }
    if (!Inbox201Row.AMENDMENT.equals(item.inboxType())) {
      throw new BusinessRuleException(RuleViolation.error(NOT_AVAILABLE, "Not Approve", item.inboxType()));
    }
    return Inbox201ActionResult.of(inTx(() -> workflow.rejectAmendment(item.openingId(), item.opRevisionCount(),
        rejectReason, user)));
  }

  /**
   * Pre-Approve ({@code handlePreApprove}): {@code RESULTS_INBOX_PREVIEW_PKG.MAINLINE('SAVE')} with the type's
   * key. Server-side (S-items) the button's visibility rule: the caller cannot approve, the item is SUB or AMG,
   * and one of its districts is the caller's org unit. No success message (legacy).
   */
  public Inbox201ActionResult preApprove(Inbox201Item item, String comment, UserContext user) {
    requireKnownType(item);
    Inbox201ButtonRules.Caller caller = search.caller(user, false);
    Inbox201ActionDao.ItemState state = dao.state(item);
    boolean districtOk = state != null && user.orgUnitNo() != null && state.districts().contains(user.orgUnitNo());
    if (caller.can().test(Inbox201ButtonRules.SCREEN + "/Approve") || state == null
        || !Inbox201ButtonRules.SUB_OR_AMG.contains(state.status()) || !districtOk) {
      throw new BusinessRuleException(RuleViolation.error(PREAPPROVE_NOT_ALLOWED));
    }
    PreviewKey key = switch (item.inboxType()) {
      case Inbox201Row.AMENDMENT -> PreviewKey.amendment(item.openingId(), item.amendmentNumber());
      case Inbox201Row.AMALGAMATE -> PreviewKey.amalgamation(item.amalgamationId());
      case Inbox201Row.STANDARDS -> PreviewKey.standards(item.standardsId());
      case Inbox201Row.RELIEF -> PreviewKey.relief(item.reliefApplicationId());
      default -> throw new BusinessRuleException(RuleViolation.error(WRONG_TYPE, item.inboxType()));
    };
    inTx(() -> {
      preApproval.preApprove(key, comment, user);
      return List.of();
    });
    return Inbox201ActionResult.of(List.of());
  }

  /** {@code handleApprove} dispatch (no transaction of its own: the caller's). */
  List<UiMessage> approveOne(Inbox201Item item, UserContext user) {
    return switch (item.inboxType()) {
      case Inbox201Row.AMENDMENT -> workflow.approveAmendment(required(item.openingId()), item.opRevisionCount(),
          user);
      case Inbox201Row.AMALGAMATE -> outcome(approver(amalgamations, "Amalgamate")
          .approve(required(item.amalgamationId()), user));
      case Inbox201Row.STANDARDS -> outcome(approver(standards, "Standards")
          .approve(required(item.standardsId()), user));
      case Inbox201Row.RELIEF -> outcome(approver(reliefs, "Relief")
          .approve(required(item.reliefApplicationId()), user));
      // Legacy: an Opening row matched no branch (no-op). The fixed Accept has its own endpoint.
      default -> throw new BusinessRuleException(RuleViolation.error(WRONG_TYPE, item.inboxType()));
    };
  }

  private <T> T approver(ObjectProvider<T> p, String type) {
    T a = p.getIfAvailable();
    if (a == null) throw new BusinessRuleException(RuleViolation.error(NOT_AVAILABLE, "Approve", type));
    return a;
  }

  private List<UiMessage> outcome(ApprovalOutcome o) {
    return o.messages().stream().map(v -> v.severity() == RuleViolation.Severity.ERROR
        ? UiMessage.error(text(v)) : UiMessage.info(text(v))).toList();
  }

  private List<UiMessage> inTx(java.util.function.Supplier<List<UiMessage>> work) {
    List<UiMessage> r = tx.execute(s -> work.get());
    return r == null ? List.of() : r;
  }

  private static long required(Long id) {
    if (id == null) throw new BusinessRuleException(RuleViolation.error(AmendmentWorkflow.MODIFIED_INBOX));
    return id;
  }

  private static void requireKnownType(Inbox201Item item) {
    if (item == null || !TYPES.contains(item.inboxType())) {
      throw new BusinessRuleException(RuleViolation.error(WRONG_TYPE, item == null ? "" : String.valueOf(
          item.inboxType())));
    }
  }

  private static void requireType(Inbox201Item item, String type) {
    requireKnownType(item);
    if (!type.equals(item.inboxType()) || item.openingId() == null) {
      throw new BusinessRuleException(RuleViolation.error(WRONG_TYPE, item.inboxType()));
    }
  }

  private String text(RuleViolation v) {
    return messages.getMessage(v.key(), v.args().toArray(), "System Error. Contact Support." + v.key(),
        Locale.CANADA);
  }
}
