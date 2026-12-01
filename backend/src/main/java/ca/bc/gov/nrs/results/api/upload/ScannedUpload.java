package ca.bc.gov.nrs.results.api.upload;

/**
 * An upload that passed the gate: not empty, within its size limit, and clean.
 *
 * @param fileName    the client's file name, path parts and control characters removed
 * @param contentType content type guessed from the name (legacy stored all as octet-stream)
 * @param content     the bytes
 */
public record ScannedUpload(String fileName, String contentType, byte[] content) {

  public long size() {
    return content.length;
  }
}
