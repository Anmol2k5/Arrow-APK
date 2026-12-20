#!/usr/bin/env python3
"""Read one verified v2 test signer from old or new apksigner output."""

import re
import sys
from pathlib import Path


def signer_fingerprint(log: str) -> str:
    lines = [line.strip() for line in log.splitlines()]
    if lines.count("Verified using v2 scheme (APK Signature Scheme v2): true") != 1:
        raise ValueError("APK Signature Scheme v2 not verified exactly once")
    v2: list[str] = []
    legacy: list[str] = []
    for line in lines:
        count = re.fullmatch(r"Number of signers: (\d+)", line)
        if count and count.group(1) != "1":
            raise ValueError(f"expected one signer; apksigner reported {count.group(1)}")
        match = re.fullmatch(r"V2 Signer: certificate SHA-256 digest:\s*(.*)", line)
        if match:
            v2.append(match.group(1))
            continue
        match = re.fullmatch(r"Signer #(\d+) certificate SHA-256 digest:\s*(.*)", line)
        if match:
            if match.group(1) != "1":
                raise ValueError("multiple legacy signers found")
            legacy.append(match.group(2))
    if len(v2) > 1 or len(legacy) > 1:
        raise ValueError("multiple v2 or legacy signer fingerprints found")
    digests = v2 + legacy
    if not digests:
        raise ValueError("missing v2 signer fingerprint (neither modern nor legacy format)")
    if any(not re.fullmatch(r"[0-9a-fA-F]{64}", digest) for digest in digests):
        raise ValueError("malformed SHA-256 signer fingerprint")
    if len({digest.lower() for digest in digests}) != 1:
        raise ValueError("modern and legacy signer fingerprints disagree")
    return digests[0].lower()


if __name__ == "__main__":
    try:
        print(signer_fingerprint(Path(sys.argv[1]).read_text(encoding="utf-8")))
    except (OSError, ValueError, IndexError) as error:
        sys.exit(f"APK signature verification failed: {error}")
