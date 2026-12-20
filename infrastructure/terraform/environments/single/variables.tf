variable "region" {
  type    = string
  default = "us-east-1"
}

variable "instance_type" {
  description = "t4g.small has the 2 GB of memory Ichnion needs."
  type        = string
  default     = "t4g.small"
}

variable "repository" {
  type    = string
  default = "https://github.com/ManishAdithya/Ichnion.git"
}

variable "domain" {
  description = "Leave empty for a free address such as 1-2-3-4.sslip.io. Otherwise point the domain at the instance."
  type        = string
  default     = ""
}

variable "admin_email" {
  description = "Becomes the administrator, and receives alarms and budget warnings."
  type        = string
}

variable "email_from" {
  type = string
}

variable "smtp_host" {
  description = "For example smtp.gmail.com. Empty sends through Amazon SES."
  type        = string
  default     = ""
}

variable "smtp_username" {
  type    = string
  default = ""
}

variable "smtp_password_parameter" {
  description = "Name of an SSM SecureString you create by hand, so the password is never in Terraform."
  type        = string
  default     = "/ichnion/smtp-password"
}
