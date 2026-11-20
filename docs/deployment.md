# Silmu BE red/blue 무중단 배포

별도 AWS EC2에 배포합니다. teatime의 **검증 → S3 → SSM → 비활성 systemd 슬롯 → 상태 확인 → Nginx 전환** 방식을 참고했습니다. teatime의 인스턴스·AWS 역할·버킷·서비스·도메인 설정은 사용하지 않습니다.

## 구성

| 구성 요소 | 고정 프록시      | red / blue    | 서비스            |
| --------- | ---------------- | ------------- | ----------------- |
| FE        | `127.0.0.1:8094` | `8194 / 8195` | `silmu-fe@<port>` |
| BE        | `127.0.0.1:8095` | `8196 / 8197` | `silmu-be@<port>` |

이 저장소의 경로는 `/opt/silmu/be`, 환경 파일은 `/etc/silmu/silmu-be.env`, SSM 문서는 `silmu-be-deploy`입니다. 다른 저장소도 함께 준비하세요: <https://github.com/kyoungsongKim/silmu_next-ts>.

- `main` push: CI 성공 후 `DEPLOY_ENABLED=true`인 경우에만 자동 배포합니다.
- PR/다른 브랜치: CI만 실행합니다.
- 설정 전에도 CI와 배포 산출물 생성은 가능합니다. 현재 자동 배포는 기본적으로 꺼져 있습니다.
- 버전은 `<GitHub run 번호>-<재실행 번호>-<commit 7자리>`입니다. 빌드한 바로 그 산출물을 테스트하고 배포합니다.
- S3 경로는 `s3://<전용 버킷>/silmu/be/releases/<version>/`입니다. 릴리스와 이전 버전 자산을 자동 삭제하지 않습니다.

## GitHub에서 설정할 항목

**두 저장소 각각** Settings → Secrets and variables → Actions → **Variables**에서 설정합니다.

| 변수                  | 설정할 값                                                                          |
| --------------------- | ---------------------------------------------------------------------------------- |
| `AWS_REGION`          | 별도 EC2의 리전. 생략하면 `ap-northeast-2`                                         |
| `AWS_DEPLOY_ROLE_ARN` | 이 저장소 전용 OIDC 배포 역할 ARN                                                  |
| `DEPLOY_S3_BUCKET`    | 아래 AWS 준비에서 만든 비공개 배포 버킷 이름. 두 저장소가 같은 버킷을 써도 됩니다. |
| `DEPLOY_INSTANCE_ID`  | **새 Silmu EC2**의 인스턴스 ID                                                     |
| `DEPLOY_ENABLED`      | 서버·AWS 준비를 끝낸 후 마지막에 `true`                                            |

Actions 실행과 artifact 업로드를 허용해야 합니다. 장기 AWS access key와 DB/JWT 비밀번호는 GitHub에 등록할 필요가 없습니다. DB 비밀번호와 JWT 키는 서버의 BE 환경 파일에만 둡니다. GitHub Environment는 사용하지 않으므로 OIDC subject는 `main` 브랜치 기준입니다.

## AWS 준비

1. Ubuntu **24.04 x86_64**, Python **3.12 이상**인 Silmu 전용 EC2와 최신 SSM Agent를 준비합니다. 인스턴스는 SSM 관리 노드에서 Online이어야 합니다. FE·BE의 새 슬롯과 이전 슬롯이 함께 실행될 메모리를 확보합니다.
2. EC2 instance profile에 `AmazonSSMManagedInstanceCore`와 아래에서 생성할 S3 읽기 정책을 **추가**합니다. 인스턴스에 access key 파일을 넣지 않습니다.
3. 비공개 S3 배포 버킷을 만듭니다. public access를 차단하고 기본 SSE-S3 암호화와 versioning을 켭니다. 이 구성은 SSE-S3를 사용하며 별도 KMS 키는 요구하지 않습니다.
4. IAM에 GitHub OIDC provider(`https://token.actions.githubusercontent.com`, audience `sts.amazonaws.com`)를 준비합니다. 이미 있으면 재사용합니다.
5. 저장소 루트에서 아래 IAM 문서를 생성합니다. 이 명령은 JSON 파일만 만들고 AWS를 변경하지 않습니다.

```bash
python3 scripts/deploy/render-aws.py \
  --account-id '<AWS 계정 ID 12자리>' \
  --region '<EC2 리전>' \
  --bucket '<배포 버킷 이름>' \
  --instance-id '<새 Silmu EC2 인스턴스 ID>'
```

생성 파일: `dist/aws/github-trust.json`, `github-deploy-policy.json`, `instance-read-policy.json`. FE·BE 역할을 따로 생성합니다. 신뢰 정책은 해당 저장소의 `main`만 허용하며 [GitHub의 기존 subject와 ID가 포함된 subject](https://docs.github.com/en/actions/how-tos/secure-your-work/security-harden-deployments/oidc-in-aws)를 모두 정확히 명시합니다.

AWS 관리자 CLI에서 실행합니다. `<EC2 리전>`과 `<EC2 instance profile의 IAM 역할 이름>`은 실제 값으로 바꿉니다.

```bash
aws iam create-role --role-name github-actions-silmu-be-deploy \
  --assume-role-policy-document file://dist/aws/github-trust.json
aws iam put-role-policy --role-name github-actions-silmu-be-deploy \
  --policy-name silmu-be-deploy --policy-document file://dist/aws/github-deploy-policy.json
aws iam put-role-policy --role-name '<EC2 instance profile의 IAM 역할 이름>' \
  --policy-name silmu-be-read-releases --policy-document file://dist/aws/instance-read-policy.json
aws ssm create-document --region '<EC2 리전>' --name silmu-be-deploy \
  --document-type Command --document-format YAML --content file://scripts/ssm/silmu-be-deploy.yml
```

SSM 문서는 [ENV_VAR 파라미터 전달](https://docs.aws.amazon.com/systems-manager/latest/userguide/documents-syntax-data-elements-parameters.html)을 사용합니다. 구형 Agent에서는 실행을 거부하므로 먼저 갱신하세요. SSM 문서를 이후 수정할 때는 새 버전을 등록하고 기본 버전도 변경해야 합니다. S3 버킷 정책·VPC endpoint 정책에 별도 제한이 있다면 새 배포 역할과 인스턴스 역할의 해당 prefix 접근을 허용합니다.

## EC2 최초 설치

**BE부터 설치·배포하고 FE를 설치·배포합니다.** EC2에는 Nginx, AWS CLI v2, `curl`, `jq`, `ss`, `flock`, Python 3.12+가 필요합니다. BE는 `/usr/bin/java`의 Java 21, FE는 `PATH=/usr/local/bin:/usr/bin:/bin`에서 실행 가능한 Node 24가 필요합니다. FE 서버에는 Yarn이나 소스 checkout이 필요하지 않습니다.

저장소의 `scripts/deploy/`를 새 서버에 전달한 뒤 실행합니다.

```bash
sudo bash scripts/deploy/install-server.sh
sudoedit /etc/silmu/silmu-be.env
```

설치 스크립트는 기존 설정 파일 또는 사용 중인 포트가 있으면 거부합니다. 운영 중 초기 upstream 파일로 덮어쓰지 마세요. FE·BE는 각각 다른 OS 사용자로 실행하고 환경 파일은 root만 읽습니다. 초기 upstream은 red를 가리키고 첫 배포는 blue로 시작합니다.

BE에는 silmu 전용 MariaDB를 준비하고 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, 최소 32바이트의 별도 `JWT_SECRET`, `CORS_ALLOWED_ORIGINS=https://<실제 Silmu 도메인>`을 지정합니다. 환경 파일은 systemd 형식으로 `export`나 셸 명령을 넣지 않습니다. 기본 `CHANGE_ME`와 예시 호스트·도메인은 실제 값으로 바꿉니다. `SERVER_PORT`는 파일에 넣지 않으며 각 슬롯 포트는 systemd가 지정합니다. 첫 계정 생성은 BE README의 명령을 사용합니다.

외부 HTTPS 진입점과 실제 도메인·인증서를 준비해 FE의 `127.0.0.1:8094`로 전달합니다. 예를 들어 같은 EC2의 별도 Nginx TLS server 블록에서 `proxy_pass http://127.0.0.1:8094`를 사용합니다. 외부 ALB에서 연결한다면 FE 고정 프록시의 listen 주소를 EC2 private IP로 변경하고 보안 그룹은 ALB에서만 접근하도록 맞추세요. BE 프록시와 red/blue 포트는 외부에 개방하지 않습니다. 도메인이 정해지기 전에는 TLS server 블록을 임의로 설치하지 않습니다.

FE는 `http://127.0.0.1:8095`의 고정 BE 프록시를 빌드에 사용합니다. BE 슬롯이 바뀌어도 FE 재빌드는 필요 없습니다. FE 상태 확인은 `/api/health`와 `/backend/actuator/health`를 모두 검사합니다. FE는 응답의 release, BE는 `X-Silmu-Release` 헤더까지 비교하므로 이전 슬롯의 정상 응답으로 전환 성공을 오인하지 않습니다.

## 첫 배포와 롤백

1. AWS와 BE 서버 준비를 끝내고 BE 저장소 Variables를 설정합니다. 마지막에 `DEPLOY_ENABLED=true`를 넣습니다.
2. Actions → Backend CI and Red Blue Deploy → Run workflow → `main`으로 실행합니다.
3. BE 상태 확인과 계정 준비 후 FE 저장소도 같은 순서로 활성화합니다.
4. 이후 `main`에 push하면 검증한 버전이 자동으로 무중단 배포됩니다.

전환은 SHA-256 확인 → 비활성 슬롯 실행 → 신규 슬롯 상태 확인 → Nginx 설정 검증/reload → 고정 프록시의 상태와 릴리스 ID 확인 → 이전 worker drain → 이전 앱 종료 순서입니다. Nginx 설정 전환에는 FE·BE 공통 잠금을 사용하고 같은 서비스 배포도 잠금으로 중복 실행을 막습니다.

신규 상태 확인이나 전환 후 확인이 실패하면 기존 Nginx 설정과 이전 슬롯을 복원합니다. 복원을 확인할 수 없으면 양쪽 슬롯을 유지하고 실패 처리합니다. 60초 안에 이전 Nginx worker가 끝나지 않으면 이전 앱을 유지하고 성공 상태의 stage에 `completed-old-slot-retained`를 기록합니다. 임의의 프로세스를 포트 기준으로 강제 종료하지 않습니다.

이전 버전으로 돌아가려면 Run workflow의 `release_version`에 기존 S3 버전을 넣습니다. 현재 코드 CI를 거친 뒤 지정한 기존 아티팩트를 같은 절차로 배포합니다. 긴급한 경우 AWS 관리자 CLI에서도 실행할 수 있습니다.

```bash
aws ssm send-command --region '<EC2 리전>' \
  --instance-ids '<새 Silmu EC2 인스턴스 ID>' \
  --document-name silmu-be-deploy \
  --parameters '{"version":["<기존 run-attempt-sha>"],"bucket":["<배포 버킷 이름>"],"region":["<EC2 리전>"]}'
```

코드 롤백은 DB를 되돌리지 않습니다. Flyway 변경은 이전 앱과 함께 실행될 수 있는 추가 방식으로 작성하며, 적용된 migration은 수정하지 않습니다.

```bash
curl -fsS http://127.0.0.1:8095/actuator/health
sudo cat /opt/silmu/be/state/last-deploy.json
sudo journalctl -u silmu-be@8197.service -n 100 --no-pager
```

## 검증 범위

CI는 격리 MariaDB에서 앱 검증, 실패 복원·잠금·포트 충돌·worker drain 테스트, 배포 패키징을 실행합니다. FE는 실제 standalone 산출물로 데스크톱과 모바일 로그인을 검증합니다. 테스트는 실제 systemd/Nginx/AWS 자원을 변경하지 않습니다. 새 EC2·IAM·도메인 설정 이후의 실제 SSM 전환은 최초 배포 때 확인해야 합니다.

```bash
python3 -m unittest discover -s tests/deploy -v
bash -n scripts/deploy/deploy.sh
```
