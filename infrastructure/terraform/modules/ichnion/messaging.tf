module "pipeline" {
  source             = "../pipeline"
  name               = var.name
  protect_data       = var.protect_data
  schedule_minutes   = var.schedule_minutes
  log_retention_days = var.log_retention_days
}

resource "aws_sesv2_email_identity" "main" {
  email_identity = var.email_domain
}
