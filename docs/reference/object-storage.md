# Object storage (BC Gov object storage, S3-compatible)

Decision: uploads (submission files, attachments) are stored in **BC Gov object storage**
(S3-compatible), **not AWS S3**. We follow the approach used in `nr-fta`.

## Reference implementation (nr-fta)

| What | Where in `nr-fta` |
|------|-------------------|
| Store implementation | `backend/src/main/java/ca/bc/gov/nrs/fta/integration/S3DocumentStore.java` |
| Interface | `backend/src/main/java/ca/bc/gov/nrs/fta/integration/DocumentStore.java` |
| Unit tests (mocked `S3Client`/`S3Presigner`) | `backend/src/test/java/ca/bc/gov/nrs/fta/integration/S3DocumentStoreTest.java` |
| Config | `backend/src/main/resources/application.yml` (`fta.documents.s3.*`) |
| Maven deps | `backend/pom.xml`: `software.amazon.awssdk:s3` (excluding `netty-nio-client`) + `apache-client`, `awssdk.version` property |
| OpenShift wiring | `backend/openshift.deploy.yml`: GitHub secrets → template params → Secret → env (`S3_ENDPOINT`, `S3_BUCKET`, `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY`) |
| CI | `.github/workflows/merge.yml` passes `secrets.S3_*` to the deploy |

## Pattern to replicate

- AWS SDK v2 **synchronous** `S3Client` with the Apache HTTP client, used only as an S3 protocol
  client against the BC Gov endpoint:
  - `endpointOverride(S3_ENDPOINT)` and `forcePathStyle(true)` (path-style addressing);
  - region `ca-central-1` by default (a signing value only; required by SigV4);
  - `requestChecksumCalculation` / `responseChecksumValidation` = `WHEN_REQUIRED`, because
    S3-compatible stores do not all accept the SDK's default flexible checksums;
  - explicit connect (5 s) and socket (60 s) timeouts;
  - static credentials from env; never hard-coded.
- `S3Presigner` (path-style) for time-limited GET links. Objects are private; SigV4 caps
  presigned lifetime at 7 days, validated at startup.
- **Optional config**: with any of the four variables unset the app still starts, logs that the
  store is inactive, and every storage call fails with a message naming the missing variables.
- Error mapping: `S3Exception` → "storage refused (HTTP n)"; `SdkException` → "could not be
  reached"; both are wrapped in an integration exception that the API maps to a clean error.
- Object metadata carries domain ids; free text is URL-encoded, because metadata travels as
  US-ASCII headers.
- `Content-Disposition` set with the original filename, using an RFC 5987 UTF-8 filename when
  the name isn't ASCII.
- Stored names get a random component, so re-uploading the same filename never overwrites.
- The DB row records the object key (and/or stable path-style address); downloads stream
  through the API or use a short-lived presigned URL.

## RESULTS-specific application

- Config namespace `results.storage.s3.*`, using the same env var names as nr-fta (`S3_ENDPOINT`,
  `S3_BUCKET`, `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY`, `S3_REGION`, `S3_LINK_EXPIRY`).
- **Legacy's bucket and key convention.** `nr-results` `fileHandler/ObjectStorageHandler.java`
  (MinIO client) stores attachments (401 opening attachments, 108 FRPA, 505 standards proposals)
  and map images as **flat keys at the bucket root**: an uppercase, dash-less UUID
  (`UUID.randomUUID().toString().replace("-", "").toUpperCase()`), content type
  `application/octet-stream`, with the GUID recorded on the DB row (`*_MAP_IMAGE`, attachment
  tables). The bucket name came from the `object-storage-bucket` servlet init param.
- **New bucket (Q7):** each environment uses its own new bucket, not legacy's, configured through
  the GitHub secrets `S3_ENDPOINT`, `S3_BUCKET`, `S3_ACCESS_KEY_ID` and `S3_SECRET_ACCESS_KEY`
  (dev, test and prod), set with `scripts/setup-environments.sh`. Legacy's attachment
  objects are copied into it with their keys unchanged before go-live (docs/cutover.md P14).
- **Compatibility rule:** existing objects must stay readable after that copy (and after a copy back
  on rollback), so attachments keep the legacy convention: new objects use a flat uppercase-GUID
  key, and the GUID goes in the same column legacy uses.
  Unlike legacy, we set the real `Content-Type` and `Content-Disposition` (original filename).
- **Legacy defects not to copy:** a failed upload was ignored while the DB row still committed,
  and forest-cover delete removed S3 images before the DB delete. New order: put the object,
  then commit the row (deleting the orphan object if the commit fails); on delete, commit the
  DB change first, then remove the object.
- **New: submission files** (formerly kept only by ESF) need a new key space that can't collide
  with the flat GUIDs: `xml-submissions/<submission id>/<stored name>` (see docs/xml-submission.md for the layout).
- Do **not** reuse anything from `nr-resultsvc` `ObjectStorageHandler`: it contains a
  hard-coded credential for legacy's bucket.
