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


class TimelineTest(unittest.TestCase):
    def compare(self, rows):
        from tools.report import samsung_stages
        # Watch intervals end at 00:00:30, 00:01:00 and 00:01:30 UTC on 2027-01-01.
        watch = ReportTest.header + (
            "start,0,1798761600000,,,,,,90,\n"
            "stage,30000,1798761630000,,,,,,,LIGHT 0.75\n"
            "stage,60000,1798761660000,,,,,,,UNKNOWN\n"
            "stage,90000,1798761690000,,,,,,,REM 0.71\n"
            "awake,31000,1798761631000,,,,,,,User marked awake\n"
            "candidate,60000,1798761660000,,,,,,,Silent light sleep pick\n"
            "rmssd,30000,1798761630000,,,,,,,24.6\n"
            "stop,90000,1798761690000,,,,,,88,Stopped\n"
        )
        reference = io.StringIO("com.samsung.health.sleep_stage,12,\n"
                                "stage,end_time,start_time,time_offset,\n" + rows)
        return summarize(io.StringIO(watch), samsung_stages(reference))

    def test_partial_overlap_boundaries_and_utc(self):
        result = self.compare(
            "40002,2027-01-01 00:00:15.000,2027-01-01 00:00:00.000,UTC+0530,\n"
            "40003,1798761660000,1798761615000,UTC+0530,\n"
            "40004,2027-01-01T05:31:30+05:30,2027-01-01T05:31:00+05:30,,\n"
        )
        self.assertIn("75.0% over 1.0 min", result)
        self.assertIn("Samsung stage at light sleep candidate  REM", result)
        self.assertIn("Stages scored  2/3", result)
        self.assertIn("1 unscored", result)
        self.assertIn("24.6 ms", result)

    def test_duplicate_missing_and_conflicting_intervals(self):
        row = "40001,1798761630000,1798761600000,,\n"
        self.assertIn("0.0% over 0.5 min", self.compare(row * 2))
        with self.assertRaisesRegex(ValueError, "Overlapping"):
            self.compare(row + "40002,1798761631000,1798761601000,,\n")
        with self.assertRaisesRegex(ValueError, "No scored overlap"):
            self.compare("40001,1798761660000,1798761630000,,\n")
        with self.assertRaisesRegex(ValueError, "No scored overlap"):
            self.compare("40004,1798961630000,1798961600000,,\n")
