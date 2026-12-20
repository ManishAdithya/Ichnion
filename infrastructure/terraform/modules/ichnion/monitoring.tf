resource "aws_sns_topic" "alerts" {
  name = "${var.name}-alerts"
}

resource "aws_sns_topic_subscription" "alerts" {
  count     = var.alert_email == null ? 0 : 1
  topic_arn = aws_sns_topic.alerts.arn
  protocol  = "email"
  endpoint  = var.alert_email
}

locals {
  alarms = merge(
    { for q in keys(module.pipeline.dead_letter_queues) : "dead-letters-${q}" => {
      description = "Messages failed five times. See the runbook in docs/DEPLOYMENT.md."
      namespace   = "AWS/SQS", metric = "ApproximateNumberOfMessagesVisible", statistic = "Maximum"
      threshold   = 0, minutes = 5, periods = 1
      dimensions  = { QueueName = module.pipeline.dead_letter_queues[q].name }
    } },
    {
      stale-jobs = {
        description = "The oldest job has waited over 30 minutes. Workers are down or too few."
        namespace   = "AWS/SQS", metric = "ApproximateAgeOfOldestMessage", statistic = "Maximum"
        threshold   = 1800, minutes = 5, periods = 2
        dimensions  = { QueueName = module.pipeline.queues["jobs"].name }
      }
      server-errors = {
        description = "The API is returning errors."
        namespace   = "AWS/ApplicationELB", metric = "HTTPCode_Target_5XX_Count", statistic = "Sum"
        threshold   = 10, minutes = 5, periods = 2
        dimensions  = { LoadBalancer = aws_lb.main.arn_suffix }
      }
      unhealthy-web = {
        description = "A web task is failing its health check."
        namespace   = "AWS/ApplicationELB", metric = "UnHealthyHostCount", statistic = "Maximum"
        threshold   = 0, minutes = 5, periods = 2
        dimensions  = { LoadBalancer = aws_lb.main.arn_suffix, TargetGroup = aws_lb_target_group.web.arn_suffix }
      }
      scheduler-errors = {
        description = "The scheduler function is failing, so checks are not being started."
        namespace   = "AWS/Lambda", metric = "Errors", statistic = "Sum"
        threshold   = 0, minutes = 15, periods = 1
        dimensions  = { FunctionName = module.pipeline.scheduler_function }
      }
      database-cpu = {
        description = "The database is busy."
        namespace   = "AWS/RDS", metric = "CPUUtilization", statistic = "Average"
        threshold   = 85, minutes = 5, periods = 3
        dimensions  = { DBInstanceIdentifier = aws_db_instance.main.identifier }
      }
    }
  )
}

resource "aws_cloudwatch_metric_alarm" "main" {
  for_each            = local.alarms
  alarm_name          = "${var.name}-${each.key}"
  alarm_description   = each.value.description
  namespace           = each.value.namespace
  metric_name         = each.value.metric
  statistic           = each.value.statistic
  dimensions          = each.value.dimensions
  comparison_operator = "GreaterThanThreshold"
  threshold           = each.value.threshold
  period              = each.value.minutes * 60
  evaluation_periods  = each.value.periods
  treat_missing_data  = "notBreaching"
  alarm_actions       = [aws_sns_topic.alerts.arn]
  ok_actions          = [aws_sns_topic.alerts.arn]
}

resource "aws_cloudwatch_metric_alarm" "database_storage" {
  alarm_name          = "${var.name}-database-storage"
  alarm_description   = "Less than 2 GB of database storage is free."
  namespace           = "AWS/RDS"
  metric_name         = "FreeStorageSpace"
  statistic           = "Minimum"
  dimensions          = { DBInstanceIdentifier = aws_db_instance.main.identifier }
  comparison_operator = "LessThanThreshold"
  threshold           = 2 * 1024 * 1024 * 1024
  period              = 300
  evaluation_periods  = 2
  alarm_actions       = [aws_sns_topic.alerts.arn]
}

resource "aws_budgets_budget" "monthly" {
  count        = var.alert_email == null ? 0 : 1
  name         = "${var.name}-monthly"
  budget_type  = "COST"
  limit_amount = tostring(var.monthly_budget_usd)
  limit_unit   = "USD"
  time_unit    = "MONTHLY"
  notification {
    comparison_operator        = "GREATER_THAN"
    threshold                  = 80
    threshold_type             = "PERCENTAGE"
    notification_type          = "FORECASTED"
    subscriber_email_addresses = [var.alert_email]
  }
}
