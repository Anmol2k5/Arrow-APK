package dev.arrow.apk.drawing;

import org.json.*;
import java.util.Arrays;

/** CPU fallback pixel + hit-buffer tests. Does NOT exercise or claim GPU / device rendering. */
public final class UniversalPixelsSelfTest {
    static void check(boolean ok,String line){if(!ok)throw new AssertionError(line);}
    static JSONObject node(String id,String color,double px,double sx,double sy,double sz)throws Exception{
        return new JSONObject().put("id",id).put("name",id).put("shape","box").put("color",color)
            .put("position",new JSONArray(new double[]{px,0,0})).put("scale",new JSONArray(new double[]{sx,sy,sz}))
            .put("rotation",new JSONArray(new int[]{0,0,0})).put("visible",true).put("opacity",1);
    }
    static UniversalSoftware render(UniversalPrepared m,UniversalOrbit o,boolean ortho,double t) {
        m.evaluate(t);float[] vp=new float[16];
        UniversalMatrices.camera(vp,new float[16],new float[16],o,1,.005,1000,ortho,new double[3]);
        float[][] transforms=new float[m.nodes.length][16];
        for(int i=0;i<transforms.length;i++)UniversalMatrices.multiply(transforms[i],vp,m.nodes[i].world);
        UniversalSoftware r=new UniversalSoftware();r.render(m,transforms);return r;
    }
    static int hits(UniversalPrepared model,UniversalSoftware frame,String id){
        int count=0;for(int h:frame.hits)if(h>=0&&id.equals(model.nodes[h].id))count++;return count;
    }
    static void focusReopenedAssembly() throws Exception {
        // Synthetic three-level selection after real scene-shelf bytes have been saved
        // and reopened. Hidden geometry and an unrelated sibling must not influence framing.
        JSONObject anchor=node("mount","#FFFFFF",35,100,100,100).put("opacity",0);
        JSONObject hinge=node("joint","#FFFFFF",8,1,1,1).put("parentId","mount").put("opacity",0);
        JSONObject rotor=node("rotor","#E00000",-2,2,1.7,1.5).put("parentId","joint");
        JSONObject shaft=node("shaft","#00E000",3,1.6,2.1,1).put("parentId","joint");
        JSONObject concealed=node("concealed","#555555",-160,9,9,9).put("parentId","mount").put("visible",false);
        JSONObject outside=node("stand","#EEEEEE",-40,6,3,2);
        JSONArray nodes=new JSONArray().put(rotor).put(concealed).put(shaft).put(anchor).put(outside).put(hinge);
        JSONObject recipe=new JSONObject().put("version",1).put("id","focus-study").put("title","Focus study").put("nodes",nodes);
        java.io.File dir=java.nio.file.Files.createTempDirectory("arrow-assembly-focus").toFile();
        java.io.File shelf=new java.io.File(dir,"shelf.json");
        try{
            JSONObject state=new JSONObject().put("version",2).put("draft",recipe).put("projects",new JSONArray());
            SceneShelfFile.save(shelf,state.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            UniversalPrepared m=new UniversalPrepared(new JSONObject(SceneShelfFile.read(shelf)).getJSONObject("draft").toString(),0);
            UniversalOrbit o=new UniversalOrbit();o.yaw=0;o.pitch=0;o.frame(0,0,0,2,false);
            check(!m.byId.get("mount").shown && m.byId.get("rotor").shown,"transparent joint with visible descendants");
            check(hits(m,render(m,o,false,0),"rotor")==0,"unfocused rotor was unexpectedly in frame");
            check(m.frameComponent(o,"mount",false),"transparent assembly must be focusable");
            check(o.x>43 && o.x<44 && o.radius<6,"hidden or unrelated geometry influenced focus");
            UniversalSoftware focused=render(m,o,false,0);
            check(hits(m,focused,"rotor")>250 && hits(m,focused,"shaft")>250 && hits(m,focused,"stand")==0,
                "focused assembly pixels and part hit IDs must agree");
            double[] previous=o.bookmark();check(!m.frameComponent(o,"concealed",false) &&
                !m.frameComponent(o,"missing",false) && Arrays.equals(previous,o.bookmark()),"no camera change for unconfirmed focus");
            // Reposition the joint, save and reload; old frame is not reused.
            hinge.put("position",new JSONArray(new double[]{-6,0,0}));
            SceneShelfFile.save(shelf,state.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            UniversalPrepared edited=new UniversalPrepared(new JSONObject(SceneShelfFile.read(shelf)).getJSONObject("draft").toString(),0);
            check(edited.frameComponent(o,"joint",false) && Math.abs(o.x+14-previous[0])<1e-5,"focus must use reopened edit");
            UniversalSoftware after=render(edited,o,true,0);
            check(hits(edited,after,"rotor")>250 && hits(edited,after,"shaft")>250,"reopened edited focus lost real meshes");
            System.out.println("UniversalSoftware: saved/reopened edited transparent assembly; correct mesh IDs in perspective and orthographic CPU frames");
        }finally{java.nio.file.Files.deleteIfExists(shelf.toPath());java.nio.file.Files.deleteIfExists(SceneShelfFile.recovery(shelf).toPath());java.nio.file.Files.deleteIfExists(dir.toPath());}
    }
    public static void main(String[] args)throws Exception{
        focusReopenedAssembly();
        JSONObject group=node("group","#999999",6,100,100,100).put("opacity",0);
        JSONObject beam=node("beam","#FF0000",0,2,.6,.6).put("parentId","group").put("spin",new JSONArray("[0,0,90]"));
        JSONObject cube=node("cube","#20FF30",2,1,1,1).put("parentId","group");
        JSONObject doc=new JSONObject().put("version",1).put("id","test").put("title","test").put("nodes",new JSONArray().put(beam).put(cube).put(group));
        UniversalPrepared m=new UniversalPrepared(doc.toString(),0);
        check(!m.mayInstance,"different materials should not turn on shared-primitive hint");
        JSONObject repeated=new JSONObject(doc.toString());
        repeated.getJSONArray("nodes").put(node("copy","#20FF30",3,2,1,1));
        check(new UniversalPrepared(repeated.toString(),0).mayInstance,"shared primitive hint absent");
        check(m.hasAnimation,"motion missing");check(m.byId.get("cube").world[12]==8,"group scale changed child translation");
        UniversalOrbit orbit=new UniversalOrbit();orbit.frame(m.center[0],m.center[1],m.center[2],m.radius,false);
        UniversalSoftware initial=render(m,orbit,false,0),moving=render(m,orbit,false,.83);
        boolean red=false,green=false;int changes=0;for(int i=0;i<initial.pixels.length;i++){
            int idx=initial.hits[i];if(idx>=0){int color=initial.pixels[i];String id=m.nodes[idx].id;
                if("beam".equals(id)&&((color>>16)&255)>(color&255))red=true;
                if("cube".equals(id)&&((color>>8)&255)>((color>>16)&255))green=true;
            }
            if(initial.pixels[i]!=moving.pixels[i])changes++;
        }
        check(red&&green,"color + ID buffers");check(changes>100,"animated mesh silhouette");
        check(!Arrays.equals(initial.pixels,render(m,orbit,true,0).pixels),"projection");
        orbit.orbit(40,20);check(!Arrays.equals(initial.pixels,render(m,orbit,false,0).pixels),"orbit");
        beam.put("visible",false);UniversalPrepared hidden=new UniversalPrepared(doc.toString(),0);UniversalSoftware h=render(hidden,orbit,false,0);
        for(int idx:h.hits)if(idx>=0)check("cube".equals(hidden.nodes[idx].id),"hidden node hit");
        JSONObject coil=node("coil","#EEA020",0,1.5,2.4,1.5).put("shape","spring").put("turns",3);
        JSONObject winding=new JSONObject().put("version",1).put("id","coil-demo").put("title","Coil").put("nodes",new JSONArray().put(coil));
        UniversalPrepared three=new UniversalPrepared(winding.toString(),0);
        coil.put("turns",12);UniversalPrepared twelve=new UniversalPrepared(winding.toString(),0);
        check(three.nodes[0].turns==3&&twelve.nodes[0].turns==12,"spring turn count discarded");
        orbit.frame(0,0,0,2,false);
        check(!Arrays.equals(render(three,orbit,false,0).pixels,render(twelve,orbit,false,0).pixels),"admitted turn count must alter fallback geometry");
        System.out.println("UniversalSoftware: composed transforms, independent scale, color/depth/picking, animation, projection, orbit and visibility pixels passed.");
    }
}
