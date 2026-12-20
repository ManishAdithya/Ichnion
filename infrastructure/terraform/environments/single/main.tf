# Ichnion on one small EC2 instance, using real S3, SQS, Lambda and EventBridge. Meant to fit a new account's credits.
terraform {
  required_version = ">= 1.11"
  required_providers {
    aws = { source = "hashicorp/aws", version = "~> 6.0" }
  }
  # State stays on your machine. For a team, add the same S3 backend as the other environments.
}

provider "aws" {
  region = var.region
  default_tags {
    tags = { Project = "ichnion", Environment = "single", ManagedBy = "terraform" }
  }
}

locals {
  name   = "ichnion-single"
  domain = var.domain != "" ? var.domain : "${replace(aws_eip.main.public_ip, ".", "-")}.sslip.io"
}

module "pipeline" {
  source             = "../../modules/pipeline"
  name               = local.name
  protect_data       = false
  log_retention_days = 7
}

resource "aws_vpc" "main" {
  cidr_block           = "10.50.0.0/16"
  enable_dns_hostnames = true
  tags                 = { Name = local.name }
}

resource "aws_internet_gateway" "main" {
  vpc_id = aws_vpc.main.id
}

resource "aws_subnet" "main" {
  vpc_id     = aws_vpc.main.id
  cidr_block = "10.50.1.0/24"
  tags       = { Name = local.name }
}

resource "aws_route_table" "main" {
  vpc_id = aws_vpc.main.id
  route {
    cidr_block = "0.0.0.0/0"
    gateway_id = aws_internet_gateway.main.id
  }
}

resource "aws_route_table_association" "main" {
  subnet_id      = aws_subnet.main.id
  route_table_id = aws_route_table.main.id
}

# No SSH. Open a shell with: aws ssm start-session --target <instance_id>
resource "aws_security_group" "main" {
  name_prefix = "${local.name}-"
  description = "Web traffic in; web and mail submission out"
  vpc_id      = aws_vpc.main.id
  dynamic "ingress" {
    for_each = [80, 443]
    content {
      from_port   = ingress.value
      to_port     = ingress.value
      protocol    = "tcp"
      cidr_blocks = ["0.0.0.0/0"]
    }
  }
  dynamic "egress" {
    for_each = [80, 443, 465, 587]
    content {
      from_port   = egress.value
      to_port     = egress.value
      protocol    = "tcp"
      cidr_blocks = ["0.0.0.0/0"]
    }
  }
  lifecycle { create_before_destroy = true }
}

resource "aws_iam_role" "main" {
  name_prefix = "${local.name}-"
  assume_role_policy = jsonencode({
    Version   = "2012-10-17"
    Statement = [{ Effect = "Allow", Action = "sts:AssumeRole", Principal = { Service = "ec2.amazonaws.com" } }]
  })
}

resource "aws_iam_role_policy_attachment" "ssm" {
  role       = aws_iam_role.main.name
  policy_arn = "arn:aws:iam::aws:policy/AmazonSSMManagedInstanceCore"
}

resource "aws_iam_role_policy" "main" {
  name = "ichnion"
  role = aws_iam_role.main.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = concat([
      {
        Effect   = "Allow"
        Action   = ["sqs:SendMessage", "sqs:ReceiveMessage", "sqs:DeleteMessage", "sqs:GetQueueAttributes"]
        Resource = [for q in module.pipeline.queues : q.arn]
      },
      { Effect = "Allow", Action = ["s3:GetObject", "s3:PutObject", "s3:DeleteObject"], Resource = "${module.pipeline.bucket.arn}/snapshots/*" },
      { Effect = "Allow", Action = "s3:PutObject", Resource = "${module.pipeline.bucket.arn}/backups/*" },
      { Effect = "Allow", Action = "s3:ListBucket", Resource = module.pipeline.bucket.arn },
      ], var.smtp_host == "" ? [{ Effect = "Allow", Action = "ses:SendEmail", Resource = "*" }] : [
      { Effect = "Allow", Action = "ssm:GetParameter", Resource = "arn:aws:ssm:${var.region}:*:parameter${var.smtp_password_parameter}" },
    ])
  })
}

resource "aws_iam_instance_profile" "main" {
  name_prefix = "${local.name}-"
  role        = aws_iam_role.main.name
}

data "aws_ssm_parameter" "image" {
  name = "/aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-arm64"
}

resource "aws_eip" "main" {
  domain = "vpc"
  tags   = { Name = local.name }
}

resource "aws_eip_association" "main" {
  instance_id   = aws_instance.main.id
  allocation_id = aws_eip.main.id
}

resource "aws_instance" "main" {
  ami                         = data.aws_ssm_parameter.image.value
  instance_type               = var.instance_type
  subnet_id                   = aws_subnet.main.id
  vpc_security_group_ids      = [aws_security_group.main.id]
  iam_instance_profile        = aws_iam_instance_profile.main.name
  associate_public_ip_address = true
  user_data_replace_on_change = false
  user_data = templatefile("${path.module}/boot.sh.tftpl", {
    region        = var.region
    public_ip     = aws_eip.main.public_ip
    repository    = var.repository
    domain        = local.domain
    admin_email   = var.admin_email
    email_from    = var.email_from
    bucket        = module.pipeline.bucket.id
    queues        = module.pipeline.queues
    smtp_host     = var.smtp_host
    smtp_username = var.smtp_username
    smtp_password = var.smtp_password_parameter
  })
  metadata_options {
    http_tokens                 = "required"
    http_put_response_hop_limit = 2 # One more than usual, so that containers can use the instance's role.
  }
  root_block_device {
    volume_type = "gp3"
    volume_size = 20
    encrypted   = true
  }
  # A newer Amazon Linux image must not replace the machine that holds the database.
  lifecycle { ignore_changes = [ami, user_data] }
  tags       = { Name = local.name }
  depends_on = [aws_iam_role_policy.main, aws_route_table_association.main]
}

# Without an SMTP server email goes through SES, which at first only writes to addresses you have confirmed.
resource "aws_sesv2_email_identity" "main" {
  count          = var.smtp_host == "" ? 1 : 0
  email_identity = var.email_from
}

resource "aws_sns_topic" "alerts" {
  name = "${local.name}-alerts"
}

resource "aws_sns_topic_subscription" "alerts" {
  topic_arn = aws_sns_topic.alerts.arn
  protocol  = "email"
  endpoint  = var.admin_email
}

resource "aws_cloudwatch_metric_alarm" "dead_letters" {
  for_each            = module.pipeline.dead_letter_queues
  alarm_name          = "${local.name}-dead-letters-${each.key}"
  alarm_description   = "Messages failed five times."
  namespace           = "AWS/SQS"
  metric_name         = "ApproximateNumberOfMessagesVisible"
  statistic           = "Maximum"
  dimensions          = { QueueName = each.value.name }
  comparison_operator = "GreaterThanThreshold"
  threshold           = 0
  period              = 300
  evaluation_periods  = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_sns_topic.alerts.arn]
}

resource "aws_cloudwatch_metric_alarm" "instance" {
  alarm_name          = "${local.name}-instance"
  alarm_description   = "The server is failing its status checks."
  namespace           = "AWS/EC2"
  metric_name         = "StatusCheckFailed"
  statistic           = "Maximum"
  dimensions          = { InstanceId = aws_instance.main.id }
  comparison_operator = "GreaterThanThreshold"
  threshold           = 0
  period              = 300
  evaluation_periods  = 2
  alarm_actions       = [aws_sns_topic.alerts.arn]
}

resource "aws_budgets_budget" "monthly" {
  name         = "${local.name}-monthly"
  budget_type  = "COST"
  limit_amount = "25"
  limit_unit   = "USD"
  time_unit    = "MONTHLY"
  notification {
    comparison_operator        = "GREATER_THAN"
    threshold                  = 80
    threshold_type             = "PERCENTAGE"
    notification_type          = "ACTUAL"
    subscriber_email_addresses = [var.admin_email]
  }
}

output "site" {
  value = "https://${local.domain}"
}

output "instance_id" {
  value = aws_instance.main.id
}
