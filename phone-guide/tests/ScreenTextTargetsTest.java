package dev.arrow.phone;

import java.util.List;

final class ScreenTextTargetsTest {
    public static void main(String... args) {
        var battery = new ScreenTextTargets.Line("Battery  Saver", -3, 5, 45, 12);
        var help = new ScreenTextTargets.Line("Help", 2, 32, 50, 42);
        var match = ScreenTextTargets.find("BATTERY saver", List.of(battery, battery, help), 30, 40);
        assert match.state() == ScreenTextTargets.State.FOUND;
        assert match.box().equals(new ScreenTextTargets.Box(0, 5, 30, 12));
        assert ScreenTextTargets.find("Battery Saver", List.of(battery,
                new ScreenTextTargets.Line("Battery Saver", 1, 6, 20, 20)), 30, 40)
                .state() == ScreenTextTargets.State.AMBIGUOUS;
        assert ScreenTextTargets.find("Battery", List.of(battery), 30, 40)
                .state() == ScreenTextTargets.State.NO_MATCH;
        assert ScreenTextTargets.find("Help", List.of(help), 30, 33).box().bottom() == 33;
        assert ScreenTextTargets.find("Help", List.of(help), 30, 30)
                .state() == ScreenTextTargets.State.NO_MATCH;
        assert ScreenTextTargets.find("Help", null, 30, 40).state() == ScreenTextTargets.State.INVALID;
        var hindi = new ScreenTextTargets.Line("बैटरी सेवर", 0, 0, 10, 5);
        assert ScreenTextTargets.find("बैटरी सेवर", List.of(hindi), 30, 40)
                .state() == ScreenTextTargets.State.FOUND;
        for (String privateQuery : List.of("password", "OTP", "PIN", "Verification code", "1234",
                "कूट १२३४", "ओटीपी", "user@example.com", "hidden\u200b shell", "multi\nline")) {
            assert !ScreenTextTargets.validQuery(privateQuery) : privateQuery;
        }

        int[] exact = GuideCore.region(200, 100, new float[]{.75f, .75f}, new float[]{.25f, .25f});
        assert java.util.Arrays.equals(exact, new int[]{50, 25, 150, 75});
        assert GuideCore.region(200, 100, new float[]{.5f, .5f}, new float[]{.5f, .5f}) == null;
        assert GuideCore.region(200, 100, new float[]{.5f, .5f}, new float[]{-.1f, 1f}) == null;
        assert GuideCore.region(200, 100, new float[]{.5f, .5f}, new float[]{Float.NaN, 1f}) == null;
        assert GuideCore.region(200, 100, new float[]{1, 1}, new float[]{0, 0})[2] == 200;

        var guide = new GuideProgress();
        guide.start(GuideProgress.Recipe.BLUETOOTH, 100);
        var oldTicket = guide.beginImport(101);
        assert guide.setPaused(true, 102);
        assert guide.beginImport(103) == 0;
        assert guide.finishImport(oldTicket, "1".repeat(64), 104) == GuideProgress.ImportResult.STALE;
        assert guide.advance(105) == GuideProgress.Advance.WAITING;
        assert !guide.previous(106);
        assert guide.setPaused(false, 107);
        var fresh = guide.beginImport(108);
        assert guide.finishImport(fresh, "1".repeat(64), 109) == GuideProgress.ImportResult.ACCEPTED;
        assert guide.advance(110) == GuideProgress.Advance.NEXT;
        assert guide.previous(111) && guide.step() == 0 && !guide.ready();
        assert guide.finishImport(guide.beginImport(112), "1".repeat(64), 113) ==
                GuideProgress.ImportResult.REPEATED;
        assert guide.setPaused(true, 114);
        assert !guide.setPaused(false, 100 + GuideProgress.SESSION_MS) && guide.recipe() == null;
        guide.start(GuideProgress.Recipe.DISPLAY, 100);
        assert guide.recipe().title.contains("स्क्रीन टाइमआउट") && guide.recipe().steps.length == 2;
        assert guide.advance(101) == GuideProgress.Advance.WAITING;
        assert guide.finishImport(guide.beginImport(102), "a".repeat(64), 103) ==
                GuideProgress.ImportResult.ACCEPTED;
        assert guide.advance(104) == GuideProgress.Advance.NEXT;
        assert guide.finishImport(guide.beginImport(105), "a".repeat(64), 106) ==
                GuideProgress.ImportResult.REPEATED;
        assert guide.advance(107) == GuideProgress.Advance.WAITING;
        assert guide.finishImport(guide.beginImport(108), "b".repeat(64), 109) ==
                GuideProgress.ImportResult.ACCEPTED;
        assert guide.advance(110) == GuideProgress.Advance.DONE && guide.recipe() == null;
        System.out.println("PASS: exact OCR lookup, sensitive-query checks, ambiguity, clipping, two-point crops, and paused guide freshness.");
    }
}
