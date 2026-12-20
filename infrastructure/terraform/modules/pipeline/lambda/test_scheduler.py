import json
import os
import sys
import types
import unittest
from unittest import mock

client = mock.Mock()
sys.modules.setdefault("boto3", types.SimpleNamespace(client=lambda name: client))
import scheduler  # noqa: E402


@mock.patch.dict(os.environ, {"QUEUE_URL": "q", "MAX_BACKLOG": "10"})
class SchedulerTest(unittest.TestCase):
    def run_with_backlog(self, backlog):
        client.reset_mock()
        client.get_queue_attributes.return_value = {"Attributes": {"ApproximateNumberOfMessages": str(backlog)}}
        return scheduler.handler({}, None)

    def test_sends_a_tick_the_worker_understands(self):
        self.assertTrue(self.run_with_backlog(10)["sent"])
        body = json.loads(client.send_message.call_args.kwargs["MessageBody"])
        self.assertEqual(set(body), {"type", "id", "correlationId"})
        self.assertEqual(body["type"], "TICK")

    def test_holds_back_when_the_queue_is_long(self):
        self.assertFalse(self.run_with_backlog(11)["sent"])
        client.send_message.assert_not_called()


if __name__ == "__main__":
    unittest.main()
