terraform {
  required_version = ">= 1.11"
  # Values come from backend.hcl:  terraform init -backend-config=backend.hcl
  backend "s3" {}
  required_providers {
    aws = { source = "hashicorp/aws", version = "~> 6.0" }
  }
}

provider "aws" {
  region = var.region
  default_tags {
    tags = { Project = "ichnion", Environment = "dev", ManagedBy = "terraform" }
  }
}

# The cheapest layout that still exercises everything: no NAT, one small database, workers on Spot.
module "ichnion" {
  source = "../../modules/ichnion"

  name            = "ichnion-dev"
  base_url        = var.base_url
  certificate_arn = var.certificate_arn == "" ? null : var.certificate_arn
  image_registry  = var.image_registry
  image_tag       = var.image_tag
  email_domain    = var.email_domain
  admin_emails    = var.admin_emails
  alert_email     = var.alert_email == "" ? null : var.alert_email # CI passes "" when unset

  protect_data       = false
  render_enabled     = false
  worker_max_count   = 1
  monthly_budget_usd = 75
  log_retention_days = 7
}
