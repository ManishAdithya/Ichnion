variable "region" {
  type    = string
  default = "us-east-1"
}

variable "image_registry" {
  type = string
}

variable "image_tag" {
  type = string
}

variable "base_url" {
  type = string
}

variable "email_domain" {
  type = string
}

variable "admin_emails" {
  type    = list(string)
  default = []
}

variable "alert_email" {
  type    = string
  default = null
}

variable "certificate_arn" {
  description = "ACM certificate for base_url. Production always uses HTTPS."
  type        = string
  validation {
    condition     = startswith(var.certificate_arn, "arn:aws:acm:")
    error_message = "Production needs an ACM certificate ARN."
  }
}
