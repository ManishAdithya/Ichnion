"""Sends one tick to the jobs queue. The worker does the scheduling, so this needs no database access."""

import json
import os
import uuid

import boto3

sqs = boto3.client("sqs")


def handler(event, context):
    queue_url = os.environ["QUEUE_URL"]
    attributes = sqs.get_queue_attributes(QueueUrl=queue_url, AttributeNames=["ApproximateNumberOfMessages"])
    backlog = int(attributes["Attributes"]["ApproximateNumberOfMessages"])
    if backlog > int(os.environ["MAX_BACKLOG"]):
        print(json.dumps({"level": "WARN", "message": "Tick skipped: the queue is behind", "backlog": backlog}))
        return {"sent": False, "backlog": backlog}

    correlation_id = str(uuid.uuid4())
    body = {"type": "TICK", "id": None, "correlationId": correlation_id}
    sqs.send_message(QueueUrl=queue_url, MessageBody=json.dumps(body))
    print(json.dumps({"level": "INFO", "message": "Tick sent", "backlog": backlog, "correlationId": correlation_id}))
    return {"sent": True, "backlog": backlog}
