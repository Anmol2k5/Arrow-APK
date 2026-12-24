import importlib.util
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("diagnostic", Path(__file__).with_name("gradle-diagnostic.py"))
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class GradleDiagnosticTest(unittest.TestCase):
    def test_actual_metadata_failure_is_specific_not_secondary_unresolved_reference(self):
        info = module.diagnose([
            "e: file:///tmp/Foo.kt Unresolved reference 'until'.",
            "e: file:///private/kotlin-stdlib-2.4.0.jar!/x Module was compiled with an incompatible version of Kotlin. "
            "The binary version of its metadata is 2.4.0, expected version is 2.2.0.",
            "Execution failed for task ':arrow-drawing-board:compileReleaseKotlin'.",
        ])
        self.assertEqual(info, {"task": ":arrow-drawing-board:compileReleaseKotlin", "category": "kotlin_metadata",
                                "library_metadata": "2.4.0", "compiler_expected": "2.2.0"})

    def test_does_not_echo_paths_tokens_or_annotation_payloads(self):
        info = module.diagnose(["Could not resolve https://private.example/token=DEMO",
                                "Execution failed for task ':app:assembleRelease%0A::warning'.",
                                "> Task :app:checkReleaseAarMetadata FAILED"])
        self.assertEqual(info, {"task": ":app:checkReleaseAarMetadata", "category": "missing_dependency"})

    def test_multiple_failed_tasks_without_summary_are_not_invented(self):
        self.assertEqual(module.diagnose(["> Task :one FAILED", "> Task :two FAILED"]),
                         {"task": None, "category": "unclassified"})
