variable "name" {
  description = "Prefix for every resource."
  type        = string
}

variable "protect_data" {
  description = "Refuse to delete a bucket that still holds snapshots."
  type        = bool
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
