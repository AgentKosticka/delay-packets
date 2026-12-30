import unittest

from batch import plan
from publish import Failure


class BatchTest(unittest.TestCase):
    def test_skip_existing_release(self):
        games = ["26.1", "26.4.1"]
        self.assertEqual(plan(games, "1.3.1", ["v1.3.1+26.4.1", "v1.2.0+26.1"]),
                         [("26.1", "v1.3.1+26.1")])

    def test_invalid_matrix(self):
        for games in ([], ["26.1", "26.1"]):
            with self.assertRaises(Failure):
                plan(games, "1.3.1", [])
