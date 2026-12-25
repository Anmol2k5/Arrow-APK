"""Regression of the pinned Filament v1.75 Java API ordering, not GPU proof.

FRenderer::beginFrame consumes and resets mPresentationTime before dispatching
the driver time. Setting a tag *after* beginFrame associates it with the next
frame, or none at all if a static view does not render another frame.
Source: https://github.com/google/filament/blob/v1.75.0/filament/src/details/Renderer.cpp
"""
from pathlib import Path
import re
import unittest

FILAMENT = Path(__file__).resolve().parents[2] / (
    "mobile/modules/arrow-drawing-board/android/src/main/java/"
    "dev/arrow/apk/drawing/UniversalFilament.java"
)


def validate_presentation_order(source):
    source = re.sub(r"/\*.*?\*/|//[^\n]*", "", source, flags=re.S)
    body = re.search(r"\bboolean\s+frame\s*\([^)]*\)\s*\{(.*?)\n    \}", source, re.S)
    if body is None:
        raise ValueError("missing renderer frame method")
    clean = body.group(1)
    calls = re.findall(r"renderer\s*\.\s*(setPresentationTime|beginFrame|endFrame)\s*\(([^)]*)\)", clean)
    if len(calls) != 3 or calls[0] != ("setPresentationTime", "presentationTag") or (
        calls[1][0] != "beginFrame" or calls[2][0] != "endFrame"
    ):
        raise ValueError("set current producer tag before beginFrame on every attempt")


class FilamentPresentationContract(unittest.TestCase):
    def test_actual_production_order_matches_upstream(self):
        validate_presentation_order(FILAMENT.read_text())

    def test_reject_previous_stale_tag_bug(self):
        with self.assertRaises(ValueError):
            validate_presentation_order("""
    boolean frame(long presentationTag) {
        if (!renderer.beginFrame(swap,nanos)) return false;
        // Setting tag here is too late for the current beginFrame.
        renderer.setPresentationTime(presentationTag); renderer.endFrame();
    }
""")

    def test_comments_are_not_a_submission(self):
        with self.assertRaises(ValueError):
            validate_presentation_order("""
    boolean frame(long presentationTag) {
        /* renderer.setPresentationTime(presentationTag); */
        if (!renderer.beginFrame(swap,nanos)) return false;
        renderer.endFrame();
    }
""")
