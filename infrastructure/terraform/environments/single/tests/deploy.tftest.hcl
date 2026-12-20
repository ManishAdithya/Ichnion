mock_provider "aws" {
  # Generated values are random words, so anything AWS would parse needs a realistic stand-in.
  mock_data "aws_iam_policy_document" {
    defaults = { json = "{\"Version\":\"2012-10-17\",\"Statement\":[]}" }
  }
  mock_data "aws_availability_zones" {
    defaults = { names = ["us-east-1a", "us-east-1b", "us-east-1c"] }
  }
  mock_data "aws_region" {
    defaults = { region = "us-east-1" }
  }
  mock_data "aws_caller_identity" {
    defaults = { account_id = "123456789012" }
  }
  mock_resource "aws_iam_role" {
    defaults = { arn = "arn:aws:iam::123456789012:role/mock" }
  }
  mock_resource "aws_sqs_queue" {
    defaults = { arn = "arn:aws:sqs:us-east-1:123456789012:mock", id = "https://sqs.us-east-1.amazonaws.com/123456789012/mock" }
  }
  mock_resource "aws_s3_bucket" {
    defaults = { arn = "arn:aws:s3:::mock", id = "mock" }
  }
  mock_resource "aws_lambda_function" {
    defaults = { arn = "arn:aws:lambda:us-east-1:123456789012:function:mock" }
  }
  mock_resource "aws_sns_topic" {
    defaults = { arn = "arn:aws:sns:us-east-1:123456789012:mock" }
  }
  mock_resource "aws_eip" {
    defaults = { public_ip = "203.0.113.9" }
  }
  mock_resource "aws_lb" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-1:123456789012:loadbalancer/app/mock/1", arn_suffix = "app/mock/1" }
  }
  mock_resource "aws_lb_target_group" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-1:123456789012:targetgroup/mock/1", arn_suffix = "targetgroup/mock/1" }
  }
  mock_resource "aws_lb_listener" {
    defaults = { arn = "arn:aws:elasticloadbalancing:us-east-1:123456789012:listener/app/mock/1/1" }
  }
  mock_resource "aws_ecs_task_definition" {
    defaults = { arn = "arn:aws:ecs:us-east-1:123456789012:task-definition/mock:1" }
  }
  mock_resource "aws_secretsmanager_secret" {
    defaults = { arn = "arn:aws:secretsmanager:us-east-1:123456789012:secret:mock" }
  }
  mock_resource "aws_sesv2_email_identity" {
    defaults = {
      arn = "arn:aws:ses:us-east-1:123456789012:identity/example.com"
    }
  }
}

variables {
  admin_email = "owner@example.com"
  email_from  = "owner@example.com"
}

run "with_ses" {
  assert {
    condition     = output.site == "https://203-0-113-9.sslip.io"
    error_message = "Without a domain the site should use the instance's sslip.io name."
  }
  assert {
    condition     = length(aws_sesv2_email_identity.main) == 1 && !strcontains(aws_instance.main.user_data, "ICHNION_SMTP_HOST")
    error_message = "Without an SMTP host email should go through SES."
  }
  assert {
    condition     = !strcontains(aws_instance.main.user_data, "AWS_ENDPOINT_URL") && !strcontains(aws_instance.main.user_data, "AWS_SECRET")
    error_message = "The server must use the real AWS endpoints and its own role."
  }
  assert {
    condition     = aws_instance.main.metadata_options[0].http_tokens == "required" && aws_instance.main.root_block_device[0].encrypted
    error_message = "The instance must require IMDSv2 and encrypt its disk."
  }
  assert {
    condition     = toset([for r in aws_security_group.main.ingress : r.from_port]) == toset([80, 443])
    error_message = "Only web traffic may come in."
  }
}
