package dev.arrow.apk.drawing;

/** The exact synthetic GPU fixture, shared by the AVD probe and the host regression lane.
 * This file lives under QA and is copied into the x86 test APK only. */
final class UniversalRenderProbeScene {
    static final String[] COLORS={"#FF2118","#0BEE54","#EA2211","#002211"};
    static String scene(String firstColor) {
        return "{\"version\":1,\"id\":\"probe\",\"title\":\"Probe\",\"nodes\":["
            +node("strip",firstColor,"[-1,0,0]","[1.5,.38,.58]","[0,0,100]")
            +","+node("box","#00F858","[1,0,0]","[.55,.9,.7]","[0,0,0]")+"]}";
    }
    private static String node(String id,String color,String position,String scale,String spin) {
        // JSON has no leading-dot number notation.
        return ("{\"id\":\""+id+"\",\"name\":\""+id+"\",\"shape\":\"box\",\"color\":\""+color+
            "\",\"position\":"+position+",\"rotation\":[0,0,0],\"scale\":"+scale+
            ",\"visible\":true,\"opacity\":1,\"spin\":"+spin+"}").replace("[.","[0.").replace(",.",",0.");
    }
    static UniversalAssetGuard.Verified verify(String color,int quality) throws Exception {
        String raw=scene(color);
        UniversalPrepared prepared=new UniversalPrepared(raw,quality);
        if(prepared.nodes.length!=2||!prepared.hasAnimation||!Float.isFinite(prepared.radius)||prepared.radius<=0||prepared.glb.length==0)
            throw new AssertionError("U3D_FIXTURE_GEOMETRY");
        UniversalAssetGuard.Verified geometry=UniversalAssetGuard.inspect(UniversalGlb.encodeForExport(raw,quality));
        if(geometry.glb.length==0||geometry.meshes<1||geometry.triangles<1)
            throw new AssertionError("U3D_FIXTURE_GLB");
        return geometry;
    }
    private UniversalRenderProbeScene(){}
}
