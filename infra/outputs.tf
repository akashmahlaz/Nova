output "api_public_ip" {
  description = "Elastic IP. Point api.<domain> (an A record) here."
  value       = aws_eip.api.public_ip
}

output "instance_id" {
  description = "Set as the GitHub repository variable NOVA_EC2_INSTANCE_ID."
  value       = aws_instance.api.id
}

output "deploy_role_arn" {
  description = "Set as the GitHub repository variable AWS_DEPLOY_ROLE_ARN."
  value       = aws_iam_role.deploy.arn
}

output "ecr_repository_url" {
  description = "Image repository the deploy job pushes to."
  value       = aws_ecr_repository.server.repository_url
}

output "db_endpoint" {
  description = "RDS hostname (private; reachable only from the API host)."
  value       = aws_db_instance.nova.address
}
