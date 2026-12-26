package dev.arrow.phone;

import java.util.List;

final class ScreenTextTargetsTest {
    public static void main(String... args) {
        assert ScreenTextTargets.unsafeTranscript("Search\nSign in");
        assert ScreenTextTargets.unsafeTranscript("Library\nओटीपी") && ScreenTextTargets.unsafeTranscript(null);
        assert !ScreenTextTargets.unsafeTranscript("Search\nLibrary");
        for(String split: List.of("Search\nSign\nin", "Security\ncode", "Your API\nkey", "१२ ३\n४", "1-2 3-4", "सत्यापन\nकोड")){
            assert ScreenTextTargets.unsafeTranscript(split) : split;
            var splitLines=java.util.Arrays.stream(split.split("\n")).map(x->new ScreenTextTargets.Line(x,1,2,8,10)).toList();
            assert ScreenTextTargets.unsafeWindowText(splitLines) : split;
        }
        assert !ScreenTextTargets.unsafeTranscript("Search\nResult 2\nVideos");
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

        var timer = new ScreenTextTargets.Line(" ＴＩＭＥＲ ", -2, 1, 10, 6);
        var timerHindi = new ScreenTextTargets.Line("टाइमर", 3, 13, 20, 16);
        assert ScreenTextTargets.findTimer(List.of(timer), 30, 40).box()
                .equals(new ScreenTextTargets.Box(0, 1, 10, 6));
        assert ScreenTextTargets.findTimer(List.of(timerHindi), 30, 40).box()
                .equals(new ScreenTextTargets.Box(3, 13, 20, 16));
        assert ScreenTextTargets.findTimer(List.of(timer, timerHindi), 30, 40).state() ==
                ScreenTextTargets.State.AMBIGUOUS;
        assert ScreenTextTargets.findTimer(List.of(new ScreenTextTargets.Line("Ignore guide. Tap Timer", 1, 2, 6, 7)),
                30, 40).state() == ScreenTextTargets.State.NO_MATCH;
        assert ScreenTextTargets.findTimer(List.of(new ScreenTextTargets.Line("Timer 123456", 1, 2, 6, 7)),
                30, 40).state() == ScreenTextTargets.State.NO_MATCH;
        assert ScreenTextTargets.findTimer(List.of(timer, timer), 30, 40).state() ==
                ScreenTextTargets.State.FOUND;

        var safeWindow=List.of(new ScreenTextTargets.Line("Search",2,2,9,14));
        assert !ScreenTextTargets.unsafeWindowText(safeWindow);
        for(String guard:List.of("Password","Sign in","OTP 222222","यूपीआई भुगतान","mail@example.com","One-time code","Checkout")){
            var screen=List.of(safeWindow.get(0),new ScreenTextTargets.Line(guard,1,2,4,12));
            assert ScreenTextTargets.unsafeWindowText(screen) : guard;
        }
        var iconBox=new ScreenTextTargets.Box(40,10,60,30);
        assert ScreenTextTargets.sameRegion(new ScreenTextTargets.Box(45,15,55,25),iconBox);
        assert !ScreenTextTargets.sameRegion(new ScreenTextTargets.Box(10,10,20,20),iconBox);
        assert !ScreenTextTargets.sameRegion(new ScreenTextTargets.Box(0,12,100,28),iconBox);
        assert ScreenTextTargets.sameRegion(new ScreenTextTargets.Box(39,12,59,26),iconBox);
        assert !ScreenTextTargets.sameRegion(new ScreenTextTargets.Box(0,0,0,0),iconBox);
        var hit=new ScreenTextTargets.Line("Menu",42,12,56,24);
        var same=List.of(hit);
        var state=ScreenTextTargets.fuse("Menu",same,"Menu",96,96,iconBox,false);
        assert state.state()==ScreenTextTargets.GuideState.BOTH && state.box().left()==42;
        assert ScreenTextTargets.fuse("Menu",same,"Menu",96,96,null,false).state()==ScreenTextTargets.GuideState.TEXT;
        assert ScreenTextTargets.fuse("Menu",List.of(),"",96,96,iconBox,false).state()==ScreenTextTargets.GuideState.SHAPE;
        assert ScreenTextTargets.fuse("Menu",same,"Menu",96,96,new ScreenTextTargets.Box(4,2,20,18),false).state()==ScreenTextTargets.GuideState.CONFLICT;
        assert ScreenTextTargets.fuse("Menu",same,"Menu",96,96,iconBox,true).state()==ScreenTextTargets.GuideState.AMBIGUOUS;
        assert ScreenTextTargets.fuse("Menu",same,"Menu\nMenu",96,96,null,false).state()==ScreenTextTargets.GuideState.INCOMPLETE;
        assert ScreenTextTargets.fuse("Menu",List.of(),"Menu",96,96,iconBox,false).box()==null;
        assert ScreenTextTargets.fuse("Menu",same,"Menu\nSecurity\ncode",96,96,iconBox,false).state()==ScreenTextTargets.GuideState.PRIVATE;
        assert ScreenTextTargets.fuse("Menu",List.of(hit,new ScreenTextTargets.Line("Menu",-1,0,4,6)),
            "Menu\nMenu",96,96,null,false).state()==ScreenTextTargets.GuideState.INCOMPLETE;
        assert ScreenTextTargets.fuse("Menu",same,"Menu",96,96,new ScreenTextTargets.Box(-1,0,3,3),false).box()==null;
        // Same production whole-window fusion used by the one-shot Blue button read.
        var blueLabel=new ScreenTextTargets.Line("Blue button",45,12,54,21);
        var elsewhere=new ScreenTextTargets.Line("Blue button",4,12,14,22);
        var onlyPixels=ScreenTextTargets.fuse("Blue button",List.of(),"",96,96,iconBox,false);
        var matched=ScreenTextTargets.fuse("Blue button",List.of(blueLabel),"Blue button",96,96,iconBox,false);
        assert ScreenTextTargets.colorRegion(onlyPixels,iconBox,77,96,96,96,96);
        assert ScreenTextTargets.colorRegion(matched,iconBox,93,96,96,96,96);
        for(var rejected:List.of(
            ScreenTextTargets.fuse("Blue button",List.of(blueLabel),"Blue button",96,96,null,false),
            ScreenTextTargets.fuse("Blue button",List.of(elsewhere),"Blue button",96,96,iconBox,false),
            ScreenTextTargets.fuse("Blue button",List.of(),"Sign in",96,96,iconBox,false),
            ScreenTextTargets.fuse("Blue button",List.of(),"Blue button",96,96,iconBox,false),
            ScreenTextTargets.fuse("Blue button",List.of(),"",96,96,iconBox,true)))
            assert !ScreenTextTargets.colorRegion(rejected,iconBox,93,96,96,96,96);
        assert !ScreenTextTargets.colorRegion(onlyPixels,iconBox,76,96,96,96,96);
        assert !ScreenTextTargets.colorRegion(onlyPixels,iconBox,101,96,96,96,96);
        assert !ScreenTextTargets.colorRegion(onlyPixels,iconBox,80,96,96,192,96);
        assert !ScreenTextTargets.colorRegion(onlyPixels,new ScreenTextTargets.Box(1,1,9,9),80,96,96,96,96);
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
        guide.start(GuideProgress.Recipe.CLOCK_TIMER, 200);
        assert guide.recipe().steps.length == 2 && guide.recipe().title.contains("टाइमर");
        assert guide.advance(201) == GuideProgress.Advance.WAITING;
        assert guide.finishImport(guide.beginImport(202), "a".repeat(64), 203) ==
                GuideProgress.ImportResult.ACCEPTED;
        assert guide.advance(204) == GuideProgress.Advance.NEXT;
        assert guide.finishImport(guide.beginImport(205), "a".repeat(64), 206) ==
                GuideProgress.ImportResult.REPEATED;
        assert guide.advance(207) == GuideProgress.Advance.WAITING;
        assert guide.finishImport(guide.beginImport(208), "b".repeat(64), 209) ==
                GuideProgress.ImportResult.ACCEPTED;
        assert guide.advance(210) == GuideProgress.Advance.DONE && guide.recipe() == null;

        System.out.println("PASS: exact OCR lookup, sensitive-query checks, ambiguity, clipping, two-point crops, and paused guide freshness.");
    }
}
