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
    public static void main(String[] args)throws Exception{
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
