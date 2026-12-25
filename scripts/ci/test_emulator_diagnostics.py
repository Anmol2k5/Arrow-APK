"""Host regression for privacy-bounded AVD failure annotations, not a device run."""
from pathlib import Path
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().with_name("emulator-diagnostics.sh")


class EmulatorDiagnosticTest(unittest.TestCase):
    def summary(self, invocation, files):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            for path, value in files.items():
                (tmp / path).write_bytes(value.encode())
            process = subprocess.run(
                ["bash", "-c", 'set -Eeuo pipefail; source "$1"; cd "$2"; ' + invocation,
                 "test", str(SCRIPT), str(tmp)],
                capture_output=True, text=True, timeout=10
            )
            self.assertEqual(process.returncode, 0, process.stderr)
            return process.stdout.strip()

    def test_previous_and_precise_renderer_diagnostics(self):
        for code in ("U3D_GPU_UNAVAILABLE", "U3D_GPU_UNAVAILABLE_FIRST_COLOR_PIXELS_GPU_CREATE_LINKAGE"):
            with self.subTest(code=code):
                self.assertEqual(
                    self.summary("arrow_avd_u3d_failure_summary renderer.txt render",
                                 {"renderer.txt": "INSTRUMENTATION_RESULT: arrow_stage=UNIVERSAL_RENDER\r\n"
                                                  f"INSTRUMENTATION_RESULT: arrow_error=AssertionError: {code}\r\n"}),
                    f"UNIVERSAL_RENDER ({code})"
                )

    def test_real_files_failure_gets_bounded_code(self):
        self.assertEqual(
            self.summary("arrow_avd_files_failure_summary .", {"files-export-instrumentation.txt":
                "INSTRUMENTATION_RESULT: arrow_error=AssertionError: Could not find Added blue box 1.\n"
                "INSTRUMENTATION_RESULT: arrow_stage=UNIVERSAL_DOCUMENTS\nINSTRUMENTATION_CODE: 0\n"}),
            "SAVE: UNIVERSAL_DOCUMENTS (MISSING_BLUE_BOX_RECEIPT)"
        )

    def test_reinstall_and_post_validation_are_distinct(self):
        passed = "INSTRUMENTATION_RESULT: arrow_result=PASS: actual Android Files export receipts\nINSTRUMENTATION_CODE: -1\n"
        self.assertEqual(self.summary("arrow_avd_files_failure_summary .", {"files-export-instrumentation.txt": passed}),
                         "POST_EXPORT_READBACK_VALIDATION_OR_OVERINSTALL")
        self.assertEqual(self.summary("arrow_avd_files_failure_summary .", {
            "files-export-instrumentation.txt": passed,
            "files-reinstalled-instrumentation.txt":
                "INSTRUMENTATION_RESULT: arrow_stage=UNIVERSAL_DOCUMENTS\n"
                "INSTRUMENTATION_RESULT: arrow_error=AssertionError: Could not find PRIVATE_TEXT\n"}),
            "REINSTALL: UNIVERSAL_DOCUMENTS (MISSING_EXPECTED_CONTROL)")

    def test_invalid_or_duplicate_diagnostics_do_not_escape(self):
        for reason in ["U3D_GPU_INIT%0A::error::private", "U3D_" + "X" * 97,
                       "U3D_GPU_UNAVAILABLE\nINSTRUMENTATION_RESULT: arrow_error=AssertionError: U3D_OTHER"]:
            with self.subTest(reason=reason):
                self.assertEqual(self.summary("arrow_avd_u3d_failure_summary failure.txt render",
                    {"failure.txt": "INSTRUMENTATION_RESULT: arrow_stage=UNTRUSTED_TEXT\n"
                                    "INSTRUMENTATION_RESULT: arrow_error=AssertionError: " + reason + "\n"}),
                                 "UNKNOWN (UNKNOWN)")

    def test_file_steps_distinguish_edit_frame_and_storage_without_leaking_labels(self):
        for stage in ("UNIVERSAL_DOC_EDIT_FRAME","UNIVERSAL_DOC_PROVIDER","UNIVERSAL_DOC_REOPEN_FRAME","UNIVERSAL_DOC_REOPEN_PART"):
            with self.subTest(stage=stage):
                self.assertEqual(self.summary("arrow_avd_u3d_failure_summary trace files", {"trace":
                    f"INSTRUMENTATION_RESULT: arrow_stage={stage}\n"
                    "INSTRUMENTATION_RESULT: arrow_error=AssertionError: Could not find arbitrary text\n"}),
                    f"{stage} (MISSING_EXPECTED_CONTROL)")

    def test_no_report(self):
        self.assertEqual(self.summary("arrow_avd_u3d_failure_summary missing.txt render", {}),
                         "NO_INSTRUMENTATION_REPORT")
        self.assertEqual(self.summary("arrow_avd_files_failure_summary .", {}), "EXPORT_NOT_STARTED")


if __name__ == "__main__":
    unittest.main()
