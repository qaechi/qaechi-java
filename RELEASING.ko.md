# qaechi-java 릴리스

[English](RELEASING.md)

모든 모듈은 한 버전으로 함께 Maven Central에 `io.github.qaechi:*`로 배포합니다.

## 릴리스 흐름

1. Pull request는 Conventional Commit 제목(`feat:`, `fix:` 등)으로 squash merge합니다.
2. release-please가 **`chore(main): release x.y.z`** pull request를 열어 둡니다. 모든 `pom.xml`의
   버전(parent, 모듈의 parent 버전, `qaechi-bom`의 `x-release-please` 표시 사이 고정 버전)을 바꾸고
   `CHANGELOG.md`를 씁니다.
3. 이 PR을 머지하면 `vx.y.z` 태그와 GitHub 릴리스가 만들어지고, 승인자가 필요한 environment
   `maven-central`에서 [`publish.yml`](.github/workflows/publish.yml)이 실행됩니다. 이 작업은 다음을 합니다.
   - 모든 모듈을 sources·javadoc jar, CycloneDX SBOM과 함께 빌드합니다.
   - 모든 파일을 릴리스 키로 서명합니다.
   - Central Portal에 배포 하나로 올리고, 포털 검증이 끝날 때까지 기다립니다.
   - 번들을 검사(`scripts/check_bundle.py`)하고, jar와 번들을 빌드 출처 증명(attestation)과 함께
     GitHub 릴리스에 첨부합니다.
4. 그다음 release-please가 **`chore(main): release x.y.(z+1)-SNAPSHOT`**을 엽니다. 이것을 머지해
   main을 다시 SNAPSHOT 버전으로 돌립니다.

모든 PR에서도 다음 릴리스 버전으로 번들을 만들어 임시 키로 서명하고 같은 검사를 합니다(CI 작업 `bundle`).
javadoc jar나 POM 항목이 빠지면 포털이 아니라 PR에서 드러납니다.

## 처음 한 번 할 일

1. **네임스페이스.** <https://central.sonatype.com>에 로그인해 네임스페이스 `io.github.qaechi`를
   추가합니다. 포털이 주는 검증 키 이름으로 `qaechi` GitHub 조직에 공개 저장소를 만들고 Verify를 누른 뒤
   그 저장소를 삭제합니다.
2. **사용자 토큰.** 포털에서 Account → Generate User Token. 표시되는 username과 password를 보관합니다.
3. **서명 키.** 릴리스 서명에만 쓰는 키입니다.

   ```bash
   gpg --quick-gen-key "qaechi releases <MAINTAINER-EMAIL>" rsa4096 sign 3y
   gpg --list-keys --keyid-format long "qaechi releases"     # 지문(fingerprint) 확인
   gpg --keyserver keyserver.ubuntu.com --send-keys FINGERPRINT
   gpg --export FINGERPRINT | curl -T - https://keys.openpgp.org   # 이어서 오는 메일로 주소 확인
   gpg --armor --export-secret-keys FINGERPRINT > release-key.asc   # 아래 secret 등록용, 등록 후 삭제
   ```

   비밀 키와 폐기 인증서(revocation certificate)는 안전한 곳에 따로 보관합니다.
4. **environment와 secret.** 저장소 → Settings → Environments → New environment
   `maven-central`, 승인자(required reviewers)를 지정합니다. 그다음:

   ```bash
   gh secret set CENTRAL_USERNAME --env maven-central -R qaechi/qaechi-java   # 토큰의 username
   gh secret set CENTRAL_TOKEN    --env maven-central -R qaechi/qaechi-java   # 토큰의 password
   gh secret set GPG_PASSPHRASE   --env maven-central -R qaechi/qaechi-java
   gh secret set GPG_PRIVATE_KEY  --env maven-central -R qaechi/qaechi-java < release-key.asc
   rm release-key.asc
   ```

5. **release-please 토큰.** secret `RELEASE_PLEASE_TOKEN`: 이 저장소만 대상으로 Contents와 Pull requests
   읽기/쓰기 권한을 준 fine-grained 토큰입니다. 없으면 릴리스 PR에 CI가 돌지 않아 관리자 우회로 머지해야 합니다.
6. **사전 점검(dry run).** Actions → Publish → Run workflow, 태그 칸에 `main`, upload 끔.
   main을 다음 릴리스 버전으로 빌드해 실제 키로 서명하고 번들을 검사하며, 아무것도 올리지 않습니다.
7. **업로드 켜기.** 저장소 변수 `MAVEN_CENTRAL_PUBLISH` = `true`.

## 첫 릴리스 (1.0.0)

`release-please-config.json`에 `"release-as": "1.0.0"`이 있어 릴리스 PR은 1.0.0입니다.

1. 릴리스 PR을 머지하고 `maven-central` 작업을 승인합니다.
2. 작업은 포털이 배포 `qaechi-java 1.0.0` 검증을 마치면 끝납니다. **아직 공개되지 않은 상태**입니다.
   <https://central.sonatype.com/publishing/deployments>에서 파일을 확인하고 **Publish**를 누릅니다.
   문제가 있으면 **Drop** 후 고쳐서 같은 태그로 Publish 워크플로를 직접 실행합니다.
   Central에 공개된 릴리스는 바꾸거나 지울 수 없습니다.
3. 몇 분에서 한 시간 안에 <https://repo.maven.apache.org/maven2/io/github/qaechi/>에 나타납니다.
4. 그 뒤 PR 하나로 `release-please-config.json`의 `"release-as"`를 지웁니다. 저장소 변수
   `CENTRAL_AUTO_PUBLISH` = `true`로 두면 이후 릴리스는 포털 단계 없이 공개됩니다(작업이 공개 완료까지 기다립니다).

## 직접 실행

Actions → Publish → Run workflow에 태그를 주면 그 태그를 다시 배포합니다(Drop 뒤, 또는
`MAVEN_CENTRAL_PUBLISH`를 켜기 전에 만든 릴리스). 같은 버전은 Central에 두 번 올릴 수 없으므로 수정은 새 버전으로 냅니다.

로컬에서 업로드 없이 번들만 만들 때(`settings.xml`의 server `central`에 아무 username/password, 키는
`MAVEN_GPG_KEY`와 `MAVEN_GPG_PASSPHRASE`):

```bash
./mvnw deploy -Prelease-artifacts,central -DskipTests -Dcentral.skipUpload=true
python scripts/check_bundle.py qaechi-bom/target/central-publishing/central-bundle.zip
```

SNAPSHOT 버전이면 번들이 만들어지지 않습니다. CI는 먼저 릴리스 버전으로 바꿉니다.
