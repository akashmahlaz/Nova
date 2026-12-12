variable "region" {
  description = "AWS region for everything (VPC, RDS, EC2, ECR). The existing S3 media bucket is in ap-southeast-6."
  type        = string
  default     = "ap-southeast-6"
}

variable "instance_type" {
  description = "EC2 type for the API host. ARM (Graviton) matches the linux/arm64 image built in CI."
  type        = string
  default     = "t4g.small"
}

variable "db_instance_class" {
  description = "RDS instance class for PostgreSQL (single-AZ)."
  type        = string
  default     = "db.t4g.micro"
}

variable "db_engine_version" {
  description = "PostgreSQL major version on RDS. PostGIS is available on RDS for this major version."
  type        = string
  default     = "16"
}

variable "media_bucket" {
  description = "Existing private S3 bucket for media uploads (not managed here)."
  type        = string
  default     = "nova-taxi-media-670604917402"
}

variable "github_repository" {
  description = "owner/name of the GitHub repository allowed to deploy (OIDC subject)."
  type        = string
  default     = "akashmahlaz/Nova"
}

variable "github_repository_immutable" {
  description = "The same repository as owner@owner_id/name@repo_id. GitHub puts this form in the OIDC subject when the repository uses immutable subjects (gh api repos/<owner>/<repo>/actions/oidc/customization/sub)."
  type        = string
  default     = "akashmahlaz@195631067/Nova@1457685659"
}
