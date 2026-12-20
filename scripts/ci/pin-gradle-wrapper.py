from pathlib import Path
import sys

p = Path(sys.argv[1])
text = p.read_text()
expected = r"distributionUrl=https\://services.gradle.org/distributions/gradle-9.4.1-bin.zip"
checksum = "distributionSha256Sum=2ab2958f2a1e51120c326cad6f385153bb11ee93b3c216c5fccebfdfbb7ec6cb"
assert [line for line in text.splitlines() if line.startswith("distributionUrl=")] == [expected]
pins = [line for line in text.splitlines() if line.startswith("distributionSha256Sum=")]
if not pins:
    p.write_text(text.rstrip("\n") + "\n" + checksum + "\n")
else:
    assert pins == [checksum]
