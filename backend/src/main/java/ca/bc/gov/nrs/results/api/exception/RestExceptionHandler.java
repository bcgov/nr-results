package ca.bc.gov.nrs.results.api.exception;

import ca.bc.gov.nrs.results.api.exception.errors.ApiError;
import ca.bc.gov.nrs.results.api.exception.errors.ApiRuleError;
import ca.bc.gov.nrs.results.api.exception.errors.ApiSubError;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.context.MessageSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import static org.springframework.http.HttpStatus.*;

/**
 * The type Rest exception handler.
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@ControllerAdvice
public class RestExceptionHandler extends ResponseEntityExceptionHandler {

  /**
   * The constant log.
   */
  private static final Logger log = LoggerFactory.getLogger(RestExceptionHandler.class);

  /**
   * Friendly fallback returned to the client whenever the real cause is
   * technical (raw Oracle/SQL text, a stack trace, an unmapped proc code).
   * The specifics are logged server-side; the UI only ever sees this.
   */
  private static final String GENERIC_ERROR_MESSAGE =
      "An unexpected error occurred. Please try again later.";

  /**
   * Handle http message not readable response entity.
   *
   * @param ex      the ex
   * @param headers the headers
   * @param status  the status
   * @param request the request
   * @return the response entity
   */
  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    String error = "Malformed JSON request";
    log.error("{} ", error, ex);
    return buildResponseEntity(new ApiError(BAD_REQUEST, error, ex));
  }

  /**
   * Build response entity response entity.
   *
   * @param apiError the api error
   * @return the response entity
   */
  private ResponseEntity<Object> buildResponseEntity(ApiError apiError) {
    return new ResponseEntity<>(apiError, apiError.getStatus());
  }

  /**
   * Handles EntityNotFoundException. Created to encapsulate errors with more detail than jakarta.persistence.EntityNotFoundException.
   *
   * @param ex the EntityNotFoundException
   * @return the ApiError object
   */
  @ExceptionHandler(EntityNotFoundException.class)
  protected ResponseEntity<Object> handleEntityNotFound(
      EntityNotFoundException ex) {
    ApiError apiError = new ApiError(NOT_FOUND);
    apiError.setMessage(ex.getMessage());
    log.info("{} ", apiError.getMessage(), ex);
    return buildResponseEntity(apiError);
  }

  /**
   * Handles IllegalArgumentException
   *
   * @param ex the InvalidParameterException
   * @return the ApiError object
   */
  @ExceptionHandler(IllegalArgumentException.class)
  protected ResponseEntity<Object> handleInvalidParameter(IllegalArgumentException ex) {
    ApiError apiError = new ApiError(BAD_REQUEST);
    apiError.setMessage(ex.getMessage());
    log.error("{} ", apiError.getMessage(), ex);
    return buildResponseEntity(apiError);
  }

  /**
   * Handles IllegalArgumentException
   *
   * @param ex the InvalidParameterException
   * @return the ApiError object
   */
  @ExceptionHandler(PreConditionFailedException.class)
  protected ResponseEntity<Object> handlePreConditionFailed(PreConditionFailedException ex) {
    ApiError apiError = new ApiError(PRECONDITION_FAILED);
    apiError.setMessage(ex.getMessage());
    log.error("{} ", apiError.getMessage(), ex);
    return buildResponseEntity(apiError);
  }

  /**
   * Handles ConflictFoundException
   *
   * @param ex the ConflictFoundException
   * @return the ApiError object
   */
  @ExceptionHandler(ConflictFoundException.class)
  protected ResponseEntity<Object> handleConflictFound(ConflictFoundException ex) {
    ApiError apiError = new ApiError(CONFLICT);
    apiError.setMessage(ex.getMessage());
    log.error("{} ", apiError.getMessage(), ex);
    return buildResponseEntity(apiError);
  }

  /**
   * Handles InvalidParameterException
   *
   * @param ex the InvalidParameterException
   * @return the ApiError object
   */
  @ExceptionHandler(InvalidParameterException.class)
  protected ResponseEntity<Object> handleInvalidParameter(InvalidParameterException ex) {
    ApiError apiError = new ApiError(BAD_REQUEST);
    apiError.setMessage(ex.getMessage());
    log.error("{} ", apiError.getMessage(), ex);
    return buildResponseEntity(apiError);
  }

  /**
   * Handles MethodArgumentNotValidException. Triggered when an object fails @Valid validation.
   *
   * @param ex      the MethodArgumentNotValidException that is thrown when @Valid validation fails
   * @param headers HttpHeaders
   * @param status  HttpStatus
   * @param request WebRequest
   * @return the ApiError object
   */
  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    ApiError apiError = new ApiError(BAD_REQUEST);
    apiError.setMessage("Validation error");
    apiError.addValidationErrors(ex.getBindingResult().getFieldErrors());
    apiError.addValidationError(ex.getBindingResult().getGlobalErrors());
    log.error("{} ", apiError.getMessage(), ex);
    return buildResponseEntity(apiError);
  }

  /**
   * Handles EntityNotFoundException. Created to encapsulate errors with more detail than jakarta.persistence.EntityNotFoundException.
   *
   * @param ex the EntityNotFoundException
   * @return the ApiError object
   */
  @ExceptionHandler(InvalidPayloadException.class)
  protected ResponseEntity<Object> handleInvalidPayload(
      InvalidPayloadException ex) {
    log.error("", ex);
    return buildResponseEntity(ex.getError());
  }

  /**
   * Handles VirusDetectedException — a throw-style upload rejection from
   * the virus scanner (infected file, or scanner unavailable under a
   * fail-closed policy). Maps to 422 (UNPROCESSABLE_ENTITY) with the
   * rejection's user-facing message as the body.
   */
  @ExceptionHandler(VirusDetectedException.class)
  protected ResponseEntity<Object> handleVirusDetected(VirusDetectedException ex) {
    ApiError apiError = new ApiError(UNPROCESSABLE_ENTITY);
    apiError.setMessage(ex.getMessage());
    log.warn("Upload rejected by virus scanner ({}): {}",
        ex.getRejection().code(), ex.getMessage());
    return buildResponseEntity(apiError);
  }

  private final MessageSource messageSource;

  public RestExceptionHandler(MessageSource messageSource) {
    this.messageSource = messageSource;
  }

  /**
   * Business-rule failures (legacy {@code key~E|~W} errors) as 422, with each
   * violation's legacy message text resolved from the bundles. The first
   * message is also the top-level message so a simple toast shows something
   * meaningful. An unknown key renders the way legacy rendered it
   * ("System Error. Contact Support.&lt;key&gt;") so gaps are visible, not silent.
   */
  /**
   * Object storage failures: missing object 404, storage not configured 503,
   * anything else 502. Only the safe message is returned; the cause is logged.
   */
  @ExceptionHandler(ca.bc.gov.nrs.results.api.storage.StorageException.class)
  protected ResponseEntity<Object> handleStorage(ca.bc.gov.nrs.results.api.storage.StorageException ex) {
    var status = ex instanceof ca.bc.gov.nrs.results.api.storage.StorageException.NotFound ? NOT_FOUND
        : ex instanceof ca.bc.gov.nrs.results.api.storage.StorageException.NotConfigured ? SERVICE_UNAVAILABLE
        : BAD_GATEWAY;
    log.warn("Object storage: {}", ex.getMessage(), ex.getCause());
    ApiError apiError = new ApiError(status);
    apiError.setMessage(ex.getMessage());
    return buildResponseEntity(apiError);
  }

  /** An audited value too long for the legacy audit trail (register R19). */
  @ExceptionHandler(ca.bc.gov.nrs.results.api.audit.AuditValueTooLongException.class)
  protected ResponseEntity<Object> handleAuditTooLong(ca.bc.gov.nrs.results.api.audit.AuditValueTooLongException ex) {
    log.warn(ex.getMessage());
    ApiError apiError = new ApiError(UNPROCESSABLE_ENTITY);
    apiError.setMessage(ex.getMessage());
    return buildResponseEntity(apiError);
  }

  @ExceptionHandler(BusinessRuleException.class)
  protected ResponseEntity<Object> handleBusinessRule(BusinessRuleException ex) {
    return ruleResponse(ex, UNPROCESSABLE_ENTITY);
  }

  /**
   * A report run refused for its prompts (missing required value, bad number/date, value not in
   * the list): the business-rule body (legacy message keys, field = prompt name) as 400.
   */
  @ExceptionHandler(ca.bc.gov.nrs.results.api.report.ReportPromptException.class)
  protected ResponseEntity<Object> handleReportPrompt(ca.bc.gov.nrs.results.api.report.ReportPromptException ex) {
    return ruleResponse(ex, BAD_REQUEST);
  }

  /** An unknown report (or prompt) id. */
  @ExceptionHandler(ReportNotFoundException.class)
  protected ResponseEntity<Object> handleReportNotFound(ReportNotFoundException ex) {
    ApiError apiError = new ApiError(NOT_FOUND);
    apiError.setMessage(ex.getMessage());
    log.info("{}", ex.getMessage());
    return buildResponseEntity(apiError);
  }

  /** A report that failed to compile, fill or export: logged in full, a generic message to the client. */
  @ExceptionHandler(ReportGenerationException.class)
  protected ResponseEntity<Object> handleReportGeneration(ReportGenerationException ex) {
    log.error("Report failed: {}", ex.getMessage(), ex);
    ApiError apiError = new ApiError(INTERNAL_SERVER_ERROR);
    apiError.setMessage("The report could not be produced. Please try again later.");
    return buildResponseEntity(apiError);
  }

  private ResponseEntity<Object> ruleResponse(BusinessRuleException ex, org.springframework.http.HttpStatus status) {
    ApiError apiError = new ApiError(status);
    List<ApiSubError> subErrors = new ArrayList<>();
    for (RuleViolation v : ex.getViolations()) {
      String text = messageSource.getMessage(v.key(), v.args().toArray(),
          "System Error. Contact Support." + v.key(), Locale.CANADA);
      subErrors.add(new ApiRuleError(v.key(), v.severity().name(), v.field(), text));
    }
    apiError.setSubErrors(subErrors);
    apiError.setMessage(subErrors.isEmpty() ? GENERIC_ERROR_MESSAGE
        : ((ApiRuleError) subErrors.get(0)).message());
    log.info("Business rule violation(s): {}", ex.getViolations());
    return buildResponseEntity(apiError);
  }


  /**
   * Catch-all for any Spring data-access failure that isn't wrapped as a
   * StoredProcedureException — e.g. a DataIntegrityViolationException from
   * ORA-01438 (value larger than column precision) raised straight out of
   * JdbcTemplate. Without this, Spring's default handler leaks the raw
   * Oracle/SQL text to the client. We log the full cause and return a
   * generic 500.
   */
  @ExceptionHandler(org.springframework.dao.DataAccessException.class)
  protected ResponseEntity<Object> handleDataAccessError(
      org.springframework.dao.DataAccessException ex) {
    log.error("Database access error", ex);
    ApiError apiError = new ApiError(INTERNAL_SERVER_ERROR);
    apiError.setMessage(GENERIC_ERROR_MESSAGE);
    return buildResponseEntity(apiError);
  }

  // MaxUploadSizeExceededException, MultipartException, MissingServletRequest{Part,Parameter}Exception
  // are all already handled by the parent ResponseEntityExceptionHandler in
  // Spring 6+ — declaring local @ExceptionHandlers causes
  // "Ambiguous @ExceptionHandler method mapped" boot-time bean-init failures.
  // The parent returns ProblemDetail/ErrorResponse JSON bodies which are
  // sufficient for surfacing the cause to the client; if we ever need richer
  // payloads, override the protected handle*() methods on the parent rather
  // than re-declaring @ExceptionHandler annotations.

}
