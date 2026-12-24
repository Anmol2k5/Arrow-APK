"""Exercise the actual shell wrapper using a disposable Gradle process fixture."""
from pathlib import Path
import os
import subprocess
import tempfile
import unittest

WRAPPER = Path(__file__).with_name("run-gradle-release.sh").resolve()
MARKER_FAILURE = """Build file '/tmp/mobile/node_modules/@react-native/gradle-plugin/build.gradle.kts' line: 8
Plugin [id: 'org.jetbrains.kotlin.jvm', version: '2.2.0', apply: false] was not found in any of the following sources:
- Plugin Repositories (could not resolve plugin artifact 'org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin:2.2.0')
"""


class GradleReleaseRetryTest(unittest.TestCase):
    def invoke(self, first, second="", second_status=0):
        with tempfile.TemporaryDirectory() as directory:
            work = Path(directory)
            gradle = work / "gradlew"
            gradle.write_text("""#!/bin/bash
printf '%s\\n' "$*" >> calls
if test "$(wc -l < calls)" = 1; then cat first; exit 21; fi
cat second
exit "$FIXTURE_SECOND_STATUS"
""")
            gradle.chmod(0o755)
            sleep = work / "sleep"
            sleep.write_text("#!/bin/bash\nexit 0\n")
            sleep.chmod(0o755)
            (work / "first").write_text(first)
            (work / "second").write_text(second)
            env = dict(os.environ, PATH=str(work) + ":" + os.environ["PATH"],
                       FIXTURE_SECOND_STATUS=str(second_status))
            result = subprocess.run(["bash", WRAPPER, work / "gradle.log", gradle, ":app:assembleRelease"],
                                    cwd=work, env=env, capture_output=True, text=True)
            return (result.returncode, (work / "calls").read_text().splitlines(),
                    (work / "gradle.log").read_text(), (work / "gradle-first-attempt.log").exists())

    def test_exact_transient_failure_retried_and_refreshed_once(self):
        self.assertEqual(self.invoke(MARKER_FAILURE, "success"), (0, [":app:assembleRelease",
                        ":app:assembleRelease --refresh-dependencies"], "success", True))

    def test_retry_failure_not_suppressed_or_replayed(self):
        self.assertEqual(self.invoke(MARKER_FAILURE, "again failed", 32), (32, [":app:assembleRelease",
                        ":app:assembleRelease --refresh-dependencies"], "again failed", True))

    def test_compile_and_unrelated_resolution_never_retried(self):
        for first in [MARKER_FAILURE.replace("2.2.0", "2.4.0"), MARKER_FAILURE + "Execution failed for task ':app:compileReleaseKotlin'.",
                      MARKER_FAILURE.replace("@react-native", "@some-other-build"), "> Task :compile FAILED"]:
            with self.subTest(first=first):
                self.assertEqual(self.invoke(first), (21, [":app:assembleRelease"], first, False))
