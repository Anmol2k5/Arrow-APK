package dev.arrow.apk.drawing;

/** Host preflight only. The exact same probe still has to pass Android GPU pixel tests. */
public final class RenderProbeSceneTest {
    public static void main(String[] args) throws Exception {
        int cases=0;
        for(String color:UniversalRenderProbeScene.COLORS)for(int q=0;q<3;q++){
            UniversalRenderProbeScene.verify(color,q);
            cases++;
        }
        System.out.println("Universal GPU probe data: "+cases+" validated fixture/GLB cases (host only)");
    }
    private RenderProbeSceneTest(){}
}
