# Nova server on AWS

What runs where:

- **EC2** (Ubuntu 24.04, one `t4g.small`, Elastic IP): Caddy (TLS on 80/443) → `api` container → `redis` container. Managed over SSM Run Command; no SSH.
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
   The app settings (Twilio, Resend, Stripe, Maps, FCM, support contacts, passkeys, TURN) do not need this: set them as GitHub repository secrets and the deploy job copies them to SSM (see below). By hand, only if needed: `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_VERIFY_SERVICE_SID`, `RESEND_API_KEY`, `RESEND_FROM`, `PASSKEY_RP_ID`, `PASSKEY_RP_ORIGIN`, `PUBLIC_WEB_URL`, `SUPPORT_PHONE`, `SUPPORT_EMAIL`, and any Stripe, FCM, or Google Maps keys. Leave out `DATABASE_URL` and the four `AWS_*` media values, which Terraform writes, and `OTP_DEV_LOG` and `DRIVER_AUTO_APPROVE`, which must stay unset in production.
   Use `/nova/prod/API_DOMAIN` once the domain is known (step 6).

5. **GitHub variables.** Repository settings → Variables, or with `gh`:
   ```bash
   gh variable set AWS_DEPLOY_ROLE_ARN --body "$(terraform -chdir=infra output -raw deploy_role_arn)"
   gh variable set NOVA_EC2_INSTANCE_ID --body "$(terraform -chdir=infra output -raw instance_id)"
   gh variable set AWS_REGION --body "ap-southeast-6"
   ```

6. **Domain.** Create an `A` record `api.<domain>` → `terraform output -raw api_public_ip`. Then set `/nova/prod/API_DOMAIN` to `api.<domain>`, and run the workflow again (`workflow_dispatch`). Caddy gets the certificate on the first request. No `NOVA_API_BASE_URL` GitHub secret is needed: the Play build pins the API URL in `Nova/local.properties` / `NovaDriver/local.properties` (`nova.api.base.url`).

7. **First deploy.** Push to `main`, or run **Server test and deploy** from the Actions tab. The first run also creates `/opt/nova/.env`.

## Changing a setting (no local machine needed)

Set or update the GitHub secret with the same name as the server's env var (for example `gh secret set TWILIO_AUTH_TOKEN`), then run **Server test and deploy** (Actions tab, or `gh workflow run server-deploy.yml`). The deploy job writes every listed secret that is set to `/nova/prod/<NAME>` and restarts the server with it. The list is `SYNC_NAMES` in the workflow and `synced_settings` in `infra/main.tf`; a new name goes in both, and the Terraform change must be applied. Deleting a GitHub secret does not delete the SSM value.

## Operating it

- **Logs:** `aws ssm start-session --target <instance-id>`, then `cd /opt/nova && docker compose logs -f api`.
- **Rollback:** re-run the workflow on an older commit, or on the host run `NOVA_IMAGE=<older-uri> docker compose up -d api` from `/opt/nova`.
- **Database:** RDS is private. Use `aws ssm start-session` port forwarding to the instance, then connect through it.
- **Backups:** RDS automated backups keep 7 days. Deletion protection is on. Deleting the stack needs that flag turned off first.
