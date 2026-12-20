# Account-wide pieces that exist before any environment: image repositories and the role GitHub Actions assumes.
terraform {
  required_version = ">= 1.11"
  backend "s3" {}
  required_providers {
    aws = { source = "hashicorp/aws", version = "~> 6.0" }
  }
}

provider "aws" {
  region = var.region
  default_tags {
    tags = { Project = "ichnion", Environment = "shared", ManagedBy = "terraform" }
  }
}

variable "region" {
  type    = string
  default = "us-east-1"
}

variable "github_repository" {
  description = "owner/name of the repository allowed to deploy."
  type        = string
}

variable "state_bucket" {
  description = "Bucket that holds Terraform state."
  type        = string
}

resource "aws_ecr_repository" "main" {
  for_each             = toset(["api", "worker", "frontend"])
  name                 = "ichnion-${each.key}"
  image_tag_mutability = "IMMUTABLE"
  image_scanning_configuration { scan_on_push = true }
  encryption_configuration { encryption_type = "AES256" }
}

resource "aws_ecr_lifecycle_policy" "main" {
  for_each   = aws_ecr_repository.main
  repository = each.value.name
  policy = jsonencode({ rules = [{
    rulePriority = 1
    description  = "Keep the last 10 images"
    selection    = { tagStatus = "any", countType = "imageCountMoreThan", countNumber = 10 }
    action       = { type = "expire" }
  }] })
}

# GitHub proves who it is with a short-lived token, so no AWS keys are stored anywhere.
resource "aws_iam_openid_connect_provider" "github" {
  url            = "https://token.actions.githubusercontent.com"
  client_id_list = ["sts.amazonaws.com"]
}

data "aws_iam_policy_document" "github" {
  for_each = toset(["build", "dev", "prod"])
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
    # Deploy roles trust a GitHub environment, so its approval rules guard the AWS access itself.
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:sub"
      values = [each.key == "build"
        ? "repo:${var.github_repository}:ref:refs/heads/main"
      : "repo:${var.github_repository}:environment:${each.key}"]
    }
  }
}

resource "aws_iam_role" "build" {
  name               = "ichnion-github-build"
  assume_role_policy = data.aws_iam_policy_document.github["build"].json
}

resource "aws_iam_role_policy" "build" {
  name = "push-images"
  role = aws_iam_role.build.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      { Effect = "Allow", Action = "ecr:GetAuthorizationToken", Resource = "*" },
      {
        Effect = "Allow"
        Action = ["ecr:BatchCheckLayerAvailability", "ecr:BatchGetImage", "ecr:CompleteLayerUpload", "ecr:DescribeImages",
        "ecr:GetDownloadUrlForLayer", "ecr:InitiateLayerUpload", "ecr:PutImage", "ecr:UploadLayerPart"]
        Resource = [for r in aws_ecr_repository.main : r.arn]
      },
    ]
  })
}

resource "aws_iam_role" "deploy" {
  for_each             = toset(["dev", "prod"])
  name                 = "ichnion-github-deploy-${each.key}"
  assume_role_policy   = data.aws_iam_policy_document.github[each.key].json
  max_session_duration = 3600
}

# Terraform manages networks, databases and roles, so this policy is broad by nature. It is limited to the services
# Ichnion uses and, for IAM, to names that start with the environment's prefix.
resource "aws_iam_role_policy" "deploy" {
  for_each = aws_iam_role.deploy
  name     = "terraform"
  role     = each.value.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Effect = "Allow"
        Action = ["application-autoscaling:*", "budgets:*", "cloudwatch:*", "ec2:*", "ecs:*", "elasticloadbalancing:*", "lambda:*",
        "logs:*", "rds:*", "scheduler:*", "secretsmanager:*", "ses:*", "sns:*", "sqs:*"]
        Resource  = "*"
        Condition = { StringEqualsIfExists = { "aws:RequestedRegion" = [var.region, "us-east-1"] } }
      },
      { Effect = "Allow", Action = "s3:*", Resource = ["arn:aws:s3:::ichnion-${each.key}-*"] },
      { Effect = "Allow", Action = "iam:*", Resource = ["arn:aws:iam::*:role/ichnion-${each.key}-*"] },
      { Effect = "Allow", Action = "iam:CreateServiceLinkedRole", Resource = "arn:aws:iam::*:role/aws-service-role/*" },
      { Effect = "Allow", Action = "s3:ListBucket", Resource = "arn:aws:s3:::${var.state_bucket}" },
      { Effect = "Allow", Action = ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"], Resource = "arn:aws:s3:::${var.state_bucket}/ichnion/${each.key}.tfstate*" },
    ]
  })
}

output "image_registry" {
  description = "Use as image_registry in dev and prod."
  value       = trimsuffix(aws_ecr_repository.main["api"].repository_url, "-api")
}

output "role_arns" {
  value = merge({ build = aws_iam_role.build.arn }, { for k, r in aws_iam_role.deploy : k => r.arn })
}
