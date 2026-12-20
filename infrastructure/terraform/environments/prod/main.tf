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
    tags = { Project = "ichnion", Environment = "prod", ManagedBy = "terraform" }
  }
}

module "ichnion" {
  source = "../../modules/ichnion"

  name            = "ichnion-prod"
  base_url        = var.base_url
  certificate_arn = var.certificate_arn
  image_registry  = var.image_registry
  image_tag       = var.image_tag
  email_domain    = var.email_domain
  admin_emails    = var.admin_emails
  alert_email     = var.alert_email == "" ? null : var.alert_email # CI passes "" when unset

  protect_data       = true
  db_instance_class  = "db.t4g.small"
  db_multi_az        = true
  db_backup_days     = 14
  web_count          = 2
  worker_min_count   = 1
  worker_max_count   = 4
  worker_use_spot    = false
  render_enabled     = true
  log_retention_days = 30
  monthly_budget_usd = 250

  # Set to true to give tasks private addresses. It adds two NAT gateways. See docs/COSTS.md.
  use_nat_gateway = false
}
