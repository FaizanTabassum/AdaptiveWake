import io
import unittest

from tools.report import summarize


class ReportTest(unittest.TestCase):
    header = "event,elapsed_ms,unix_ms,x,y,z,bpm,accuracy,battery_pct,detail\n"

    def report(self, rows):
        return summarize(io.StringIO(self.header + rows))

    def test_missing_stop_and_unreliable_heart(self):
        result = self.report(
            "start,0,1000,,,,,,80,\n"
            "heart,500,1500,,,,80,0,,\n"
            "heart,600,1600,,,,0,-1,,\n"
            "battery,60000,61000,,,,,,79,\n"
            "motion,60"
        )
        self.assertIn("incomplete", result)
        self.assertIn("Valid heart rate  no readings", result)
        self.assertIn("Motion  no readings", result)
        self.assertIn("80% to 79%", result)

    def test_delayed_batches_and_boundaries(self):
        result = self.report(
            "start,0,1000,,,,,,,\n"
            "heart,90000,91000,,,,60,3,,\n"
            "motion,1000,2000,1,2,3,,3,,\n"
            "motion,2000,3000,1,2,3,,3,,\n"
            "stop,100000,101000,,,,,,,Stopped\n"
        )
        self.assertIn("Motion  2 readings  |  longest interval 98.0 s", result)
        self.assertIn("Valid heart rate  1 reading  |  longest interval 90.0 s", result)
        self.assertNotIn("Battery", result)
