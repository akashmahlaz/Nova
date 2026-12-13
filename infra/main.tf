terraform {
  required_version = ">= 1.10"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
    random = {
      source  = "hashicorp/random"
      version = "~> 3.6"
    }
  }

  # Bucket and region are passed at init so no account names are committed:
  #   terraform init -backend-config="bucket=<state-bucket>" -backend-config="region=<region>"
  backend "s3" {
    key          = "nova/prod/terraform.tfstate"
    encrypt      = true
    use_lockfile = true
  }
}

provider "aws" {
  region = var.region

  default_tags {
    tags = {
      Project     = "nova"
      Environment = "prod"
      ManagedBy   = "terraform"
    }
  }
}

data "aws_caller_identity" "current" {}

data "aws_availability_zones" "available" {
  state = "available"
}

# Latest Ubuntu 24.04 LTS (arm64) from Canonical's public SSM parameter.
data "aws_ssm_parameter" "ubuntu_ami" {
  name = "/aws/service/canonical/ubuntu/server/24.04/stable/current/arm64/hvm/ebs-gp3/ami-id"
}

locals {
  # App settings the deploy job copies from GitHub secrets into SSM (/nova/prod/<NAME>).
  # Keep in step with SYNC_NAMES in .github/workflows/server-deploy.yml. Not listed on
  # purpose: DATABASE_URL, AWS_* (written by Terraform), JWT_SECRET and OTP_HMAC_SECRET
  # (generated in SSM), OTP_DEV_LOG and DRIVER_AUTO_APPROVE (must stay unset in prod).
  synced_settings = [
    "TWILIO_ACCOUNT_SID",
    "TWILIO_AUTH_TOKEN",
    "TWILIO_VERIFY_SERVICE_SID",
    "RESEND_API_KEY",
    "RESEND_FROM",
    "STRIPE_SECRET_KEY",
    "STRIPE_PUBLISHABLE_KEY",
    "STRIPE_WEBHOOK_SECRET",
    "STRIPE_CURRENCIES",
    "STRIPE_CONNECT_COUNTRY",
    "GOOGLE_MAPS_API_KEY",
    "FCM_SERVICE_ACCOUNT_JSON",
    "FCM_PROJECT_ID",
    "PUBLIC_WEB_URL",
    "PRIVACY_URL",
    "TERMS_URL",
    "SUPPORT_PHONE",
    "SUPPORT_EMAIL",
    "PASSKEY_RP_ID",
    "PASSKEY_RP_ORIGIN",
    "PASSKEY_ASSETLINKS_FINGERPRINT",
    "REVIEW_RIDER_PHONE",
    "REVIEW_DRIVER_PHONE",
    "REVIEW_LOGIN_CODE",
    "STUN_URLS",
    "TURN_URLS",
    "TURN_USERNAME",
    "TURN_PASSWORD",
  ]

  name       = "nova-prod"
  account_id = data.aws_caller_identity.current.account_id
  azs        = slice(data.aws_availability_zones.available.names, 0, 2)
}

# ---------------------------------------------------------------------------
# Network: one VPC, two public subnets (EC2), two private subnets (RDS).
# No NAT gateway: the database does not need internet access and the EC2 host
# has a public IP. That saves the NAT charge.
# ---------------------------------------------------------------------------

resource "aws_vpc" "nova" {
  cidr_block           = "10.20.0.0/16"
  enable_dns_support   = true
  enable_dns_hostnames = true
  tags                 = { Name = local.name }
}

resource "aws_internet_gateway" "nova" {
  vpc_id = aws_vpc.nova.id
  tags   = { Name = local.name }
}

resource "aws_subnet" "public" {
  count                   = 2
  vpc_id                  = aws_vpc.nova.id
  cidr_block              = cidrsubnet("10.20.0.0/16", 8, count.index)
  availability_zone       = local.azs[count.index]
  map_public_ip_on_launch = true
  tags                    = { Name = "${local.name}-public-${count.index}" }
}

resource "aws_subnet" "private" {
  count             = 2
  vpc_id            = aws_vpc.nova.id
  cidr_block        = cidrsubnet("10.20.0.0/16", 8, count.index + 10)
  availability_zone = local.azs[count.index]
  tags              = { Name = "${local.name}-private-${count.index}" }
}

resource "aws_route_table" "public" {
  vpc_id = aws_vpc.nova.id
  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.nova.id
  }
  tags = { Name = "${local.name}-public" }
}

resource "aws_route_table_association" "public" {
  count          = 2
  subnet_id      = aws_subnet.public[count.index].id
  route_table_id = aws_route_table.public.id
}

resource "aws_route_table" "private" {
  vpc_id = aws_vpc.nova.id
  tags   = { Name = "${local.name}-private" }
}

resource "aws_route_table_association" "private" {
  count          = 2
  subnet_id      = aws_subnet.private[count.index].id
  route_table_id = aws_route_table.private.id
}

resource "aws_security_group" "api" {
  name        = "${local.name}-api"
  description = "HTTP/HTTPS in for Caddy; all outbound (SSM, ECR, Lets Encrypt, third-party APIs)"
  vpc_id      = aws_vpc.nova.id

  ingress {
    description = "HTTP (redirects and ACME challenge)"
    from_port   = 80
    to_port     = 80
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  ingress {
    description = "HTTPS"
    from_port   = 443
    to_port     = 443
    protocol    = "tcp"
    cidr_blocks = ["0.0.0.0/0"]
  }

  egress {
    from_port   = 0
    to_port     = 0
    protocol    = "-1"
    cidr_blocks = ["0.0.0.0/0"]
  }
}

resource "aws_security_group" "db" {
  name        = "${local.name}-db"
  description = "PostgreSQL from the API host only"
  vpc_id      = aws_vpc.nova.id

  ingress {
    description     = "Postgres from api"
    from_port       = 5432
    to_port         = 5432
    protocol        = "tcp"
    security_groups = [aws_security_group.api.id]
  }
}

# ---------------------------------------------------------------------------
# Database: RDS PostgreSQL with PostGIS (migration 0007 runs CREATE EXTENSION postgis).
# ---------------------------------------------------------------------------

resource "random_password" "db" {
  length  = 40
  special = false
}

resource "aws_db_subnet_group" "nova" {
  name       = local.name
  subnet_ids = aws_subnet.private[*].id
}

resource "aws_db_instance" "nova" {
  identifier     = local.name
  engine         = "postgres"
  engine_version = var.db_engine_version
  instance_class = var.db_instance_class

  allocated_storage     = 20
  max_allocated_storage = 100
  storage_type          = "gp3"
  storage_encrypted     = true

  db_name  = "nova"
  username = "nova"
  password = random_password.db.result

  db_subnet_group_name   = aws_db_subnet_group.nova.name
  vpc_security_group_ids = [aws_security_group.db.id]
  publicly_accessible    = false
  multi_az               = false

  backup_retention_period    = 7
  copy_tags_to_snapshot      = true
  auto_minor_version_upgrade = true
  deletion_protection        = true
  skip_final_snapshot        = false
  final_snapshot_identifier  = "${local.name}-final"
}

# ---------------------------------------------------------------------------
# Secrets bootstrap. Only the database URL is created here. The other values
# (JWT_SECRET, OTP_HMAC_SECRET, Twilio, Resend, Stripe, ...) are put in SSM by hand;
# see infra/README.md. Values never go through GitHub or the repo.
# ---------------------------------------------------------------------------

resource "aws_ssm_parameter" "database_url" {
  name  = "/nova/prod/DATABASE_URL"
  type  = "SecureString"
  value = "postgres://nova:${random_password.db.result}@${aws_db_instance.nova.address}:5432/nova?sslmode=require"
}

# ---------------------------------------------------------------------------
# Container registry
# ---------------------------------------------------------------------------

resource "aws_ecr_repository" "server" {
  name                 = "nova-server"
  image_tag_mutability = "MUTABLE"
  force_delete         = false

  image_scanning_configuration {
    scan_on_push = true
  }

  encryption_configuration {
    encryption_type = "AES256"
  }
}

resource "aws_ecr_lifecycle_policy" "server" {
  repository = aws_ecr_repository.server.name
  policy = jsonencode({
    rules = [{
      rulePriority = 1
      description  = "Keep the 20 most recent images"
      selection = {
        tagStatus   = "any"
        countType   = "imageCountMoreThan"
        countNumber = 20
      }
      action = { type = "expire" }
    }]
  })
}

# ---------------------------------------------------------------------------
# GitHub Actions -> AWS, keyless (OIDC). The role can be assumed only by workflows
# on the main branch of the repository.
# ---------------------------------------------------------------------------

resource "aws_iam_openid_connect_provider" "github" {
  url             = "https://token.actions.githubusercontent.com"
  client_id_list  = ["sts.amazonaws.com"]
  thumbprint_list = ["6938fd4d98bab03faadb97b34396831e3780aea1"]
}

data "aws_iam_policy_document" "deploy_trust" {
  statement {
    actions = ["sts:AssumeRoleWithWebIdentity"]

    principals {
      type        = "Federated"
      identifiers = [aws_iam_openid_connect_provider.github.arn]
    }

    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:aud"
      values   = ["sts.amazonaws.com"]
    }

    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:sub"
      values = [
        "repo:${var.github_repository}:ref:refs/heads/main",
        "repo:${var.github_repository_immutable}:ref:refs/heads/main",
      ]
    }
  }
}

resource "aws_iam_role" "deploy" {
  name                 = "${local.name}-github-deploy"
  assume_role_policy   = data.aws_iam_policy_document.deploy_trust.json
  max_session_duration = 3600
}

data "aws_iam_policy_document" "deploy" {
  statement {
    sid       = "EcrLogin"
    actions   = ["ecr:GetAuthorizationToken"]
    resources = ["*"]
  }

  statement {
    sid = "EcrPush"
    actions = [
      "ecr:BatchCheckLayerAvailability",
      "ecr:BatchGetImage",
      "ecr:CompleteLayerUpload",
      "ecr:GetDownloadUrlForLayer",
      "ecr:InitiateLayerUpload",
      "ecr:PutImage",
      "ecr:UploadLayerPart",
    ]
    resources = [aws_ecr_repository.server.arn]
  }

  statement {
    sid     = "RunDeployOnApiHost"
    actions = ["ssm:SendCommand"]
    resources = [
      aws_instance.api.arn,
      "arn:aws:ssm:${var.region}::document/AWS-RunShellScript",
    ]
  }

  statement {
    sid     = "SyncAppSettings"
    actions = ["ssm:PutParameter"]
    resources = [
      for n in local.synced_settings : "arn:aws:ssm:${var.region}:${local.account_id}:parameter/nova/prod/${n}"
    ]
  }

  statement {
    sid       = "ReadDeployResult"
    actions   = ["ssm:GetCommandInvocation", "ssm:ListCommandInvocations"]
    resources = ["*"]
  }
}

resource "aws_iam_role_policy" "deploy" {
  name   = "deploy"
  role   = aws_iam_role.deploy.id
  policy = data.aws_iam_policy_document.deploy.json
}

# ---------------------------------------------------------------------------
# API host: SSM for remote commands (no SSH key, port 22 closed), read-only access
# to its own secrets, and ECR pull.
# ---------------------------------------------------------------------------

data "aws_iam_policy_document" "ec2_trust" {
  statement {
    actions = ["sts:AssumeRole"]
    principals {
      type        = "Service"
      identifiers = ["ec2.amazonaws.com"]
    }
  }
}

resource "aws_iam_role" "api" {
  name               = "${local.name}-api"
  assume_role_policy = data.aws_iam_policy_document.ec2_trust.json
}

resource "aws_iam_role_policy_attachment" "api_ssm_core" {
  role       = aws_iam_role.api.name
  policy_arn = "arn:aws:iam::aws:policy/AmazonSSMManagedInstanceCore"
}

data "aws_iam_policy_document" "api" {
  statement {
    sid     = "ReadNovaSecrets"
    actions = ["ssm:GetParametersByPath", "ssm:GetParameters", "ssm:GetParameter"]
    resources = [
      "arn:aws:ssm:${var.region}:${local.account_id}:parameter/nova/prod",
      "arn:aws:ssm:${var.region}:${local.account_id}:parameter/nova/prod/*",
    ]
  }

  statement {
    sid       = "EcrLogin"
    actions   = ["ecr:GetAuthorizationToken"]
    resources = ["*"]
  }

  statement {
    sid = "PullImages"
    actions = [
      "ecr:BatchCheckLayerAvailability",
      "ecr:BatchGetImage",
      "ecr:GetDownloadUrlForLayer",
    ]
    resources = [aws_ecr_repository.server.arn]
  }
}

resource "aws_iam_role_policy" "api" {
  name   = "nova-api"
  role   = aws_iam_role.api.id
  policy = data.aws_iam_policy_document.api.json
}

resource "aws_iam_instance_profile" "api" {
  name = "${local.name}-api"
  role = aws_iam_role.api.name
}

# ---------------------------------------------------------------------------
# API host: small ARM instance (CI builds linux/arm64), 20 GB encrypted disk, Elastic IP.
# ---------------------------------------------------------------------------

resource "aws_instance" "api" {
  ami                         = data.aws_ssm_parameter.ubuntu_ami.value
  instance_type               = var.instance_type
  subnet_id                   = aws_subnet.public[0].id
  vpc_security_group_ids      = [aws_security_group.api.id]
  iam_instance_profile        = aws_iam_instance_profile.api.name
  user_data_replace_on_change = false

  user_data = templatefile("${path.module}/cloud-init.yaml.tftpl", {
    region = var.region
  })

  metadata_options {
    http_endpoint = "enabled"
    http_tokens   = "required"
  }

  root_block_device {
    volume_size = 20
    volume_type = "gp3"
    encrypted   = true
  }

  tags = { Name = "${local.name}-api" }

  lifecycle {
    # New Ubuntu point releases should not replace the host. Upgrade it deliberately.
    ignore_changes = [ami]
  }
}

resource "aws_eip" "api" {
  domain = "vpc"
  tags   = { Name = "${local.name}-api" }
}

resource "aws_eip_association" "api" {
  instance_id   = aws_instance.api.id
  allocation_id = aws_eip.api.id
}

# ---------------------------------------------------------------------------
# Media uploads. The server presigns S3 URLs with static keys (server/src/config.rs),
# so it gets its own IAM user that can only read and write objects in the media bucket.
# The keys go straight into SSM; the secret is also held in the (encrypted) Terraform state.
# ---------------------------------------------------------------------------

resource "aws_iam_user" "media" {
  name = "${local.name}-media"
}

data "aws_iam_policy_document" "media" {
  statement {
    actions   = ["s3:GetObject", "s3:PutObject"]
    resources = ["arn:aws:s3:::${var.media_bucket}/*"]
  }
}

resource "aws_iam_user_policy" "media" {
  name   = "media-objects"
  user   = aws_iam_user.media.name
  policy = data.aws_iam_policy_document.media.json
}

resource "aws_iam_access_key" "media" {
  user = aws_iam_user.media.name
}

resource "aws_ssm_parameter" "media" {
  for_each = toset(["AWS_S3_BUCKET", "AWS_REGION", "AWS_ACCESS_KEY_ID", "AWS_SECRET_ACCESS_KEY"])

  name = "/nova/prod/${each.key}"
  type = "SecureString"
  value = {
    AWS_S3_BUCKET         = var.media_bucket
    AWS_REGION            = var.region
    AWS_ACCESS_KEY_ID     = aws_iam_access_key.media.id
    AWS_SECRET_ACCESS_KEY = aws_iam_access_key.media.secret
  }[each.key]
}
