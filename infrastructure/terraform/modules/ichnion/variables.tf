variable "name" {
  description = "Prefix for every resource, for example ichnion-dev."
  type        = string
}

variable "base_url" {
  description = "Public address of the site, used in emails and cookies. Starts with https:// whenever certificate_arn is set."
  type        = string
}

variable "certificate_arn" {
  description = "ACM certificate for the load balancer. Null serves plain HTTP, which is acceptable only for a short-lived dev environment."
  type        = string
  default     = null
}

variable "vpc_cidr" {
  type    = string
  default = "10.40.0.0/16"
}

variable "use_nat_gateway" {
  description = "false: tasks get public IPs and no inbound access (no NAT cost). true: tasks have private IPs behind one NAT gateway per zone."
  type        = bool
  default     = false
}

variable "image_registry" {
  description = "ECR registry and prefix, for example 123456789012.dkr.ecr.us-east-1.amazonaws.com/ichnion."
  type        = string
}

variable "image_tag" {
  description = "Tag of the images to run. The deploy workflow passes the commit SHA."
  type        = string
}

variable "email_domain" {
  description = "Domain to send email from. Its DKIM records must be added to DNS (see the outputs)."
  type        = string
}

variable "admin_emails" {
  type    = list(string)
  default = []
}

variable "alert_email" {
  description = "Receives alarms and budget warnings. Null creates the alarms without a subscriber."
  type        = string
  default     = null
}

variable "monthly_budget_usd" {
  description = "AWS warns at 80% of this amount. It does not stop spending."
  type        = number
  default     = 60
}

variable "db_instance_class" {
  type    = string
  default = "db.t4g.micro"
}

variable "db_multi_az" {
  type    = bool
  default = false
}

variable "db_backup_days" {
  type    = number
  default = 1
}

variable "protect_data" {
  description = "Blocks deletion of the database and the snapshot bucket, and takes a final database snapshot."
  type        = bool
  default     = true
}

variable "web_count" {
  type    = number
  default = 1
}

variable "worker_min_count" {
  type    = number
  default = 1
}

variable "worker_max_count" {
  type    = number
  default = 2
}

variable "worker_use_spot" {
  description = "Interrupted workers are safe: SQS delivers their jobs again."
  type        = bool
  default     = true
}

variable "render_enabled" {
  description = "Allow JavaScript rendering. Chromium needs the larger worker size."
  type        = bool
  default     = true
}

variable "monitors_per_user" {
  type    = number
  default = 25
}

variable "schedule_minutes" {
  description = "How often due monitors are looked for."
  type        = number
  default     = 5
}

variable "log_retention_days" {
  type    = number
  default = 14
}
