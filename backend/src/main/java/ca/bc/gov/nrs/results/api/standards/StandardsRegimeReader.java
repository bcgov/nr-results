package ca.bc.gov.nrs.results.api.standards;

import ca.bc.gov.nrs.results.api.exception.BusinessRuleException;
import ca.bc.gov.nrs.results.api.exception.RuleViolation;
import ca.bc.gov.nrs.results.api.opening.attachment.AttachmentFileSizes;
import ca.bc.gov.nrs.results.api.opening.stocking.view.Ssu310FspLink;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Attachment;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Header;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Layer;
import ca.bc.gov.nrs.results.api.standards.StandardsRegimeView.Layers;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Results505StdsProposalAction.handleGet (shared by RESULTS205 and RESULTS505): the regime, then the selected layer
 * and its preferred / acceptable species, then the attachment sizes from object storage
 * (docs/legacy/screens.md "RESULTS205 Standards Proposal", Data access). Read-only; RESULTS505 (phase 10) reuses it.
 */
@Service
public class StandardsRegimeReader {

  /** Legacy {@code sil.web.error.usr.noRecord} ("No records found.") when the regime does not exist. */
  public static final String NO_RECORD = "sil.web.error.usr.noRecord";

  static final Set<String> LAYER_CODES = Set.of("I", "1", "2", "3", "4");

  private final StandardsRegimeDao dao;
  private final AttachmentFileSizes sizes;

  public StandardsRegimeReader(StandardsRegimeDao dao, AttachmentFileSizes sizes) {
    this.dao = dao;
    this.sizes = sizes;
  }

  /** The header only (approval checks), or a 422 "No records found.". */
  @Transactional(readOnly = true)
  public Header header(long regimeId) {
    return dao.header(regimeId).orElseThrow(() -> new BusinessRuleException(RuleViolation.error(NO_RECORD)));
  }

  /** The header and the facts the button rules need (no layer, species or object-storage reads). */
  public record Facts(Header header, StandardsRegimeButtons.Regime regime) {
  }

  @Transactional(readOnly = true)
  public Facts facts(long regimeId) {
    Header h = header(regimeId);
    return new Facts(h, StandardsRegimeButtons.Regime.of(h, dao.orgUnits(regimeId), dao.clients(regimeId)));
  }

  /**
   * The full view.
   *
   * @param layerCode         the tab (TabLayerSingle / TabLayer1..4: I, 1..4); blank for the default layer
   * @param canFspAmendment   holds the {@code RESULTS_FSP_AMD_NUM} DB action (without it legacy linked amendment 0)
   */
  @Transactional(readOnly = true)
  public StandardsRegimeView read(long regimeId, String layerCode, boolean canFspAmendment) {
    Header header = header(regimeId);
    Layers layers = dao.layers(regimeId);
    String selected = layerCode == null || layerCode.isBlank() ? layers.defaultLayer() : layerCode.trim();
    if (!LAYER_CODES.contains(selected)) selected = layers.defaultLayer();
    Long layerId = layers.idFor(selected);
    Layer layer = dao.layer(regimeId, layerId, selected);

    List<Ssu310FspLink> fspLinks = dao.fspIds(regimeId).stream().map(fspId -> {
      Long amd = canFspAmendment ? dao.fspAmendmentNumber(fspId) : null;
      return new Ssu310FspLink(String.valueOf(fspId), amd == null ? "0" : String.valueOf(amd));
    }).toList();

    List<Attachment> attachments = dao.attachments(regimeId).stream()
        .map(a -> new Attachment(a.attachId(), a.name(), a.description(), a.mimeTypeCode(),
            AttachmentFileSizes.kb(sizes.bytes(a.guid())), a.revisionCount()))
        .toList();

    return new StandardsRegimeView(header, fspLinks, dao.orgUnits(regimeId), dao.clients(regimeId), attachments,
        dao.bgcZones(regimeId), layers, selected, layer, dao.species(layerId, "Y"), dao.species(layerId, "N"));
  }
}
