#!/usr/bin/env python3
"""Render account-specific IAM documents locally; this tool never changes AWS."""
import argparse
import json
from pathlib import Path
import re

COMPONENT = "be"
REPOSITORY = "silmu_backend"
REPOSITORY_ID = "1464899352"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--account-id", required=True)
    parser.add_argument("--region", default="ap-northeast-2")
    parser.add_argument("--bucket", required=True)
    parser.add_argument("--instance-id", required=True)
    parser.add_argument("--output-dir", default="dist/aws")
    args = parser.parse_args()
    for value, pattern in [
        (args.account_id, r"[0-9]{12}"),
        (args.region, r"[a-z]{2}(?:-gov)?-[a-z]+-[0-9]+"),
        (args.bucket, r"[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]"),
        (args.instance_id, r"i-(?:[0-9a-f]{8}|[0-9a-f]{17})"),
    ]:
        if not re.fullmatch(pattern, value):
            parser.error("Invalid AWS account, region, bucket or instance ID")
    prefix = f"arn:aws:s3:::{args.bucket}/silmu/{COMPONENT}/releases/*"
    trust = {"Version": "2012-10-17", "Statement": [{
        "Effect": "Allow", "Action": "sts:AssumeRoleWithWebIdentity",
        "Principal": {"Federated": f"arn:aws:iam::{args.account_id}:oidc-provider/token.actions.githubusercontent.com"},
        "Condition": {"StringEquals": {
            "token.actions.githubusercontent.com:aud": "sts.amazonaws.com",
            "token.actions.githubusercontent.com:sub": [
                f"repo:kyoungsongKim/{REPOSITORY}:ref:refs/heads/main",
                f"repo:kyoungsongKim@749517/{REPOSITORY}@{REPOSITORY_ID}:ref:refs/heads/main",
            ],
        }},
    }]}
    deploy = {"Version": "2012-10-17", "Statement": [
        {"Effect": "Allow", "Action": ["s3:PutObject", "s3:AbortMultipartUpload"], "Resource": prefix},
        {"Effect": "Allow", "Action": "ssm:SendCommand", "Resource": [
            f"arn:aws:ssm:{args.region}:{args.account_id}:document/silmu-{COMPONENT}-deploy",
            f"arn:aws:ec2:{args.region}:{args.account_id}:instance/{args.instance_id}",
        ]},
        {"Effect": "Allow", "Action": "ssm:GetCommandInvocation", "Resource": "*"},
    ]}
    instance = {"Version": "2012-10-17", "Statement": [
        {"Effect": "Allow", "Action": "s3:GetObject", "Resource": prefix},
    ]}
    output = Path(args.output_dir)
    output.mkdir(parents=True, exist_ok=True)
    for name, value in [("github-trust.json", trust), ("github-deploy-policy.json", deploy),
                        ("instance-read-policy.json", instance)]:
        (output / name).write_text(json.dumps(value, indent=2) + "\n")
    print(f"Rendered IAM documents for {REPOSITORY} in {output}; no AWS changes applied")


if __name__ == "__main__":
    main()
