output "queues" {
  value = { for k, q in aws_sqs_queue.main : k => { id = q.id, arn = q.arn, name = q.name } }
}

output "dead_letter_queues" {
  value = { for k, q in aws_sqs_queue.dead : k => { id = q.id, name = q.name } }
}

output "bucket" {
  value = { id = aws_s3_bucket.snapshots.id, arn = aws_s3_bucket.snapshots.arn }
}

output "scheduler_function" {
  value = aws_lambda_function.scheduler.function_name
}
