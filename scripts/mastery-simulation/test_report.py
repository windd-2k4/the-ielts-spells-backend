import importlib.util
import tempfile
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("simulation_report", Path(__file__).with_name("run.py"))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class ReportTests(unittest.TestCase):
    def test_report_preserves_errors_and_na_instead_of_claiming_v2_always_wins(self):
        with tempfile.TemporaryDirectory() as folder:
            p = Path(folder)
            (p / "curves.csv").write_text("scenario,model,format,presented,true_ability,mean_answered,mean_mastery,mae,rmse,mean_support,false_mastered_fraction\n" + "".join(f"example,{m},{t},200,.4,180,.5,.1,.12,.8,0\n" for m in ("weighted-average-v1", "weighted-average-v2") for t in ("SENTENCE_COMPLETION", "TRUE_FALSE_NOT_GIVEN", "MULTIPLE_CHOICE")))
            (p / "priority.csv").write_text("scenario,model,presented,valid_rank_learners,weakest_top1_accuracy,pairwise_accuracy,engine_priority_accuracy\nexample,weighted-average-v1,200,10,.7,.8,.7\nexample,weighted-average-v2,200,10,.6,.7,.6\n")
            module.analyze(p)
            report = (p / "report.md").read_text()
            self.assertIn("60.0%", report)
            self.assertIn("not fitted student data", report)
            self.assertTrue((p / "summary.png").exists())


if __name__ == "__main__":
    unittest.main()
