#!/usr/bin/env bash
set -Eeuo pipefail
: "${AWS_REGION:?}" "${DEPLOY_S3_BUCKET:?}" "${INSTANCE_ID:?}" "${SSM_DOCUMENT:?}" "${VERSION:?}"
[[ "$VERSION" =~ ^[0-9]+-[0-9]+-[0-9a-f]{7}$ ]]
parameters=$(jq -cn --arg version "$VERSION" --arg bucket "$DEPLOY_S3_BUCKET" \
  --arg region "$AWS_REGION" '{version:[$version],bucket:[$bucket],region:[$region]}')
command_id=$(aws ssm send-command --region "$AWS_REGION" \
  --instance-ids "$INSTANCE_ID" --document-name "$SSM_DOCUMENT" --parameters "$parameters" \
  --comment "Deploy Silmu $VERSION" --query 'Command.CommandId' --output text)
echo "SSM command: $command_id"
result=$(mktemp)
trap 'rm -f "$result"' EXIT
for _ in {1..180}; do
  if aws ssm get-command-invocation --region "$AWS_REGION" --command-id "$command_id" \
    --instance-id "$INSTANCE_ID" --output json > "$result" 2>/dev/null; then
    status=$(jq -r '.Status' "$result")
    case "$status" in Success|Failed|Cancelled|TimedOut) break ;; esac
  fi
  sleep 5
done
[[ -s "$result" ]] || { echo "SSM result unavailable: $command_id" >&2; exit 1; }
jq -r '.StandardOutputContent // "", .StandardErrorContent // ""' "$result"
jq -e '.Status == "Success" and .ResponseCode == 0' "$result" >/dev/null || {
  echo "Deployment did not succeed. Inspect SSM command $command_id before retrying." >&2
  exit 1
}
