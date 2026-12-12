# Nova server on AWS

What runs where:

- **EC2** (Ubuntu 24.04, one `t3.small`, Elastic IP): Caddy (TLS on 80/443) → `api` container → `redis` container. Managed over SSM Run Command; no SSH.
- **RDS PostgreSQL 16 + PostGIS** (single-AZ, private subnets, reachable only from the EC2 security group).
- **ECR** `nova-server`: images tagged with the commit SHA.
- **SSM Parameter Store** `/nova/prod/*`: all runtime secrets. `deploy.sh` turns them into `/opt/nova/.env` on each deploy.
- **GitHub Actions** (`.github/workflows/server-deploy.yml`): tests on every change to `server/`. On push to `main` it builds, pushes to ECR, and deploys. It assumes an OIDC role; there are no AWS keys in GitHub.

Migrations run when the new server starts, before it listens. A deploy passes only if `/health` answers. Otherwise `deploy.sh` rolls back to the previous image.

## One-time setup

Every step marked **(paid)** creates a billable resource. Review the plan first.

1. **Credentials.** Use the admin profile for the Nova account. Check the account ID before anything else:
   `AWS_PROFILE=<profile> aws sts get-caller-identity`

2. **Terraform state bucket (paid, cents/month).** Create a private, versioned, encrypted S3 bucket for state. Keep it out of the repo.

3. **Plan and apply (paid).**
   ```bash
   cd infra
   terraform init -backend-config="bucket=<state-bucket>" -backend-config="region=ap-southeast-6"
   terraform plan -out tfplan
   terraform apply tfplan
   ```

4. **Secrets (paid: none, SSM standard parameters are free).** Create each value in SSM. Never paste them into chat, a file in the repo, or a GitHub secret:
   ```bash
   aws ssm put-parameter --name /nova/prod/JWT_SECRET --type SecureString --value "$(openssl rand -base64 48)"
   aws ssm put-parameter --name /nova/prod/OTP_HMAC_SECRET --type SecureString --value "$(openssl rand -base64 48)"
   ```
   Add the rest the same way, copying values from the team's password manager: `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_VERIFY_SERVICE_SID`, `RESEND_API_KEY`, `RESEND_FROM`, `AWS_S3_BUCKET`, `AWS_REGION`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `PASSKEY_RP_ID`, `PASSKEY_RP_ORIGIN`, `PUBLIC_WEB_URL`, `SUPPORT_PHONE`, `SUPPORT_EMAIL`, and any Stripe, FCM, or Google Maps keys. Leave out `DATABASE_URL`, which Terraform wrote, and `OTP_DEV_LOG` and `DRIVER_AUTO_APPROVE`, which must stay unset in production.
   Use `/nova/prod/API_DOMAIN` once the domain is known (step 6).

5. **GitHub variables.** Repository settings → Variables, or with `gh`:
   ```bash
   gh variable set AWS_DEPLOY_ROLE_ARN --body "$(terraform -chdir=infra output -raw deploy_role_arn)"
   gh variable set NOVA_EC2_INSTANCE_ID --body "$(terraform -chdir=infra output -raw instance_id)"
   gh variable set AWS_REGION --body "ap-southeast-6"
   ```

6. **Domain.** Create an `A` record `api.<domain>` → `terraform output -raw api_public_ip`. Then set `/nova/prod/API_DOMAIN` to `api.<domain>`, and run the workflow again (`workflow_dispatch`). Caddy gets the certificate on the first request. Also set the `NOVA_API_BASE_URL` GitHub secret used by the Play build to `https://api.<domain>`.

7. **First deploy.** Push to `main`, or run **Server test and deploy** from the Actions tab. The first run also creates `/opt/nova/.env`.

## Operating it

- **Logs:** `aws ssm start-session --target <instance-id>`, then `cd /opt/nova && docker compose logs -f api`.
- **Rollback:** re-run the workflow on an older commit, or on the host run `NOVA_IMAGE=<older-uri> docker compose up -d api` from `/opt/nova`.
- **Database:** RDS is private. Use `aws ssm start-session` port forwarding to the instance, then connect through it.
- **Backups:** RDS automated backups keep 7 days. Deletion protection is on. Deleting the stack needs that flag turned off first.
