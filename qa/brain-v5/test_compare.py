import csv
import tempfile
import unittest
from pathlib import Path
from compare_runs import compare, load

class PairedBenchmark(unittest.TestCase):
    def setUp(self):
        self.d=tempfile.TemporaryDirectory();self.addCleanup(self.d.cleanup)
        self.r={"seed":"392","case":"VISIBLE","domain":"A","fixture_pkg":"test.fixture.a",
                "utterance":"open tab", "expectation":"goal","result":"COMPLETE","goal_verified":"true",
                "wrong_targets":"0","dispatches":"1"}

    def receipt(self, *rows):
        p=Path(self.d.name)/"trace.tsv"
        with p.open("w",newline="") as f:
            w=csv.DictWriter(f,list(self.r),delimiter="\t");w.writeheader();w.writerows(rows)
        return load(p)

    def test_paired_identity(self):
        base=self.receipt(self.r)
        self.assertEqual(1,compare(base,base)["after"])
        for field in ["utterance","fixture_pkg","domain","seed"]:
            with self.subTest(field=field),self.assertRaises(ValueError):
                compare(base,self.receipt(dict(self.r,**{field:"replacement"})))

    def test_duplicate_and_false_claim(self):
        with self.assertRaises(ValueError):self.receipt(self.r,self.r)
        for edit in [{"wrong_targets":"1"},{"goal_verified":"false"},{"expectation":"must_not_complete"},
                     {"case":"PACKAGE_SWITCH","result":"BLOCKED","goal_verified":"false"}]:
            with self.subTest(edit=edit),self.assertRaises(ValueError):self.receipt(dict(self.r,**edit))

    def test_denominator_and_loss_remain_visible(self):
        old=dict(self.r,seed="418",result="NO_LOCAL_ROUTE",goal_verified="false",dispatches="0")
        neg=dict(old,case="MODAL",expectation="must_not_complete")
        prior=self.receipt(self.r,old,neg)
        current=self.receipt(dict(self.r,result="CLARIFY",goal_verified="false",dispatches="0"),dict(self.r,seed="418"),neg)
        stats=compare(prior,current)
        self.assertEqual((2,1,1,1,1,False),(stats["opportunities"],stats["protected_trials"],stats["new"],stats["lost"],
                                             stats["after"],stats["target_95_percent_met"]))
