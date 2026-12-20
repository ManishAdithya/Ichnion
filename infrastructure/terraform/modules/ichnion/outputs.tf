output "load_balancer_dns" {
  description = "Point your domain here with a CNAME or alias record."
  value       = aws_lb.main.dns_name
}

output "email_dkim_records" {
  description = "Add these CNAME records so SES can send as your domain."
  value = [for t in aws_sesv2_email_identity.main.dkim_signing_attributes[0].tokens : {
    name  = "${t}._domainkey.${var.email_domain}"
    type  = "CNAME"
    value = "${t}.dkim.amazonses.com"
  }]
}

output "cluster" {
  value = aws_ecs_cluster.main.name
}

output "queues" {
  value = { for name, q in aws_sqs_queue.main : name => q.id }
}

output "dead_letter_queues" {
  value = { for name, q in aws_sqs_queue.dead : name => q.id }
}

output "snapshot_bucket" {
  value = aws_s3_bucket.snapshots.id
}
