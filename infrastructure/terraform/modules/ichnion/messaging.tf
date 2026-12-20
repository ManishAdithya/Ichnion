# Keep in step with infrastructure/docker/localstack/init.sh.
locals {
  queues = toset(["jobs", "interactive", "events"])
}

resource "aws_sqs_queue" "dead" {
  for_each                  = local.queues
  name                      = "${var.name}-${each.key}-dlq"
  message_retention_seconds = 1209600
  sqs_managed_sse_enabled   = true
}

resource "aws_sqs_queue" "main" {
  for_each = local.queues
  name     = "${var.name}-${each.key}"
  # Longer than a job's five-minute lease, so a redelivered message finds the lease expired.
  visibility_timeout_seconds = 360
  receive_wait_time_seconds  = 10
  message_retention_seconds  = 345600
  sqs_managed_sse_enabled    = true
  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.dead[each.key].arn
    maxReceiveCount     = 5
  })
}

resource "aws_sqs_queue_redrive_allow_policy" "dead" {
  for_each  = local.queues
  queue_url = aws_sqs_queue.dead[each.key].id
  redrive_allow_policy = jsonencode({
    redrivePermission = "byQueue"
    sourceQueueArns   = [aws_sqs_queue.main[each.key].arn]
  })
}

resource "aws_sesv2_email_identity" "main" {
  email_identity = var.email_domain
}

# Every few minutes EventBridge runs a small function that asks the workers to look for due monitors. It holds
# back when the queue is already long, so an outage does not leave a pile of stale ticks behind.
data "archive_file" "scheduler" {
  type        = "zip"
  source_file = "${path.module}/lambda/scheduler.py"
  output_path = "${path.module}/build/scheduler.zip"
}

resource "aws_cloudwatch_log_group" "scheduler" {
  name              = "/aws/lambda/${var.name}-scheduler"
  retention_in_days = var.log_retention_days
}

resource "aws_lambda_function" "scheduler" {
  function_name    = "${var.name}-scheduler"
  role             = aws_iam_role.scheduler_lambda.arn
  filename         = data.archive_file.scheduler.output_path
  source_code_hash = data.archive_file.scheduler.output_base64sha256
  runtime          = "python3.13"
  architectures    = ["arm64"]
  handler          = "scheduler.handler"
  memory_size      = 128
  timeout          = 15
  environment {
    variables = {
      QUEUE_URL   = aws_sqs_queue.main["jobs"].id
      MAX_BACKLOG = "500"
    }
  }
  depends_on = [aws_cloudwatch_log_group.scheduler, aws_iam_role_policy.scheduler_lambda]
}

resource "aws_scheduler_schedule" "tick" {
  name                = "${var.name}-tick"
  description         = "Starts a monitoring tick"
  schedule_expression = "rate(${var.schedule_minutes} minutes)"
  flexible_time_window { mode = "OFF" }
  target {
    arn      = aws_lambda_function.scheduler.arn
    role_arn = aws_iam_role.eventbridge.arn
    retry_policy {
      maximum_retry_attempts       = 1
      maximum_event_age_in_seconds = 120
    }
  }
}
