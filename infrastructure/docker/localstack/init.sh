#!/bin/bash
# Creates what Terraform creates in AWS. Keep queue settings in step with infrastructure/terraform/modules/ichnion/messaging.tf.
set -euo pipefail

awslocal s3 mb s3://ichnion-snapshots
awslocal ses verify-email-identity --email-address no-reply@ichnion.local

for name in jobs interactive events; do
  awslocal sqs create-queue --queue-name "ichnion-$name-dlq" --attributes MessageRetentionPeriod=1209600 > /dev/null
  awslocal sqs create-queue --queue-name "ichnion-$name" --attributes "{
    \"VisibilityTimeout\": \"360\",
    \"ReceiveMessageWaitTimeSeconds\": \"10\",
    \"RedrivePolicy\": \"{\\\"deadLetterTargetArn\\\":\\\"arn:aws:sqs:us-east-1:000000000000:ichnion-$name-dlq\\\",\\\"maxReceiveCount\\\":\\\"5\\\"}\"
  }" > /dev/null
done
echo "Ichnion resources ready"
