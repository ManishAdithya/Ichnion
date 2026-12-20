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
  description = "Leave null to try the stack over plain HTTP with throwaway accounts."
  type        = string
  default     = null
}
