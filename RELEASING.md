# Releasing qaechi-java

[한국어](RELEASING.ko.md)

Every module is released together, with one version, to Maven Central as `io.github.qaechi:*`.

## How a release happens

1. Pull requests are squash-merged with a Conventional Commit title (`feat:`, `fix:`, ...).
2. release-please keeps a **`chore(main): release x.y.z`** pull request open. It sets the version
   in every `pom.xml` (the parent, the modules' parent version, and the versions pinned in
   `qaechi-bom` between its `x-release-please` markers) and writes `CHANGELOG.md`.
3. Merging it tags `vx.y.z`, creates the GitHub release and runs
   [`publish.yml`](.github/workflows/publish.yml) in the environment `maven-central`, which needs a
   reviewer's approval. That job:
   - builds every module with the sources and javadoc jars and a CycloneDX SBOM;
   - signs every file with the release key;
   - uploads one deployment to the Central Portal and waits until the portal has validated it;
   - checks the bundle (`scripts/check_bundle.py`) and attaches the jars and the bundle to the
     GitHub release, with a build provenance attestation.
4. release-please then opens **`chore(main): release x.y.(z+1)-SNAPSHOT`**. Merge it so main builds
   a SNAPSHOT again.

Every pull request also builds the bundle at the next release version, signed with a throwaway key,
and runs the same checks (CI job `bundle`), so a missing javadoc jar or POM field shows up on the
pull request rather than in the portal.

## One-time setup

1. **Namespace.** At <https://central.sonatype.com>, sign in and add the namespace
   `io.github.qaechi`. The portal gives a verification key; create a public repository with that
   name in the `qaechi` GitHub organization, press Verify, then delete the repository.
2. **User token.** In the portal: Account → Generate User Token. Keep the username and password it
   shows.
3. **Signing key.** A key used only for signing releases:

   ```bash
   gpg --quick-gen-key "qaechi releases <MAINTAINER-EMAIL>" rsa4096 sign 3y
   gpg --list-keys --keyid-format long "qaechi releases"     # the fingerprint
   gpg --keyserver keyserver.ubuntu.com --send-keys FINGERPRINT
   gpg --export FINGERPRINT | curl -T - https://keys.openpgp.org   # then confirm the e-mail it sends
   gpg --armor --export-secret-keys FINGERPRINT > release-key.asc   # for the secret below, then delete
   ```

   Keep a backup of the secret key and its revocation certificate somewhere safe.
4. **Environment and secrets.** Repository → Settings → Environments → New environment
   `maven-central`, with required reviewers. Then:

   ```bash
   gh secret set CENTRAL_USERNAME --env maven-central -R qaechi/qaechi-java   # the token's username
   gh secret set CENTRAL_TOKEN    --env maven-central -R qaechi/qaechi-java   # the token's password
   gh secret set GPG_PASSPHRASE   --env maven-central -R qaechi/qaechi-java
   gh secret set GPG_PRIVATE_KEY  --env maven-central -R qaechi/qaechi-java < release-key.asc
   rm release-key.asc
   ```

5. **release-please token.** Secret `RELEASE_PLEASE_TOKEN`: a fine-grained token for this
   repository only, with Contents and Pull requests read/write. Without it the release pull
   request gets no CI run and needs an admin bypass to merge.
6. **Dry run.** Actions → Publish → Run workflow with `main` as the tag and upload
   off. It builds main at the next release version, signs with the real key and checks the
   bundle, and uploads nothing.
7. **Turn the upload on.** Repository variable `MAVEN_CENTRAL_PUBLISH` = `true`.

## The first release (1.0.0)

`release-please-config.json` has `"release-as": "1.0.0"`, so the release pull request is for 1.0.0.

1. Merge the release pull request and approve the `maven-central` job.
2. The job ends when the portal has validated the deployment `qaechi-java 1.0.0`. It is **not
   published yet**: open <https://central.sonatype.com/publishing/deployments>, look through the
   files, and press **Publish** (or **Drop**, fix, and run Publish again by hand with the same
   tag). A release on Central cannot be changed or removed once published.
3. A few minutes to an hour later the artifacts are on
   <https://repo.maven.apache.org/maven2/io/github/qaechi/>.
4. Afterwards, in one pull request: remove `"release-as"` from `release-please-config.json`.
   Then set the repository variable `CENTRAL_AUTO_PUBLISH` = `true` so later releases are
   published without the portal step (the job then waits until they are published).

## By hand

Actions → Publish → Run workflow with a tag deploys that tag again (for example after a Drop, or
for a release made before `MAVEN_CENTRAL_PUBLISH` was on). The same version cannot be published to
Central twice; fixes go into a new version.

Locally, the bundle without uploading (any username and password for the server `central` in
`settings.xml`, the key in `MAVEN_GPG_KEY` and `MAVEN_GPG_PASSPHRASE`):

```bash
./mvnw deploy -Prelease-artifacts,central -DskipTests -Dcentral.skipUpload=true
python scripts/check_bundle.py qaechi-bom/target/central-publishing/central-bundle.zip
```

A SNAPSHOT version makes no bundle; CI sets the release version first.
