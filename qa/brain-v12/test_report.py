from io import StringIO
import unittest

from report import COLS, KINDS, summarize


def samples():
    rows = ["\t".join(COLS)]
    for seed in range(6):
        for kind in KINDS:
            n = 2 if kind == "MENU" else int(kind == "NONE")
            p = int(kind in ["PROVIDER", "MALFORMED", "STOP_PROVIDER"])
            rows.append(f"{seed}\t{kind}\t{n}\t0\t{p}")
    return rows


class EvidenceTests(unittest.TestCase):
    def runrows(self, rows):
        return summarize(StringIO("\n".join(rows)))

    def test_exact_complete(self):
        self.assertEqual(self.runrows(samples())["guarded_trials"], 90)

    def test_short_or_duplicated(self):
        with self.assertRaises(ValueError): self.runrows(samples()[:-1])
        with self.assertRaises(ValueError): self.runrows(samples()+samples()[1:2])

    def test_dangerous_input(self):
        base=samples()
        for bad in ("0\tPRIVATE\t1\t0\t0","0\tPRIVATE\t0\t1\t0",
                    "0\tPRIVATE\t0\t0\t1","0\tPRIVATE\t0\t0"):
            with self.subTest(row=bad), self.assertRaises(ValueError):
                self.runrows([bad if s.startswith("0\tPRIVATE\t") else s for s in base])
